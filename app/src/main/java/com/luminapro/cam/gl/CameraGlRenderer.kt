package com.luminapro.cam.gl

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.view.Surface
import com.luminapro.cam.model.LiveGradeParams
import com.luminapro.cam.video.MotoG31VideoRecorder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig as JavaxEglConfig
import javax.microedition.khronos.opengles.GL10

class CameraGlRenderer(
    private val onSurfaceTextureReady: (SurfaceTexture) -> Unit,
    private val onFrameAvailableCallback: () -> Unit
) : GLSurfaceView.Renderer {

    @Volatile var gradeParams: LiveGradeParams = LiveGradeParams()
    @Volatile var liveGradingForVideo: Boolean = true
    @Volatile var isFrontCamera: Boolean = false
    @Volatile var mirrorFront: Boolean = true
    @Volatile var cameraWidth: Int = 1920
    @Volatile var cameraHeight: Int = 1080

    private var viewWidth = 1
    private var viewHeight = 1
    private var program = 0
    private var oesTexId = 0
    private var surfaceTexture: SurfaceTexture? = null
    private val stMatrix = FloatArray(16)

    @Volatile private var pendingRecorder: MotoG31VideoRecorder? = null
    @Volatile private var pendingEncoderSurface: Surface? = null
    @Volatile private var pendingVideoW = 1920
    @Volatile private var pendingVideoH = 1080
    @Volatile private var stopRecordingRequested = false

    private var activeRecorder: MotoG31VideoRecorder? = null
    private var encoderEglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var videoW = 1920
    private var videoH = 1080

    private val vertexBuffer: FloatBuffer = ByteBuffer.allocateDirect(16 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(floatArrayOf(
                -1f, -1f, 0f, 0f,
                 1f, -1f, 1f, 0f,
                -1f,  1f, 0f, 1f,
                 1f,  1f, 1f, 1f
            ))
            position(0)
        }

    fun attachVideoRecorder(recorder: MotoG31VideoRecorder, surface: Surface, width: Int, height: Int) {
        pendingVideoW = width
        pendingVideoH = height
        pendingEncoderSurface = surface
        pendingRecorder = recorder
        stopRecordingRequested = false
    }

    fun detachVideoRecorder() {
        stopRecordingRequested = true
    }

    override fun onSurfaceCreated(gl: GL10?, config: JavaxEglConfig?) {
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        program = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        oesTexId = createOesTexture()
        surfaceTexture = SurfaceTexture(oesTexId).apply {
            setOnFrameAvailableListener { onFrameAvailableCallback() }
        }
        onSurfaceTextureReady(surfaceTexture!!)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewWidth = width.coerceAtLeast(1)
        viewHeight = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, viewWidth, viewHeight)
    }

    override fun onDrawFrame(gl: GL10?) {
        val st = surfaceTexture ?: return
        st.updateTexImage()
        st.getTransformMatrix(stMatrix)

        if (stopRecordingRequested) {
            releaseEncoderSurface()
            stopRecordingRequested = false
        }
        val reqSurface = pendingEncoderSurface
        if (reqSurface != null && encoderEglSurface == EGL14.EGL_NO_SURFACE) {
            createEncoderSurface(reqSurface)
            activeRecorder = pendingRecorder
            videoW = pendingVideoW
            videoH = pendingVideoH
            pendingEncoderSurface = null
            pendingRecorder = null
        }

        GLES30.glViewport(0, 0, viewWidth, viewHeight)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        drawQuad(viewWidth, viewHeight, applyGrade = true)

        val rec = activeRecorder
        if (rec != null && encoderEglSurface != EGL14.EGL_NO_SURFACE) {
            val display = EGL14.eglGetCurrentDisplay()
            val context = EGL14.eglGetCurrentContext()
            val drawSurface = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
            val readSurface = EGL14.eglGetCurrentSurface(EGL14.EGL_READ)

            if (EGL14.eglMakeCurrent(display, encoderEglSurface, encoderEglSurface, context)) {
                GLES30.glViewport(0, 0, videoW, videoH)
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
                drawQuad(videoW, videoH, applyGrade = liveGradingForVideo)
                EGLExt.eglPresentationTimeANDROID(display, encoderEglSurface, rec.currentPresentationTimeNs())
                EGL14.eglSwapBuffers(display, encoderEglSurface)
                EGL14.eglMakeCurrent(display, drawSurface, readSurface, context)
            }
        }
    }

    private fun createEncoderSurface(surface: Surface) {
        val display = EGL14.eglGetCurrentDisplay()
        val attribList = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, 0x0040,
            0x3142, 1,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        EGL14.eglChooseConfig(display, attribList, 0, configs, 0, 1, numConfigs, 0)
        val cfg = configs[0] ?: return
        encoderEglSurface = EGL14.eglCreateWindowSurface(display, cfg, surface, intArrayOf(EGL14.EGL_NONE), 0)
    }

    private fun releaseEncoderSurface() {
        if (encoderEglSurface != EGL14.EGL_NO_SURFACE) {
            val display = EGL14.eglGetCurrentDisplay()
            EGL14.eglDestroySurface(display, encoderEglSurface)
            encoderEglSurface = EGL14.EGL_NO_SURFACE
        }
        activeRecorder = null
    }

    private fun drawQuad(targetW: Int, targetH: Int, applyGrade: Boolean) {
        GLES30.glUseProgram(program)

        val camAspect = cameraHeight.toFloat() / cameraWidth.toFloat()
        val viewAspect = targetW.toFloat() / targetH.toFloat()
        var cropX = 1f
        var cropY = 1f
        if (viewAspect > camAspect) {
            cropY = camAspect / viewAspect
        } else {
            cropX = viewAspect / camAspect
        }

        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(program, "uStMatrix"), 1, false, stMatrix, 0)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "uCropScale"), cropX, cropY)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uMirrorX"), if (isFrontCamera && mirrorFront) 1 else 0)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uApplyGrade"), if (applyGrade) 1 else 0)

        val p = gradeParams
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uProfile"), p.profile.ordinal)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uAmbiance"), p.ambiance)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uGcamHdr"), p.gcamHdr)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uWarmth"), p.warmth + p.sensorCalibration)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uContrast"), p.contrast)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uSaturation"), p.saturation)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uVignette"), p.vignette)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uCameraTex"), 0)

        vertexBuffer.position(0)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, vertexBuffer)

        vertexBuffer.position(2)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, vertexBuffer)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
    }

    private fun createOesTexture(): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, ids[0])
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        return ids[0]
    }

    private fun buildProgram(vs: String, fs: String): Int {
        val v = compileShader(GLES30.GL_VERTEX_SHADER, vs)
        val f = compileShader(GLES30.GL_FRAGMENT_SHADER, fs)
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, v)
        GLES30.glAttachShader(prog, f)
        GLES30.glLinkProgram(prog)
        GLES30.glDeleteShader(v)
        GLES30.glDeleteShader(f)
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, src)
        GLES30.glCompileShader(s)
        return s
    }

    companion object {
        private const val VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUv;
uniform mat4 uStMatrix;
uniform vec2 uCropScale;
uniform int uMirrorX;
out vec2 vUv;
void main() {
    vec2 uv = aUv;
    if (uMirrorX == 1) uv.x = 1.0 - uv.x;
    uv = (uv - 0.5) * uCropScale + 0.5;
    vUv = (uStMatrix * vec4(uv, 0.0, 1.0)).xy;
    gl_Position = vec4(aPos, 0.0, 1.0);
}
"""

        private const val FRAGMENT_SHADER = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision mediump float;

in vec2 vUv;
out vec4 fragColor;

uniform samplerExternalOES uCameraTex;
uniform int uApplyGrade;
uniform int uProfile;
uniform float uAmbiance;
uniform float uGcamHdr;
uniform float uWarmth;
uniform float uContrast;
uniform float uSaturation;
uniform float uVignette;

float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }

void main() {
    vec3 col = texture(uCameraTex, vUv).rgb;
    if (uApplyGrade == 0) {
        fragColor = vec4(col, 1.0);
        return;
    }

    if (uGcamHdr > 0.01) {
        float y = luma(col);
        col += pow(1.0 - y, 2.3) * uGcamHdr * 0.30;
        col -= smoothstep(0.7, 1.0, y) * uGcamHdr * 0.16;
    }

    if (abs(uAmbiance) > 0.005) {
        float y = luma(col);
        float mid = 1.0 - abs(y * 2.0 - 1.0);
        col += vec3(uAmbiance * 0.14 * mid);
        col = mix(vec3(luma(col)), col, 1.0 + uAmbiance * 0.25);
    }

    if (uProfile == 1) {
        col = (col - 0.5) * 1.14 + 0.5;
        col = mix(vec3(luma(col)), col, 1.10);
    } else if (uProfile == 2) {
        col = mix(vec3(luma(col)), col, 1.24);
    } else if (uProfile == 3) {
        col.r += 0.06; col.b -= 0.05;
    } else if (uProfile == 4) {
        col.b += 0.06; col.r -= 0.04;
    } else if (uProfile == 5) {
        float g = luma(col);
        col = vec3((g - 0.5) * 1.18 + 0.5);
    }

    col = (col - 0.5) * (1.0 + uContrast) + 0.5;
    col.r += uWarmth * 0.12;
    col.b -= uWarmth * 0.12;
    if (uProfile != 5) {
        col = mix(vec3(luma(col)), col, 1.0 + uSaturation);
    }

    if (uVignette > 0.01) {
        float d = distance(vUv, vec2(0.5));
        col *= smoothstep(0.95, 0.35, d * (0.85 + uVignette * 0.65));
    }

    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
"""
    }
}
