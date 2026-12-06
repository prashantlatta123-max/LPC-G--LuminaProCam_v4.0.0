package com.luminapro.cam.video

enum class G31Resolution(val label: String, val width: Int, val height: Int) {
    FHD_1080P("1080p Full HD", 1920, 1080),
    HD_720P("720p HD (Fast)", 1280, 720)
}

enum class G31Bitrate(val label: String, val bps: Int) {
    STANDARD("10 Mbps (Balanced)", 10_000_000),
    HIGH("16 Mbps (Crisp)", 16_000_000),
    PRO("22 Mbps (Max G31)", 22_000_000)
}

enum class G31AudioSource(val label: String) {
    CAMCORDER("Camcorder Mic"),
    VOICE_MIC("Standard Mic"),
    MUTE("Mute")
}

data class MotoG31VideoConfig(
    var resolution: G31Resolution = G31Resolution.FHD_1080P,
    var fps: Int = 30,
    var bitrate: G31Bitrate = G31Bitrate.HIGH,
    var audioSource: G31AudioSource = G31AudioSource.CAMCORDER,
    var enableEis: Boolean = true,
    var lockExposureOnRecord: Boolean = false,
    var liveGradingEnabled: Boolean = true
)
