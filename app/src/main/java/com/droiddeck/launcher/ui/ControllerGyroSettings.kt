package com.droiddeck.launcher.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.droiddeck.launcher.input.ControllerGyro

@Composable
internal fun ControllerGyroRows(host: MenuHost) {
    val context = LocalContext.current
    var source by remember { mutableStateOf(ControllerGyro.source(context)) }
    var layout by remember { mutableStateOf(ControllerGyro.layout(context)) }
    val found = remember { ControllerGyro.describe() }
    val status = if (found.isEmpty()) "No connected controller reports a gyro to Android." else "Controllers with a gyro: " + found.joinToString(", ")
    ChoiceRow(host, "controller-gyro-source", "Gyro source", "Where the pad's motion comes from. Auto uses player 1's controller when it has a gyro, otherwise the handheld. $status",
        listOf(
            ControllerGyro.Source.AUTO to "Auto",
            ControllerGyro.Source.CONTROLLER to "Controller",
            ControllerGyro.Source.HANDHELD to "Handheld",
        ), source) { ControllerGyro.setSource(context, it); source = it }
    ChoiceRow(host, "controller-gyro-axes", "Controller gyro axes", "Auto picks Nintendo axes for Nintendo-mode controllers and PlayStation axes for the rest.",
        listOf(
            ControllerGyro.Layout.AUTO to "Auto",
            ControllerGyro.Layout.PLAYSTATION to "PlayStation",
            ControllerGyro.Layout.NINTENDO to "Nintendo",
        ), layout, enabled = source != ControllerGyro.Source.HANDHELD) { ControllerGyro.setLayout(context, it); layout = it }
}
