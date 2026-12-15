package com.example.laya.ui.theme

import androidx.compose.ui.graphics.Color

enum class AccentColor(val displayName: String, val color: Color, val hex: String) {
    EMERALD("Emerald Green", Color(0xFF10B981), "#10B981"),
    ELECTRIC_BLUE("Electric Blue", Color(0xFF3B82F6), "#3B82F6"),
    SUNSET_ORANGE("Sunset Orange", Color(0xFFF97316), "#F97316"),
    RADIANT_PURPLE("Radiant Purple", Color(0xFFA855F7), "#A855F7"),
    CHERRY_ROSE("Cherry Rose", Color(0xFFF43F5E), "#F43F5E"),
    GOLDEN_AMBER("Golden Amber", Color(0xFFF59E0B), "#F59E0B"),
    MINIMAL_WHITE("Minimalist White", Color(0xFFE5E5EA), "#E5E5EA");

    companion object {
        fun fromName(name: String?): AccentColor {
            return entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: EMERALD
        }
    }
}
