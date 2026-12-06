package com.luminapro.cam

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.luminapro.cam.camera.Camera2Controller
import com.luminapro.cam.camera.LensManager
import com.luminapro.cam.editor.PhotoEditorActivity
import com.luminapro.cam.gallery.GalleryActivity
import com.luminapro.cam.gl.CameraGlRenderer
import com.luminapro.cam.model.AccentTheme
import com.luminapro.cam.model.AppSettings
import com.luminapro.cam.model.CameraMode
import com.luminapro.cam.model.ColorProfile
import com.luminapro.cam.model.LensInfo
import com.luminapro.cam.model.LiveGradeParams
import com.luminapro.cam.video.G31AudioSource
import com.luminapro.cam.video.G31Bitrate
import com.luminapro.cam.video.G31Resolution
import com.luminapro.cam.video.MotoG31VideoConfig
import com.luminapro.cam.video.MotoG31VideoRecorder

class MainActivity : AppCompatActivity() {

    private lateinit var glView: GLSurfaceView
    private lateinit var renderer: CameraGlRenderer
    private lateinit var cameraController: Camera2Controller

    private var surfaceTexture: SurfaceTexture? = null
    private var backLenses: List<LensInfo> = emptyList()
    private var frontCameraId: String? = null
    private var isFront = false

    private var currentMode = CameraMode.PHOTO
    private val gradeParams = LiveGradeParams()
    private val appSettings = AppSettings()
    private val videoConfig = MotoG31VideoConfig()

    private var videoRecorder: MotoG31VideoRecorder? = null
    private var isRecordingVideo = false

    private lateinit var proDrawer: LinearLayout
    private lateinit var shutterBtn: Button
    private lateinit var modeStatusTv: TextView
    private lateinit var lensRow: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cameraController = Camera2Controller(this)
        backLenses = LensManager.discoverBackLenses(this)
        frontCameraId = LensManager.findFrontCameraId(this)

