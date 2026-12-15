package com.droiddeck.launcher.input

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Build
import android.util.Log
import android.view.InputDevice
import com.droiddeck.launcher.session.SessionState

object ControllerGyro {
    enum class Source(val key: String) { AUTO("auto"), CONTROLLER("controller"), HANDHELD("handheld") }

    enum class Layout(val key: String) { AUTO("auto"), PLAYSTATION("playstation"), NINTENDO("nintendo") }

    class Reader internal constructor(
        val deviceId: Int,
        val name: String,
        val sensors: SensorManager,
        val gyroscope: Sensor,
        val accelerometer: Sensor?,
        val layout: Layout,
    ) {
        private val deck = FloatArray(3)

        /** Converts a controller reading to the Deck pad's frame: x right, y away from the player, z up. */
        fun toDeck(values: FloatArray): FloatArray {
            val x = values[0]
            val y = values[1]
            val z = values[2]
            if (layout == Layout.NINTENDO) {
                // hid-nintendo: x toward the triggers, y to the left, z up out of the face
                deck[0] = -y; deck[1] = x; deck[2] = z
            } else {
                // hid-playstation (and SDL): x right, y up out of the face, z toward the player
                deck[0] = x; deck[1] = -z; deck[2] = y
            }
            return deck
        }
    }

    class Pick(val reader: Reader?, val handheld: Boolean)

    private const val TAG = "ControllerGyro"
    private const val PREFS = "controller_gyro"
    private const val NINTENDO_VENDOR = 0x057E
    private val logged = HashSet<Int>()
    private val withoutGyro = HashSet<Int>()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun source(context: Context): Source =
        prefs(context).getString("source", null).let { key -> Source.values().firstOrNull { it.key == key } } ?: Source.AUTO

    fun setSource(context: Context, source: Source) = prefs(context).edit().putString("source", source.key).apply()

    fun layout(context: Context): Layout =
        prefs(context).getString("layout", null).let { key -> Layout.values().firstOrNull { it.key == key } } ?: Layout.AUTO

    fun setLayout(context: Context, layout: Layout) = prefs(context).edit().putString("layout", layout.key).apply()

    /** Player 1's controller when it has a gyro, else the first connected controller that has one. */
    fun pick(context: Context, current: Reader?): Pick {
        val source = source(context)
        if (source == Source.HANDHELD || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return Pick(null, true)
        val layout = layout(context)
        val playerOne = SessionState.padBridge?.playerOneDevice() ?: PadBridge.NO_CONTROLLER
        if (current != null) {
            val device = InputDevice.getDevice(current.deviceId)
            val playerOneLacksGyro = playerOne == PadBridge.NO_CONTROLLER || playerOne in withoutGyro
            if (device != null && current.layout == resolve(layout, device) && (playerOne == current.deviceId || playerOneLacksGyro))
                return Pick(current, false)
        }
        val reader = candidates(playerOne).firstNotNullOfOrNull { open(it, layout) }
        if (reader != null && current != null && reader.deviceId == current.deviceId && reader.layout == current.layout)
            return Pick(current, false)
        return Pick(reader, reader == null && source == Source.AUTO)
    }

    /** Names of the connected controllers whose gyro Android exposes. */
    fun describe(): List<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return emptyList()
        return InputDevice.getDeviceIds().toList().mapNotNull { id ->
            val device = InputDevice.getDevice(id)?.takeIf { isController(it) } ?: return@mapNotNull null
            val sensors = runCatching { device.sensorManager }.getOrNull() ?: return@mapNotNull null
            if (sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null) device.name else null
        }
    }

    private fun candidates(playerOne: Int): List<Int> {
        val ids = InputDevice.getDeviceIds().toList()
        return if (playerOne != PadBridge.NO_CONTROLLER && playerOne in ids) listOf(playerOne) + (ids - playerOne) else ids
    }

    private fun isController(device: InputDevice): Boolean {
        if (device.isVirtual) return false
        val sources = device.sources
        return sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
    }

    private fun resolve(layout: Layout, device: InputDevice?): Layout = when {
        layout != Layout.AUTO -> layout
        device?.vendorId == NINTENDO_VENDOR -> Layout.NINTENDO
        else -> Layout.PLAYSTATION
    }

    private fun open(id: Int, layout: Layout): Reader? {
        if (id in withoutGyro || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        val device = InputDevice.getDevice(id)?.takeIf { isController(it) } ?: return null
        val sensors = runCatching { device.sensorManager }.getOrNull()
        val gyroscope = sensors?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val accelerometer = sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (logged.add(id)) {
            Log.i(TAG, "\"${device.name}\" (%04x:%04x, id $id): gyro ${if (gyroscope != null) "yes" else "no"}, accelerometer ${if (accelerometer != null) "yes" else "no"}"
                .format(device.vendorId, device.productId))
        }
        if (sensors == null || gyroscope == null) {
            withoutGyro.add(id)
            return null
        }
        return Reader(id, device.name, sensors, gyroscope, accelerometer, resolve(layout, device))
    }
}
