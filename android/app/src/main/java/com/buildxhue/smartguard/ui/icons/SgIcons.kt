package com.buildxhue.smartguard.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Custom 24dp line icons (1.8 stroke) drawn for BuildX Smart Guard. */
object SgIcons {
    private fun icon(name: String, autoMirror: Boolean = false, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = autoMirror).apply {
            path(fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = block)
        }.build()

    val Shield = icon("shield") {
        moveTo(12f, 2.8f); lineTo(19.5f, 5.6f); lineTo(19.5f, 11.2f)
        curveTo(19.5f, 15.9f, 16.3f, 19.6f, 12f, 21.3f); curveTo(7.7f, 19.6f, 4.5f, 15.9f, 4.5f, 11.2f)
        lineTo(4.5f, 5.6f); close()
        moveTo(9.4f, 9f); lineTo(14.6f, 14.2f); moveTo(14.6f, 9f); lineTo(9.4f, 14.2f)
    }
    val Smoke = icon("smoke") {
        moveTo(4f, 15f); curveTo(6f, 13f, 8f, 17f, 10f, 15f); curveTo(12f, 13f, 14f, 17f, 16f, 15f); curveTo(18f, 13f, 19f, 15f, 20f, 15f)
        moveTo(6f, 10f); curveTo(8f, 8f, 10f, 12f, 12f, 10f); curveTo(14f, 8f, 16f, 12f, 18f, 10f)
        moveTo(8f, 20f); lineTo(16f, 20f)
    }
    val Drop = icon("drop") {
        moveTo(12f, 3.2f); curveTo(9f, 7.2f, 6.2f, 10.4f, 6.2f, 14.2f); curveTo(6.2f, 17.6f, 8.8f, 20.6f, 12f, 20.6f)
        curveTo(15.2f, 20.6f, 17.8f, 17.6f, 17.8f, 14.2f); curveTo(17.8f, 10.4f, 15f, 7.2f, 12f, 3.2f); close()
        moveTo(9.4f, 15f); curveTo(9.6f, 16.4f, 10.5f, 17.4f, 11.8f, 17.6f)
    }
    val Thermometer = icon("thermo") {
        moveTo(10f, 13.6f); lineTo(10f, 5f); curveTo(10f, 3.9f, 10.9f, 3f, 12f, 3f); curveTo(13.1f, 3f, 14f, 3.9f, 14f, 5f); lineTo(14f, 13.6f)
        curveTo(15.2f, 14.3f, 16f, 15.6f, 16f, 17f); curveTo(16f, 19.2f, 14.2f, 21f, 12f, 21f); curveTo(9.8f, 21f, 8f, 19.2f, 8f, 17f)
        curveTo(8f, 15.6f, 8.8f, 14.3f, 10f, 13.6f); close()
        moveTo(12f, 9f); lineTo(12f, 17f)
    }
    val Humidity = icon("humidity") {
        moveTo(8f, 4f); curveTo(6.5f, 6f, 5f, 7.6f, 5f, 9.4f); curveTo(5f, 11f, 6.3f, 12.3f, 8f, 12.3f); curveTo(9.7f, 12.3f, 11f, 11f, 11f, 9.4f); curveTo(11f, 7.6f, 9.5f, 6f, 8f, 4f); close()
        moveTo(16f, 10f); curveTo(14.2f, 12.4f, 12.6f, 14.3f, 12.6f, 16.4f); curveTo(12.6f, 18.4f, 14.1f, 20f, 16f, 20f); curveTo(17.9f, 20f, 19.4f, 18.4f, 19.4f, 16.4f); curveTo(19.4f, 14.3f, 17.8f, 12.4f, 16f, 10f); close()
    }
    val Bluetooth = icon("bluetooth") {
        moveTo(7f, 7.5f); lineTo(16.5f, 16f); lineTo(12f, 20f); lineTo(12f, 4f); lineTo(16.5f, 8f); lineTo(7f, 16.5f)
    }
    val Wifi = icon("wifi") {
        moveTo(3.5f, 9f); curveTo(8.3f, 4.8f, 15.7f, 4.8f, 20.5f, 9f)
        moveTo(6.5f, 12.2f); curveTo(9.6f, 9.6f, 14.4f, 9.6f, 17.5f, 12.2f)
        moveTo(9.4f, 15.3f); curveTo(10.9f, 14.1f, 13.1f, 14.1f, 14.6f, 15.3f)
        moveTo(12f, 18.6f); lineTo(12f, 18.7f)
    }
    val Cloud = icon("cloud") {
        moveTo(7f, 18.5f); curveTo(4.5f, 18.5f, 3f, 16.8f, 3f, 14.8f); curveTo(3f, 12.8f, 4.6f, 11.2f, 6.6f, 11.1f)
        curveTo(7.1f, 8.1f, 9.4f, 6f, 12.3f, 6f); curveTo(15.3f, 6f, 17.6f, 8.2f, 17.9f, 11.1f); curveTo(19.8f, 11.3f, 21f, 12.9f, 21f, 14.8f)
        curveTo(21f, 16.8f, 19.5f, 18.5f, 17.3f, 18.5f); close()
    }
    val Bell = icon("bell") {
        moveTo(6f, 16.5f); lineTo(6f, 11f); curveTo(6f, 7.7f, 8.7f, 5f, 12f, 5f); curveTo(15.3f, 5f, 18f, 7.7f, 18f, 11f); lineTo(18f, 16.5f); lineTo(19.5f, 18f); lineTo(4.5f, 18f); close()
        moveTo(10f, 20.5f); lineTo(14f, 20.5f); moveTo(12f, 3f); lineTo(12f, 5f)
    }
    val Chart = icon("chart") {
        moveTo(4f, 20f); lineTo(20f, 20f); moveTo(4f, 20f); lineTo(4f, 4f)
        moveTo(7.5f, 15f); lineTo(11f, 10.5f); lineTo(14f, 13f); lineTo(19f, 6.5f)
    }
    val Sliders = icon("sliders") {
        moveTo(5f, 6f); lineTo(19f, 6f); moveTo(5f, 12f); lineTo(19f, 12f); moveTo(5f, 18f); lineTo(19f, 18f)
        moveTo(9f, 4f); lineTo(9f, 8f); moveTo(15f, 10f); lineTo(15f, 14f); moveTo(8f, 16f); lineTo(8f, 20f)
    }
    val Gauge = icon("gauge") {
        moveTo(4f, 16f); curveTo(4f, 11.6f, 7.6f, 8f, 12f, 8f); curveTo(16.4f, 8f, 20f, 11.6f, 20f, 16f)
        moveTo(12f, 16f); lineTo(15.5f, 11.5f); moveTo(4f, 19f); lineTo(20f, 19f)
    }
    val Settings = icon("settings") {
        moveTo(12f, 9f); curveTo(13.7f, 9f, 15f, 10.3f, 15f, 12f); curveTo(15f, 13.7f, 13.7f, 15f, 12f, 15f); curveTo(10.3f, 15f, 9f, 13.7f, 9f, 12f); curveTo(9f, 10.3f, 10.3f, 9f, 12f, 9f); close()
        moveTo(12f, 3f); lineTo(12f, 5.5f); moveTo(12f, 18.5f); lineTo(12f, 21f); moveTo(3f, 12f); lineTo(5.5f, 12f); moveTo(18.5f, 12f); lineTo(21f, 12f)
        moveTo(5.6f, 5.6f); lineTo(7.4f, 7.4f); moveTo(16.6f, 16.6f); lineTo(18.4f, 18.4f); moveTo(5.6f, 18.4f); lineTo(7.4f, 16.6f); moveTo(16.6f, 7.4f); lineTo(18.4f, 5.6f)
    }
    val Home = icon("home") {
        moveTo(4f, 11f); lineTo(12f, 4f); lineTo(20f, 11f); moveTo(6.5f, 9f); lineTo(6.5f, 20f); lineTo(17.5f, 20f); lineTo(17.5f, 9f)
        moveTo(10f, 20f); lineTo(10f, 14.5f); lineTo(14f, 14.5f); lineTo(14f, 20f)
    }
    val Plus = icon("plus") { moveTo(12f, 5f); lineTo(12f, 19f); moveTo(5f, 12f); lineTo(19f, 12f) }
    val Back = icon("back", autoMirror = true) { moveTo(15f, 5f); lineTo(8f, 12f); lineTo(15f, 19f) }
    val Chevron = icon("chevron", autoMirror = true) { moveTo(9f, 5f); lineTo(16f, 12f); lineTo(9f, 19f) }
    val Check = icon("check") { moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7f) }
    val Alert = icon("alert") {
        moveTo(12f, 4f); lineTo(21f, 19.5f); lineTo(3f, 19.5f); close(); moveTo(12f, 10f); lineTo(12f, 14f); moveTo(12f, 16.8f); lineTo(12f, 16.9f)
    }
    val Share = icon("share") {
        moveTo(12f, 15f); lineTo(12f, 3.5f); moveTo(7.5f, 8f); lineTo(12f, 3.5f); lineTo(16.5f, 8f)
        moveTo(5f, 12f); lineTo(5f, 20f); lineTo(19f, 20f); lineTo(19f, 12f)
    }
    val Download = icon("download") {
        moveTo(12f, 4f); lineTo(12f, 15f); moveTo(7.5f, 10.5f); lineTo(12f, 15f); lineTo(16.5f, 10.5f); moveTo(5f, 19.5f); lineTo(19f, 19.5f)
    }
    val Device = icon("device") {
        moveTo(6f, 4f); lineTo(18f, 4f); lineTo(18f, 20f); lineTo(6f, 20f); close(); moveTo(9f, 8f); lineTo(15f, 8f); lineTo(15f, 13f); lineTo(9f, 13f); close()
        moveTo(10f, 16.5f); lineTo(10f, 16.6f); moveTo(14f, 16.5f); lineTo(14f, 16.6f)
    }
    val Wrench = icon("wrench") {
        moveTo(14.5f, 6f); curveTo(15.7f, 4.4f, 18f, 4f, 19.6f, 5f); lineTo(16.8f, 7.8f); lineTo(17.2f, 9.8f); lineTo(19.2f, 10.2f); lineTo(22f, 7.4f)
        curveTo(22.6f, 9.5f, 21.4f, 11.8f, 19.2f, 12.4f); curveTo(18.3f, 12.6f, 17.5f, 12.6f, 16.7f, 12.3f); lineTo(8.2f, 20.8f)
        curveTo(7.4f, 21.6f, 6.2f, 21.6f, 5.4f, 20.8f); curveTo(4.6f, 20f, 4.6f, 18.8f, 5.4f, 18f); lineTo(13.9f, 9.5f); curveTo(13.6f, 8.3f, 13.8f, 7f, 14.5f, 6f); close()
    }
    val User = icon("user") {
        moveTo(12f, 4f); curveTo(14.2f, 4f, 16f, 5.8f, 16f, 8f); curveTo(16f, 10.2f, 14.2f, 12f, 12f, 12f); curveTo(9.8f, 12f, 8f, 10.2f, 8f, 8f); curveTo(8f, 5.8f, 9.8f, 4f, 12f, 4f); close()
        moveTo(4.5f, 20f); curveTo(5.4f, 16.6f, 8.4f, 14.5f, 12f, 14.5f); curveTo(15.6f, 14.5f, 18.6f, 16.6f, 19.5f, 20f)
    }
    val Mute = icon("mute") {
        moveTo(4f, 9.5f); lineTo(8f, 9.5f); lineTo(12.5f, 5.5f); lineTo(12.5f, 18.5f); lineTo(8f, 14.5f); lineTo(4f, 14.5f); close()
        moveTo(16f, 9.5f); lineTo(21f, 14.5f); moveTo(21f, 9.5f); lineTo(16f, 14.5f)
    }
    val Speaker = icon("speaker") {
        moveTo(4f, 9.5f); lineTo(8f, 9.5f); lineTo(12.5f, 5.5f); lineTo(12.5f, 18.5f); lineTo(8f, 14.5f); lineTo(4f, 14.5f); close()
        moveTo(16f, 9f); curveTo(17.3f, 10.6f, 17.3f, 13.4f, 16f, 15f); moveTo(18.5f, 6.5f); curveTo(21f, 9.6f, 21f, 14.4f, 18.5f, 17.5f)
    }
    val Refresh = icon("refresh") {
        moveTo(19f, 12f); curveTo(19f, 15.9f, 15.9f, 19f, 12f, 19f); curveTo(8.1f, 19f, 5f, 15.9f, 5f, 12f); curveTo(5f, 8.1f, 8.1f, 5f, 12f, 5f); curveTo(14.4f, 5f, 16.5f, 6.2f, 17.8f, 8f)
        moveTo(18f, 4f); lineTo(18f, 8.2f); lineTo(13.8f, 8.2f)
    }
}