        buildCameraUi()
        ensurePermissionsAndStart()
    }

    private fun buildCameraUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        renderer = CameraGlRenderer(
            onSurfaceTextureReady = { st ->
                surfaceTexture = st
                runOnUiThread {
                    if (hasRequiredPermissions()) startCameraWithCurrentLens()
                }
            },
            onFrameAvailableCallback = { glView.requestRender() }
        )

        glView = GLSurfaceView(this).apply {
            setEGLContextClientVersion(3)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
            setOnTouchListener { v, event ->
                if (event.action == MotionEvent.ACTION_UP) {
                    cameraController.triggerTapToFocus(event.x / v.width, event.y / v.height)
                }
                true
            }
        }
        root.addView(glView)

        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(20, 44, 20, 14)
            setBackgroundColor(Color.parseColor("#88000000"))
        }

        val btnFlash = makeGlassBtn("Flash") {
            cameraController.flashTorchOn = !cameraController.flashTorchOn
            cameraController.updatePreviewRequest()
            Toast.makeText(this, if (cameraController.flashTorchOn) "Torch ON" else "Torch OFF", Toast.LENGTH_SHORT).show()
        }
        val btnPro = makeGlassBtn("Pro ^") {
            proDrawer.visibility = if (proDrawer.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        val btnVideoCfg = makeGlassBtn("Vid G31") { showMotoG31VideoSettingsDialog() }
        val btnSettings = makeGlassBtn("Settings") { showGeneralSettingsDialog() }

        modeStatusTv = TextView(this).apply {
            text = "PHOTO"
            setTextColor(appSettings.accentTheme.hex)
            textSize = 12f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        topBar.addView(btnFlash)
        topBar.addView(btnPro)
        topBar.addView(modeStatusTv)
        topBar.addView(btnVideoCfg)
        topBar.addView(btnSettings)
        overlay.addView(topBar)

        overlay.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        })

        proDrawer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(24, 14, 24, 14)
            setBackgroundColor(Color.parseColor("#CC0D0D12"))
        }
        buildProDrawerContent()
        overlay.addView(proDrawer)

        val bottomDock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(20, 14, 20, 34)
            setBackgroundColor(Color.parseColor("#B8000000"))
        }

        lensRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 12)
        }
        populateLensPills()
        bottomDock.addView(lensRow)

        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 14)
        }
        CameraMode.values().forEach { mode ->
            modeRow.addView(makeGlassBtn(mode.label) { switchMode(mode) })
        }
        bottomDock.addView(modeRow)

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val btnGallery = makeGlassBtn("Gallery") {
            startActivity(Intent(this, GalleryActivity::class.java))
        }

        shutterBtn = Button(this).apply {
            text = "●"
            textSize = 26f
            setTextColor(Color.BLACK)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.WHITE)
                setStroke(6, appSettings.accentTheme.hex)
            }
            layoutParams = LinearLayout.LayoutParams(170, 170).apply {
                marginStart = 48
                marginEnd = 48
            }
            setOnClickListener { onShutterPressed() }
        }

        val btnFlip = makeGlassBtn("Flip") {
            if (isRecordingVideo) return@makeGlassBtn
            isFront = !isFront
            renderer.isFrontCamera = isFront
            startCameraWithCurrentLens()
        }

        actionRow.addView(btnGallery)
        actionRow.addView(shutterBtn)
        actionRow.addView(btnFlip)
        bottomDock.addView(actionRow)

        overlay.addView(bottomDock)
        root.addView(overlay)
        setContentView(root)
    }

    private fun buildProDrawerContent() {
        val profScroll = HorizontalScrollView(this)
        val profRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        ColorProfile.values().forEach { prof ->
            profRow.addView(makeGlassBtn(prof.label) {
                gradeParams.profile = prof
                renderer.gradeParams = gradeParams.copy()
                glView.requestRender()
            })
        }
        profScroll.addView(profRow)
        proDrawer.addView(profScroll)

        addLiveSlider("GCam HDR+", gradeParams.gcamHdr, 0f, 1f) { gradeParams.gcamHdr = it }
        addLiveSlider("Ambiance", gradeParams.ambiance, -1f, 1f) { gradeParams.ambiance = it }
        addLiveSlider("Warmth", gradeParams.warmth, -0.5f, 0.5f) { gradeParams.warmth = it }
        addLiveSlider("EV", 0f, -6f, 6f) {
            cameraController.evCompensation = it.toInt()
            cameraController.updatePreviewRequest()
        }
    }

    private fun addLiveSlider(label: String, initial: Float, min: Float, max: Float, onChange: (Float) -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val tv = TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(190, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val sb = SeekBar(this).apply {
            this.max = 100
            progress = (((initial - min) / (max - min)) * 100f).toInt().coerceIn(0, 100)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = min + (p / 100f) * (max - min)
                    onChange(v)
                    renderer.gradeParams = gradeParams.copy()
                    glView.requestRender()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        row.addView(tv)
        row.addView(sb)
        proDrawer.addView(row)
    }

    private fun populateLensPills() {
        lensRow.removeAllViews()
        backLenses.forEach { lens ->
            lensRow.addView(makeGlassBtn(lens.label) {
                if (isRecordingVideo) return@makeGlassBtn
                isFront = false
                renderer.isFrontCamera = false
                cameraController.zoomRatio = lens.zoomRatio
                if (cameraController.currentCameraId != lens.cameraId) {
                    surfaceTexture?.let { st ->
                        cameraController.openCamera(lens.cameraId, st) { w, h ->
                            renderer.cameraWidth = w
                            renderer.cameraHeight = h
                        }
                    }
                } else {
                    cameraController.updatePreviewRequest()
                }
            })
        }
    }

    private fun switchMode(mode: CameraMode) {
        if (isRecordingVideo) stopVideoRecording()
        currentMode = mode
        cameraController.isVideoMode = (mode == CameraMode.VIDEO)
        cameraController.videoConfig = videoConfig
        cameraController.updatePreviewRequest()

        modeStatusTv.text = when (mode) {
            CameraMode.PHOTO -> "PHOTO"
            CameraMode.PORTRAIT -> "PORTRAIT (DSLR)"
            CameraMode.VIDEO -> "VIDEO ${videoConfig.resolution.label} ${videoConfig.fps}fps"
        }

        val bg = shutterBtn.background as? GradientDrawable
        bg?.setColor(if (mode == CameraMode.VIDEO) Color.RED else Color.WHITE)
    }

    private fun onShutterPressed() {
        when (currentMode) {
            CameraMode.VIDEO -> {
                if (isRecordingVideo) stopVideoRecording() else startVideoRecording()
            }
            CameraMode.PHOTO, CameraMode.PORTRAIT -> {
                cameraController.capturePhoto { uri ->
                    runOnUiThread {
                        if (uri != null) {
                            Toast.makeText(this, "Saved!", Toast.LENGTH_SHORT).show()
                            if (currentMode == CameraMode.PORTRAIT) {
                                val i = Intent(this, PhotoEditorActivity::class.java).apply {
                                    putExtra("image_uri", uri)
                                }
                                startActivity(i)
                            }
                        } else {
                            Toast.makeText(this, "Capture failed", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
    }

    private fun startVideoRecording() {
        try {
            cameraController.isVideoMode = true
            cameraController.videoConfig = videoConfig
            cameraController.updatePreviewRequest()

            val rec = MotoG31VideoRecorder(this, videoConfig)
            val surf = rec.start(orientationDegrees = if (isFront) 270 else 90)
            renderer.liveGradingForVideo = videoConfig.liveGradingEnabled
            renderer.attachVideoRecorder(rec, surf, videoConfig.resolution.width, videoConfig.resolution.height)
            videoRecorder = rec
            isRecordingVideo = true
            modeStatusTv.text = "● REC ${videoConfig.resolution.label} ${videoConfig.fps}fps"
        } catch (e: Exception) {
            Toast.makeText(this, "Video start error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun stopVideoRecording() {
        isRecordingVideo = false
        renderer.detachVideoRecorder()
        videoRecorder?.stop()
        videoRecorder = null
        modeStatusTv.text = "VIDEO SAVED"
        Toast.makeText(this, "Video saved in Movies/LuminaPro!", Toast.LENGTH_SHORT).show()
    }

    private fun showMotoG31VideoSettingsDialog() {
        val options = arrayOf(
            "Resolution: ${videoConfig.resolution.label}",
            "Frame Rate: ${videoConfig.fps} FPS (Toggle 30 / 24)",
            "Bitrate: ${videoConfig.bitrate.label}",
            "Audio: ${videoConfig.audioSource.label}",
            "Hardware EIS: ${if (videoConfig.enableEis) "ON" else "OFF"}",
            "Lock Exposure on Record: ${if (videoConfig.lockExposureOnRecord) "ON" else "OFF"}",
            "Live Color Grading in Video: ${if (videoConfig.liveGradingEnabled) "ON" else "OFF"}"
        )
        AlertDialog.Builder(this)
            .setTitle("Moto G31 Video Settings")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> videoConfig.resolution = if (videoConfig.resolution == G31Resolution.FHD_1080P) G31Resolution.HD_720P else G31Resolution.FHD_1080P
                    1 -> videoConfig.fps = if (videoConfig.fps == 30) 24 else 30
                    2 -> {
                        val vals = G31Bitrate.values()
                        videoConfig.bitrate = vals[(videoConfig.bitrate.ordinal + 1) % vals.size]
                    }
                    3 -> {
                        val vals = G31AudioSource.values()
                        videoConfig.audioSource = vals[(videoConfig.audioSource.ordinal + 1) % vals.size]
                    }
                    4 -> videoConfig.enableEis = !videoConfig.enableEis
                    5 -> videoConfig.lockExposureOnRecord = !videoConfig.lockExposureOnRecord
                    6 -> videoConfig.liveGradingEnabled = !videoConfig.liveGradingEnabled
                }
                cameraController.videoConfig = videoConfig
                cameraController.updatePreviewRequest()
                showMotoG31VideoSettingsDialog()
            }
            .setPositiveButton("Done", null)
            .show()
    }

    private fun showGeneralSettingsDialog() {
        val options = arrayOf(
            "UI Accent: ${appSettings.accentTheme.label}",
            "ISP Bypass (EDGE_MODE_OFF): ${if (appSettings.ispEdgeOff) "ON" else "OFF"}",
            "Mirror Front Camera: ${if (appSettings.mirrorFront) "ON" else "OFF"}",
            "Moto G31 Calibration: ${"%.2f".format(gradeParams.sensorCalibration)}",
            "About: Lumina Pro v4.0.0 by Prashant Latta (SAROTECH)"
        )
        AlertDialog.Builder(this)
            .setTitle("Lumina Pro Settings")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        val vals = AccentTheme.values()
                        appSettings.accentTheme = vals[(appSettings.accentTheme.ordinal + 1) % vals.size]
                        modeStatusTv.setTextColor(appSettings.accentTheme.hex)
                    }
                    1 -> {
                        appSettings.ispEdgeOff = !appSettings.ispEdgeOff
                        cameraController.ispEdgeOff = appSettings.ispEdgeOff
                        cameraController.updatePreviewRequest()
                    }
                    2 -> {
                        appSettings.mirrorFront = !appSettings.mirrorFront
                        renderer.mirrorFront = appSettings.mirrorFront
                    }
                    3 -> {
                        gradeParams.sensorCalibration = if (gradeParams.sensorCalibration >= 0.15f) -0.15f else gradeParams.sensorCalibration + 0.05f
                        renderer.gradeParams = gradeParams.copy()
                        glView.requestRender()
                    }
                }
            }
            .setPositiveButton("Close", null)
            .show()
    }

    private fun startCameraWithCurrentLens() {
        val st = surfaceTexture ?: return
        val id = if (isFront && frontCameraId != null) {
            frontCameraId!!
        } else {
            backLenses.firstOrNull { it.label == "1x" }?.cameraId ?: "0"
        }
        cameraController.openCamera(id, st) { w, h ->
            renderer.cameraWidth = w
            renderer.cameraHeight = h
        }
    }

    private fun hasRequiredPermissions(): Boolean {
        val perms = mutableListOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.READ_MEDIA_IMAGES)
            perms.add(Manifest.permission.READ_MEDIA_VIDEO)
        } else {
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        return perms.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }
    }

    private fun ensurePermissionsAndStart() {
        if (!hasRequiredPermissions()) {
            val perms = mutableListOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                perms.add(Manifest.permission.READ_MEDIA_IMAGES)
                perms.add(Manifest.permission.READ_MEDIA_VIDEO)
            } else {
                perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            ActivityCompat.requestPermissions(this, perms.toTypedArray(), 101)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101 && hasRequiredPermissions()) {
            startCameraWithCurrentLens()
        }
    }

    private fun makeGlassBtn(label: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 11f
            isAllCaps = false
            setPadding(20, 8, 20, 8)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#44FFFFFF"))
                cornerRadius = 36f
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = 6
                marginEnd = 6
            }
            setOnClickListener { onClick() }
        }
    }

    override fun onPause() {
        super.onPause()
        if (isRecordingVideo) stopVideoRecording()
        cameraController.closeCamera()
        cameraController.stopBackgroundThread()
    }

    override fun onResume() {
        super.onResume()
        if (hasRequiredPermissions() && surfaceTexture != null) {
            startCameraWithCurrentLens()
        }
    }
}
