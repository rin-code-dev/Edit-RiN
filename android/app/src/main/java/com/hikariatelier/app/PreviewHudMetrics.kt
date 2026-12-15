package com.hikariatelier.app

import org.json.JSONObject

internal data class PreviewHudMetrics(
    val fps: Float = 0f,
    val frameCount: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
    val paused: Boolean = false
)

internal fun parsePreviewHudMetrics(json: String): PreviewHudMetrics? = runCatching {
    val obj = JSONObject(json)
    val fps = obj.optDouble("fps", 0.0).toFloat().takeIf { it.isFinite() && it >= 0f } ?: 0f
    val frameCount = obj.optInt("frameCount", 0).coerceAtLeast(0)
    val width = obj.optInt("width", 0).coerceAtLeast(0)
    val height = obj.optInt("height", 0).coerceAtLeast(0)
    val paused = obj.optBoolean("paused", false)
    PreviewHudMetrics(fps = fps, frameCount = frameCount, width = width, height = height, paused = paused)
}.getOrNull()

internal val SENSOR_KEYWORDS_REGEX = Regex(
    """\b(rotation[XYZ]|acceleration[XYZ]|pRotation[XYZ]|pAcceleration[XYZ]|device(?:Moved|Turned|Shaken|Orientation)|deviceorientation|devicemotion)\b"""
)
