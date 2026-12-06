package com.luminapro.cam.model

import android.graphics.Color

enum class CameraMode(val label: String) {
    PHOTO("PHOTO"),
    PORTRAIT("PORTRAIT"),
    VIDEO("VIDEO")
}

enum class AspectMode(val label: String, val ratio: Float) {
    RATIO_4_3("4:3", 3f / 4f),
    RATIO_16_9("16:9", 9f / 16f),
    RATIO_1_1("1:1", 1f)
}

enum class AccentTheme(val label: String, val hex: Int) {
    APPLE_YELLOW("Apple Yellow", Color.parseColor("#F5C518")),
    PURE_WHITE("Pure White", Color.parseColor("#FFFFFF")),
    TITANIUM("Titanium Gray", Color.parseColor("#A5A5AD")),
    EMERALD("Emerald Green", Color.parseColor("#10B981")),
    ICE_BLUE("Ice Blue", Color.parseColor("#38BDF8"))
}

enum class ColorProfile(val label: String) {
    IPHONE_NATURAL("iPhone Natural"),
    IPHONE_RICH("iPhone Rich"),
    IPHONE_VIBRANT("iPhone Vibrant"),
    IPHONE_WARM("iPhone Warm"),
    IPHONE_COOL("iPhone Cool"),
    IPHONE_MONO("iPhone Mono")
}

data class LensInfo(
    val label: String,
    val cameraId: String,
    val zoomRatio: Float,
    val isUltraWide: Boolean = false,
    val isMacro: Boolean = false
)

data class LiveGradeParams(
    var profile: ColorProfile = ColorProfile.IPHONE_NATURAL,
    var ambiance: Float = 0.08f,
    var gcamHdr: Float = 0.25f,
    var warmth: Float = 0.0f,
    var contrast: Float = 0.05f,
    var saturation: Float = 0.04f,
    var vignette: Float = 0.0f,
    var grain: Float = 0.0f,
    var sensorCalibration: Float = 0.0f
)

data class AppSettings(
    var accentTheme: AccentTheme = AccentTheme.APPLE_YELLOW,
    var showGrid: Boolean = true,
    var showHorizon: Boolean = false,
    var mirrorFront: Boolean = true,
    var ispEdgeOff: Boolean = true,
    var saveRawDng: Boolean = false,
    var timerSeconds: Int = 0
)
