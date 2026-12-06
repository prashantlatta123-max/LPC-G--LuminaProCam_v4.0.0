package com.luminapro.cam.editor

data class EditParams(
    var gcamHdr: Float = 0f,
    var ambiance: Float = 0f,
    var exposure: Float = 0f,
    var contrast: Float = 0f,
    var highlights: Float = 0f,
    var shadows: Float = 0f,
    var whites: Float = 0f,
    var blacks: Float = 0f,
    var warmth: Float = 0f,
    var tint: Float = 0f,
    var saturation: Float = 0f,
    var vibrance: Float = 0f,
    var popStructure: Float = 0f,
    var vignette: Float = 0f,
    var grain: Float = 0f,
    var portraitEnabled: Boolean = false,
    var apertureFStop: Float = 2.0f,
    var bokehShape: Int = 0,
    var bokehHighlight: Float = 0.35f,
    var edgeRefine: Float = 0.6f,
    var depthFalloff: Float = 0.5f,
    var invertFocus: Boolean = false,
    var rotationDegrees: Int = 0
) {
    fun applyGCamAutoPreset() {
        gcamHdr = 0.65f
        ambiance = 0.22f
        shadows = 0.25f
        highlights = -0.20f
        contrast = 0.12f
        vibrance = 0.18f
        popStructure = 0.28f
    }

    fun reset() {
        gcamHdr = 0f; ambiance = 0f; exposure = 0f; contrast = 0f
        highlights = 0f; shadows = 0f; whites = 0f; blacks = 0f
        warmth = 0f; tint = 0f; saturation = 0f; vibrance = 0f
        popStructure = 0f; vignette = 0f; grain = 0f
        portraitEnabled = false; apertureFStop = 2.0f; bokehShape = 0
        bokehHighlight = 0.35f; edgeRefine = 0.6f; depthFalloff = 0.5f
        invertFocus = false; rotationDegrees = 0
    }
}
