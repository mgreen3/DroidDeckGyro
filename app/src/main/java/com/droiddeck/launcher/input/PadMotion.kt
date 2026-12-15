package com.droiddeck.launcher.input

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import com.droiddeck.launcher.agent.AgentGuest
import kotlin.math.roundToInt

class PadMotion(private val context: Context, private val rotation: () -> Int) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private var thread: HandlerThread? = null
    @Volatile private var active = false
    private val accel = ShortArray(3)
    private val gyro = ShortArray(3)
    private var reading = false
    private var samplingUs = 0
    private var idlePolls = 0
    private var turn = Surface.ROTATION_0
    private var turnAt = 0L
    private var controller: ControllerGyro.Reader? = null
    private var readingFrom: SensorManager? = null

    fun start() {
        if (thread != null || sensors == null) return
        val gyroscope = sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val accelerometer = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (gyroscope == null && accelerometer == null) {
            Log.i(TAG, "pad motion: this device has no gyro or accelerometer")
            return
        }
        val worker = HandlerThread("pad-motion", android.os.Process.THREAD_PRIORITY_DISPLAY).apply { start() }
        thread = worker
        val handler = Handler(worker.looper)
        active = true
        handler.post(object : Runnable {
            override fun run() {
                if (!active) return
                follow(handler, gyroscope, accelerometer)
                handler.postDelayed(this, POLL_MS)
            }
        })
        Log.i(TAG, "pad motion: gyro ${gyroscope?.name ?: "none"}, accelerometer ${accelerometer?.name ?: "none"}")
    }

    fun stop() {
        val worker = thread ?: return
        thread = null
        active = false
        Handler(worker.looper).post {
            readingFrom?.unregisterListener(this)
            readingFrom = null
            controller = null
            reading = false
            idlePolls = 0
            still()
        }
        worker.quitSafely()
    }

    private fun follow(handler: Handler, gyroscope: Sensor?, accelerometer: Sensor?) {
        val touch = SteamTouchDevice.current
        val wanted = FakeInputWriter.readImuMode(SLOT) != 0 ||
            touch != null && touch.plugged && touch.gyroRequested && touch.motionEnabled
        idlePolls = if (wanted) 0 else idlePolls + 1
        val period = if (inSteamUi()) MENU_SAMPLING_US else SAMPLING_US
        val pick = ControllerGyro.pick(context, controller)
        val manager = pick.reader?.sensors ?: sensors.takeIf { pick.handheld }
        val wantedSensors = pick.reader?.let { listOfNotNull(it.gyroscope, it.accelerometer) }
            ?: if (pick.handheld) listOfNotNull(gyroscope, accelerometer) else emptyList()
        if (pick.reader !== controller || reading && readingFrom !== manager) {
            if (reading) {
                readingFrom?.unregisterListener(this)
                reading = false
                still()
            }
            controller = pick.reader
            Log.i(TAG, "pad motion: from ${pick.reader?.let { "\"${it.name}\" (${it.layout.key} axes)" } ?: if (pick.handheld) "the handheld" else "nothing"}")
        }
        if (wanted && wantedSensors.isNotEmpty() && (!reading || period != samplingUs)) {
            if (reading) readingFrom?.unregisterListener(this)
            turnAt = 0L
            readingFrom = manager
            val registered = wantedSensors.all { manager?.registerListener(this, it, period, handler) == true }
            if (registered) {
                reading = true
                samplingUs = period
                Log.i(TAG, "pad motion: reading at ${1_000_000 / period} Hz")
            } else {
                // a half-registered pair stays off, so the next poll registers both again
                manager?.unregisterListener(this)
                reading = false
                still()
                Log.w(TAG, "pad motion: could not read at ${1_000_000 / period} Hz; retrying")
            }
        } else if (reading && idlePolls >= 2) {
            reading = false
            readingFrom?.unregisterListener(this)
            still()
            Log.i(TAG, "pad motion: paused, the client wants none")
        }
    }

    /** Steam keeps the pad's IMU on in its own UI; at 250 Hz that stream cost a quarter of a core at idle (AYN Thor). */
    private fun inSteamUi(): Boolean =
        AgentGuest.focus(context)?.optLong("focusedApp", 0L) == STEAM_UI_APP

    private fun still() {
        gyro.fill(0)
        FakeInputWriter.writeMotion(SLOT, accel, gyro)
        SteamTouchDevice.current?.setMotion(accel, gyro)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!active) return
        val reader = controller
        if (reader != null) {
            val (target, scale) = when (event.sensor.type) {
                Sensor.TYPE_GYROSCOPE -> gyro to GYRO_COUNTS_PER_RAD_S
                Sensor.TYPE_ACCELEROMETER -> accel to ACCEL_COUNTS_PER_M_S2
                else -> return
            }
            val deck = reader.toDeck(event.values)
            for (i in 0..2) target[i] = counts(deck[i] * scale)
            FakeInputWriter.writeMotion(SLOT, accel, gyro)
            SteamTouchDevice.current?.setMotion(accel, gyro)
            return
        }
        val values = event.values
        if (event.timestamp - turnAt > ROTATION_REFRESH_NS) {
            turn = rotation()
            turnAt = event.timestamp
        }
        val x: Float
        val y: Float
        when (turn) {
            Surface.ROTATION_90 -> { x = -values[1]; y = values[0] }
            Surface.ROTATION_180 -> { x = -values[0]; y = -values[1] }
            Surface.ROTATION_270 -> { x = values[1]; y = -values[0] }
            else -> { x = values[0]; y = values[1] }
        }
        val z = values[2]
        val target: ShortArray
        val scale: Float
        when (event.sensor.type) {
            Sensor.TYPE_GYROSCOPE -> { target = gyro; scale = GYRO_COUNTS_PER_RAD_S }
            Sensor.TYPE_ACCELEROMETER -> { target = accel; scale = ACCEL_COUNTS_PER_M_S2 }
            else -> return
        }
        target[0] = counts(x * scale)
        target[1] = counts(-z * scale)
        target[2] = counts(y * scale)
        FakeInputWriter.writeMotion(SLOT, accel, gyro)
        SteamTouchDevice.current?.setMotion(accel, gyro)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun counts(value: Float): Short = value.roundToInt().coerceIn(-32768, 32767).toShort()

    companion object {
        private const val TAG = "PadMotion"
        private const val SLOT = 0
        private const val SAMPLING_US = 4000
        private const val MENU_SAMPLING_US = 10_000
        private const val STEAM_UI_APP = 769L
        private const val POLL_MS = 500L
        private const val ROTATION_REFRESH_NS = 250_000_000L
        private const val ACCEL_COUNTS_PER_M_S2 = 16384f / SensorManager.GRAVITY_EARTH
        private const val GYRO_COUNTS_PER_RAD_S = (32768f / 2000f) * (180f / Math.PI.toFloat())
    }
}
