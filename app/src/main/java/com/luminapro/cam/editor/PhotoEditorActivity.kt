package com.luminapro.cam.editor

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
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
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PhotoEditorActivity : AppCompatActivity() {

    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private lateinit var glView: GLSurfaceView
    private val renderer = EditorGlRenderer()
    private val segmenter = EdgeAwarePortraitSegmenter()

    private var sourceUri: Uri? = null
    private var fullResBitmap: Bitmap? = null
    private var previewBitmap: Bitmap? = null
    private var maskBitmap: Bitmap? = null

    private val params = EditParams()
    private lateinit var controlsContainer: LinearLayout
    private lateinit var statusLabel: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sourceUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra("image_uri", Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra("image_uri")
        } ?: intent.data

        if (sourceUri == null) {
            Toast.makeText(this, "Photo load failed", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        buildUi()
        loadImageAndMask(sourceUri!!)
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(24, 42, 24, 16)
        }

        val btnBack = makePillButton("Back", Color.parseColor("#262626")) { finish() }
        statusLabel = TextView(this).apply {
            text = "Lumina Studio"
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnReset = makePillButton("Reset", Color.parseColor("#262626")) {
            params.reset()
            syncRender()
            showHdrControls()
        }
        val btnSave = makePillButton("Save", Color.parseColor("#F5C518"), Color.BLACK) {
            saveEditedPhoto()
        }

        topBar.addView(btnBack)
        topBar.addView(statusLabel)
        topBar.addView(btnReset)
        topBar.addView(btnSave)
        root.addView(topBar)

        val previewHolder = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        glView = GLSurfaceView(this).apply {
            setEGLContextClientVersion(3)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
            setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> { renderer.showOriginal = true; requestRender() }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { renderer.showOriginal = false; requestRender() }
                }
                true
            }
        }
        previewHolder.addView(glView)
        root.addView(previewHolder)

        controlsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 12, 28, 12)
            setBackgroundColor(Color.parseColor("#111114"))
        }
        root.addView(controlsContainer)

        val tabScroll = HorizontalScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0A0A0C"))
            setPadding(16, 12, 16, 28)
        }
        val tabRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        tabRow.addView(makeTab("GCam HDR+") { showHdrControls() })
        tabRow.addView(makeTab("Portrait DSLR") { showPortraitControls() })
        tabRow.addView(makeTab("Light") { showLightControls() })
        tabRow.addView(makeTab("Color") { showColorControls() })
        tabRow.addView(makeTab("Details") { showDetailsControls() })
        tabRow.addView(makeTab("Rotate") {
            params.rotationDegrees = (params.rotationDegrees + 90) % 360
            syncRender()
        })

        tabScroll.addView(tabRow)
        root.addView(tabScroll)
        setContentView(root)
        showHdrControls()
    }

    private fun loadImageAndMask(uri: Uri) {
        statusLabel.text = "Loading AI Depth..."
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val raw = decodeOrientedBitmap(uri, maxDim = 3072) ?: return@withContext null
                val prev = scaleDown(raw, 1280)
                Pair(raw, prev)
            }
            if (loaded == null) {
                Toast.makeText(this@PhotoEditorActivity, "Image open failed", Toast.LENGTH_SHORT).show()
                finish()
                return@launch
            }
            fullResBitmap = loaded.first
            previewBitmap = loaded.second

            renderer.setBitmaps(loaded.second, null)
            glView.requestRender()

            try {
                val mask = withContext(Dispatchers.Default) {
                    segmenter.generateMask(loaded.second)
                }
                maskBitmap = mask
                renderer.setBitmaps(loaded.second, mask)
                glView.requestRender()
                statusLabel.text = "Lumina Studio (AI Ready)"
            } catch (_: Exception) {
                statusLabel.text = "Lumina Studio"
            }
        }
    }

    private fun showHdrControls() {
        controlsContainer.removeAllViews()
        val autoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        autoRow.addView(makePillButton("1-Tap GCam HDR+ Auto", Color.parseColor("#2A2A30")) {
            params.applyGCamAutoPreset()
            syncRender()
            showHdrControls()
        })
        controlsContainer.addView(autoRow)
        addSlider("GCam HDR+", params.gcamHdr, 0f, 1f) { params.gcamHdr = it }
        addSlider("Ambiance", params.ambiance, -1f, 1f) { params.ambiance = it }
        addSlider("Pop / Structure", params.popStructure, 0f, 1f) { params.popStructure = it }
    }

    private fun showPortraitControls() {
        controlsContainer.removeAllViews()
        params.portraitEnabled = true
        syncRender()

        val shapesScroll = HorizontalScrollView(this)
        val shapesRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val shapeNames = listOf("Creamy DSLR", "Swirly Biotar", "Hexagonal", "Cinematic Flare", "Soap Bubble")
        shapeNames.forEachIndexed { idx, name ->
            shapesRow.addView(
                makePillButton(
                    name,
                    if (params.bokehShape == idx) Color.parseColor("#F5C518") else Color.parseColor("#24242A"),
                    if (params.bokehShape == idx) Color.BLACK else Color.WHITE
                ) {
                    params.bokehShape = idx
                    syncRender()
                    showPortraitControls()
                }
            )
        }
        shapesRow.addView(makePillButton(if (params.invertFocus) "Focus: BG" else "Focus: Subject", Color.parseColor("#33333D")) {
            params.invertFocus = !params.invertFocus
            syncRender()
            showPortraitControls()
        })
        shapesScroll.addView(shapesRow)
        controlsContainer.addView(shapesScroll)

        addSlider("Aperture (f/1.4-8)", params.apertureFStop, 1.4f, 8.0f) { params.apertureFStop = it }
        addSlider("Bokeh Balls", params.bokehHighlight, 0f, 1f) { params.bokehHighlight = it }
        addSlider("Edge Refine", params.edgeRefine, 0f, 1f) { params.edgeRefine = it }
        addSlider("Depth Falloff", params.depthFalloff, 0f, 1f) { params.depthFalloff = it }
    }

    private fun showLightControls() {
        controlsContainer.removeAllViews()
        addSlider("Exposure", params.exposure, -1.5f, 1.5f) { params.exposure = it }
        addSlider("Contrast", params.contrast, -0.5f, 0.5f) { params.contrast = it }
        addSlider("Highlights", params.highlights, -1f, 1f) { params.highlights = it }
        addSlider("Shadows", params.shadows, -1f, 1f) { params.shadows = it }
        addSlider("Whites", params.whites, -0.5f, 0.5f) { params.whites = it }
        addSlider("Blacks", params.blacks, -0.5f, 0.5f) { params.blacks = it }
    }

    private fun showColorControls() {
        controlsContainer.removeAllViews()
        addSlider("Warmth", params.warmth, -0.5f, 0.5f) { params.warmth = it }
        addSlider("Tint", params.tint, -0.5f, 0.5f) { params.tint = it }
        addSlider("Saturation", params.saturation, -1f, 1f) { params.saturation = it }
        addSlider("Vibrance", params.vibrance, -1f, 1f) { params.vibrance = it }
    }

    private fun showDetailsControls() {
        controlsContainer.removeAllViews()
        addSlider("Sharpness", params.popStructure, 0f, 1f) { params.popStructure = it }
        addSlider("Vignette", params.vignette, 0f, 1f) { params.vignette = it }
        addSlider("Film Grain", params.grain, 0f, 0.4f) { params.grain = it }
    }

    private fun addSlider(label: String, current: Float, min: Float, max: Float, onChange: (Float) -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 4, 0, 4)
        }
        val tv = TextView(this).apply {
            text = "$label: ${"%.2f".format(current)}"
            setTextColor(Color.LTGRAY)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(290, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val seek = SeekBar(this).apply {
            this.max = 200
            progress = (((current - min) / (max - min)) * 200f).toInt().coerceIn(0, 200)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = min + (p / 200f) * (max - min)
                    tv.text = "$label: ${"%.2f".format(v)}"
                    onChange(v)
                    syncRender()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        row.addView(tv)
        row.addView(seek)
        controlsContainer.addView(row)
    }

    private fun syncRender() {
        renderer.params = params.copy()
        glView.requestRender()
    }

    private fun saveEditedPhoto() {
        val full = fullResBitmap ?: return
        statusLabel.text = "Exporting Full-Res..."
        scope.launch {
            val saved = withContext(Dispatchers.Default) {
                val outBmp = renderer.exportFullResBitmap(full, maskBitmap, params.copy())
                saveBitmapToGallery(outBmp)
            }
            statusLabel.text = "Lumina Studio"
            Toast.makeText(
                this@PhotoEditorActivity,
                if (saved) "Saved in Pictures/LuminaPro!" else "Save failed",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun saveBitmapToGallery(bitmap: Bitmap): Boolean {
        return try {
            val filename = "LUMINA_EDIT_${System.currentTimeMillis()}.jpg"
            val cv = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/LuminaPro")
                }
            }
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: return false
            contentResolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 96, out)
            }
            bitmap.recycle()
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun decodeOrientedBitmap(uri: Uri, maxDim: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        var sample = 1
        while (opts.outWidth / sample > maxDim || opts.outHeight / sample > maxDim) sample *= 2

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) } ?: return null

        val rot = contentResolver.openInputStream(uri)?.use {
            val exif = ExifInterface(it)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f

        if (rot == 0f) return bmp
        val m = Matrix().apply { postRotate(rot) }
        val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        bmp.recycle()
        return rotated
    }

    private fun scaleDown(src: Bitmap, maxDim: Int): Bitmap {
        val ratio = minOf(maxDim.toFloat() / src.width, maxDim.toFloat() / src.height, 1f)
        if (ratio >= 1f) return src
        return Bitmap.createScaledBitmap(src, (src.width * ratio).toInt(), (src.height * ratio).toInt(), true)
    }

    private fun makePillButton(text: String, bgColor: Int, textColor: Int = Color.WHITE, onClick: () -> Unit): Button {
        return Button(this).apply {
            this.text = text
            setTextColor(textColor)
            textSize = 12f
            isAllCaps = false
            setPadding(24, 10, 24, 10)
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = 40f
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = 10
            }
            setOnClickListener { onClick() }
        }
    }

    private fun makeTab(title: String, onClick: () -> Unit): View {
        return makePillButton(title, Color.parseColor("#1E1E24"), Color.WHITE, onClick)
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
        segmenter.close()
    }
}
