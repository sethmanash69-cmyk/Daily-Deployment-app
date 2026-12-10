package com.example.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brightness5
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.ui.theme.ShiftAfternoonColor
import com.example.ui.theme.ShiftEveningColor
import com.example.ui.theme.ShiftGeneralColor
import com.example.ui.theme.ShiftMorningColor
import com.example.ui.theme.ShiftNightColor

data class ShiftStyle(
    val accent: Color,
    val icon: ImageVector
)

fun shiftStyleFor(shift: String): ShiftStyle {
    val lower = shift.trim().lowercase()
    return when {
        lower.contains("morning") || lower == "a" || lower.contains("shift a") || lower.contains("1") ->
            ShiftStyle(ShiftMorningColor, Icons.Filled.WbSunny)
        lower.contains("afternoon") || lower == "b" || lower.contains("shift b") || lower.contains("2") ->
            ShiftStyle(ShiftAfternoonColor, Icons.Filled.Brightness5)
        lower.contains("evening") ->
            ShiftStyle(ShiftEveningColor, Icons.Filled.WbTwilight)
        lower.contains("night") || lower == "c" || lower.contains("shift c") || lower.contains("3") ->
            ShiftStyle(ShiftNightColor, Icons.Filled.NightsStay)
        else ->
            ShiftStyle(ShiftGeneralColor, Icons.Filled.Schedule)
    }
}
