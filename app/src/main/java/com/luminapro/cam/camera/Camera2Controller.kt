package com.luminapro.cam.camera

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.MeteringRectangle
import android.media.ImageReader
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import android.util.Range
import android.view.Surface
import com.luminapro.cam.video.MotoG31VideoConfig

class Camera2Controller(private val context: Context) {

    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewBuilder: CaptureRequest.Builder? = null
    private var previewSurface: Surface? = null
    private var imageReader: ImageReader? = null
    private var characteristics: CameraCharacteristics? = null

    var currentCameraId: String = "0"
        private set
    var zoomRatio: Float = 1.0f
    var evCompensation: Int = 0
    var flashTorchOn: Boolean = false
    var ispEdgeOff: Boolean = true
    var videoConfig: MotoG31VideoConfig = MotoG31VideoConfig()
    var isVideoMode: Boolean = false

    fun startBackgroundThread() {
        if (bgThread == null) {
            bgThread = HandlerThread("LuminaCam2Thread").apply { start() }
            bgHandler = Handler(bgThread!!.looper)
        }
    }

    fun stopBackgroundThread() {
        bgThread?.quitSafely()
        try { bgThread?.join(500) } catch (_: Exception) {}
        bgThread = null
        bgHandler = null
    }

    @SuppressLint("MissingPermission")
    fun openCamera(cameraId: String, surfaceTexture: SurfaceTexture, onOpened: (Int, Int) -> Unit) {
        closeCamera()
        startBackgroundThread()
        currentCameraId = cameraId

        try {
            characteristics = cameraManager.getCameraCharacteristics(cameraId)
            val map = characteristics?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val sizes = map?.getOutputSizes(SurfaceTexture::class.java)
            val chosen = sizes?.firstOrNull { it.width == 1920 && it.height == 1080 }
                ?: sizes?.firstOrNull { it.width <= 1920 }
                ?: sizes?.first()

            val w = chosen?.width ?: 1920
            val h = chosen?.height ?: 1080
            surfaceTexture.setDefaultBufferSize(w, h)
            previewSurface = Surface(surfaceTexture)

            val jpgSizes = map?.getOutputSizes(ImageFormat.JPEG)
            val bestJpg = jpgSizes?.maxByOrNull { it.width * it.height }
            imageReader = ImageReader.newInstance(
                bestJpg?.width ?: 4000,
                bestJpg?.height ?: 3000,
                ImageFormat.JPEG,
                2
            )

            cameraManager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    cameraDevice = device
                    createSession()
                    onOpened(w, h)
                }
                override fun onDisconnected(device: CameraDevice) {
                    device.close()
                    cameraDevice = null
                }
                override fun onError(device: CameraDevice, error: Int) {
                    device.close()
                    cameraDevice = null
                }
            }, bgHandler)
        } catch (_: Exception) {}
    }

    private fun createSession() {
        val device = cameraDevice ?: return
        val pSurf = previewSurface ?: return
        val readerSurf = imageReader?.surface ?: return

        try {
            previewBuilder = device.createCaptureRequest(
                if (isVideoMode) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW
            ).apply {
                addTarget(pSurf)
            }

            @Suppress("DEPRECATION")
            device.createCaptureSession(
                listOf(pSurf, readerSurf),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        captureSession = session
                        updatePreviewRequest()
                    }
                    override fun onConfigureFailed(session: CameraCaptureSession) {}
                },
                bgHandler
            )
        } catch (_: Exception) {}
    }

    fun updatePreviewRequest() {
        val session = captureSession ?: return
        val builder = previewBuilder ?: return
        val chars = characteristics ?: return

        try {
            builder.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
            builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, evCompensation)
            builder.set(
                CaptureRequest.FLASH_MODE,
                if (flashTorchOn) CameraMetadata.FLASH_MODE_TORCH else CameraMetadata.FLASH_MODE_OFF
            )

            if (ispEdgeOff) {
                builder.set(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_OFF)
            }

            val sensorRect = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            if (sensorRect != null && zoomRatio > 1.01f) {
                val maxZoom = chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 4f
                val z = zoomRatio.coerceIn(1f, maxZoom)
                val cropW = (sensorRect.width() / z).toInt()
                val cropH = (sensorRect.height() / z).toInt()
                val dx = (sensorRect.width() - cropW) / 2
                val dy = (sensorRect.height() - cropH) / 2
                builder.set(CaptureRequest.SCALER_CROP_REGION, Rect(dx, dy, dx + cropW, dy + cropH))
            } else if (sensorRect != null) {
                builder.set(CaptureRequest.SCALER_CROP_REGION, sensorRect)
            }

            if (isVideoMode) {
                val targetFps = videoConfig.fps
                builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(targetFps, targetFps))
                builder.set(
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                    if (videoConfig.enableEis) CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON
                    else CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF
                )
                builder.set(CaptureRequest.CONTROL_AE_LOCK, videoConfig.lockExposureOnRecord)
            } else {
                builder.set(CaptureRequest.CONTROL_AE_LOCK, false)
            }

            session.setRepeatingRequest(builder.build(), null, bgHandler)
        } catch (_: Exception) {}
    }

    fun triggerTapToFocus(normX: Float, normY: Float) {
        val session = captureSession ?: return
        val builder = previewBuilder ?: return
        val sensorRect = characteristics?.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return
        try {
            val cx = (normY * sensorRect.width()).toInt().coerceIn(100, sensorRect.width() - 100)
            val cy = ((1f - normX) * sensorRect.height()).toInt().coerceIn(100, sensorRect.height() - 100)
            val area = MeteringRectangle(cx - 100, cy - 100, 200, 200, MeteringRectangle.METERING_WEIGHT_MAX - 1)
            builder.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(area))
            builder.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(area))
            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
            builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
            session.capture(builder.build(), null, bgHandler)
            builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_IDLE)
            session.setRepeatingRequest(builder.build(), null, bgHandler)
        } catch (_: Exception) {}
    }

    fun capturePhoto(onSaved: (Uri?) -> Unit) {
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val reader = imageReader ?: return

        reader.setOnImageAvailableListener({ r ->
            val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val buf = img.planes[0].buffer
                val bytes = ByteArray(buf.remaining())
                buf.get(bytes)
                val uri = saveJpeg(bytes)
                onSaved(uri)
            } catch (_: Exception) {
                onSaved(null)
            } finally {
                img.close()
            }
        }, bgHandler)

        try {
            val stillBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(reader.surface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, evCompensation)
                set(CaptureRequest.JPEG_QUALITY, 96.toByte())
                val orientation = characteristics?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
                set(CaptureRequest.JPEG_ORIENTATION, orientation)
                if (ispEdgeOff) set(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_OFF)
            }
            session.capture(stillBuilder.build(), null, bgHandler)
        } catch (_: Exception) {
            onSaved(null)
        }
    }

    private fun saveJpeg(bytes: ByteArray): Uri? {
        val name = "LUMINA_${System.currentTimeMillis()}.jpg"
        val cv = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/LuminaPro")
            }
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: return null
        context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
        return uri
    }

    fun closeCamera() {
        try { captureSession?.close() } catch (_: Exception) {}
        try { cameraDevice?.close() } catch (_: Exception) {}
        try { imageReader?.close() } catch (_: Exception) {}
        captureSession = null
        cameraDevice = null
        imageReader = null
    }
}
