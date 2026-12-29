package com.minirn.uimanager

import android.graphics.Color

/**
 * 颜色解析。对应 RN 的 ColorPropConverter + ColorUtil：
 * 支持 #RGB / #RRGGBB / #AARRGGBB / rgb() / rgba() / 常见英文色名。
 */
object ColorPropConverter {

    fun getColor(raw: String?): Int {
        val value = (raw ?: "").trim()
        if (value.isEmpty()) return Color.TRANSPARENT
        return try {
            when {
                value.startsWith("#") -> Color.parseColor(normalizeHex(value))
                value.startsWith("rgba") || value.startsWith("rgb") -> {
                    val parts = value.substringAfter("(").substringBefore(")").split(",")
                    val r = parts[0].trim().toInt()
                    val g = parts[1].trim().toInt()
                    val b = parts[2].trim().toInt()
                    val a = if (parts.size > 3) (parts[3].trim().toFloat() * 255).toInt() else 255
                    Color.argb(a, r, g, b)
                }
                else -> Color.parseColor(value)
            }
        } catch (e: Exception) {
            Color.BLACK
        }
    }

    /** #RGB -> #RRGGBB，Android 的 Color.parseColor 只认 6/8 位 */
    private fun normalizeHex(hex: String): String {
        if (hex.length != 4) return hex
        val r = hex[1]
        val g = hex[2]
        val b = hex[3]
        return "#$r$r$g$g$b$b"
    }
}