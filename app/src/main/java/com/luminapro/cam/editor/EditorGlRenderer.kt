package com.luminapro.cam.editor

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig as JavaxEglConfig
import javax.microedition.khronos.opengles.GL10

class EditorGlRenderer : GLSurfaceView.Renderer {

    @Volatile var params: EditParams = EditParams()
    @Volatile var showOriginal: Boolean = false

    private var pendingPhoto: Bitmap? = null
    private var pendingMask: Bitmap? = null
    private var photoWidth = 1
    private var photoHeight = 1
    private var viewWidth = 1
    private var viewHeight = 1

    private var program = 0
    private var photoTexId = 0
    private var maskTexId = 0
    private var hasMask = false

    private val vertexBuffer: FloatBuffer = ByteBuffer.allocateDirect(16 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(floatArrayOf(
                -1f, -1f, 0f, 1f,
                 1f, -1f, 1f, 1f,
                -1f,  1f, 0f, 0f,
                 1f,  1f, 1f, 0f
            ))
            position(0)
        }

    fun setBitmaps(photo: Bitmap, mask: Bitmap?) {
        pendingPhoto = photo
        pendingMask = mask
        photoWidth = photo.width
        photoHeight = photo.height
    }

    override fun onSurfaceCreated(gl: GL10?, config: JavaxEglConfig?) {
        GLES30.glClearColor(0.05f, 0.05f, 0.06f, 1f)
        program = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        photoTexId = createTexture()
        maskTexId = createTexture()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewWidth = width.coerceAtLeast(1)
        viewHeight = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, viewWidth, viewHeight)
    }

    override fun onDrawFrame(gl: GL10?) {
        pendingPhoto?.let { bmp ->
            uploadBitmap(photoTexId, bmp)
            pendingPhoto = null
        }
        pendingMask?.let { m ->
            uploadBitmap(maskTexId, m)
            hasMask = true
            pendingMask = null
        }

        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        drawPass(viewWidth, viewHeight, flipY = false)
    }

    private fun drawPass(targetW: Int, targetH: Int, flipY: Boolean) {
        GLES30.glUseProgram(program)

        val rotated = (params.rotationDegrees % 180 != 0)
        val effW = if (rotated) photoHeight.toFloat() else photoWidth.toFloat()
        val effH = if (rotated) photoWidth.toFloat() else photoHeight.toFloat()
        val imgAspect = effW / effH
        val viewAspect = targetW.toFloat() / targetH.toFloat()

        var scaleX = 1f
        var scaleY = 1f
        if (imgAspect > viewAspect) {
            scaleY = viewAspect / imgAspect
        } else {
            scaleX = imgAspect / viewAspect
        }
        if (flipY) scaleY = -scaleY

        GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "uScale"), scaleX, scaleY)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uRotation"), params.rotationDegrees)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(program, "uTexelSize"), 1f / photoWidth, 1f / photoHeight)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uShowOriginal"), if (showOriginal) 1 else 0)

        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uGcamHdr"), params.gcamHdr)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uAmbiance"), params.ambiance)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uExposure"), params.exposure)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uContrast"), params.contrast)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uHighlights"), params.highlights)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uShadows"), params.shadows)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uWhites"), params.whites)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uBlacks"), params.blacks)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uWarmth"), params.warmth)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uTint"), params.tint)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uSaturation"), params.saturation)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uVibrance"), params.vibrance)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uPop"), params.popStructure)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uVignette"), params.vignette)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uGrain"), params.grain)

        val blurStrength = if (params.portraitEnabled && hasMask) {
            ((8.0f - params.apertureFStop) / 6.6f).coerceIn(0f, 1f)
        } else 0f
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uBlurStrength"), blurStrength)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uBokehShape"), params.bokehShape)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uBokehHighlight"), params.bokehHighlight)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uEdgeRefine"), params.edgeRefine)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(program, "uDepthFalloff"), params.depthFalloff)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uInvertFocus"), if (params.invertFocus) 1 else 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, photoTexId)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uPhoto"), 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, maskTexId)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uMask"), 1)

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

    fun exportFullResBitmap(fullPhoto: Bitmap, fullMask: Bitmap?, editParams: EditParams): Bitmap {
        val rotated = (editParams.rotationDegrees % 180 != 0)
        val outW = if (rotated) fullPhoto.height else fullPhoto.width
        val outH = if (rotated) fullPhoto.width else fullPhoto.height

        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        EGL14.eglInitialize(display, version, 0, version, 1)

        val attribList = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, 0x0040,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        EGL14.eglChooseConfig(display, attribList, 0, configs, 0, 1, numConfigs, 0)

        val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
        val context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)

        val pbufferAttribs = intArrayOf(EGL14.EGL_WIDTH, outW, EGL14.EGL_HEIGHT, outH, EGL14.EGL_NONE)
        val surface = EGL14.eglCreatePbufferSurface(display, configs[0], pbufferAttribs, 0)
        EGL14.eglMakeCurrent(display, surface, surface, context)

        val tempRenderer = EditorGlRenderer().apply {
            params = editParams.copy()
            showOriginal = false
            photoWidth = fullPhoto.width
            photoHeight = fullPhoto.height
            program = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            photoTexId = createTexture()
            maskTexId = createTexture()
            uploadBitmap(photoTexId, fullPhoto)
            if (fullMask != null) {
                uploadBitmap(maskTexId, fullMask)
                hasMask = true
            }
        }

        GLES30.glViewport(0, 0, outW, outH)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        tempRenderer.drawPass(outW, outH, flipY = true)
        GLES30.glFinish()

        val pixelBuffer = ByteBuffer.allocateDirect(outW * outH * 4).order(ByteOrder.nativeOrder())
        GLES30.glReadPixels(0, 0, outW, outH, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixelBuffer)
        pixelBuffer.rewind()

        val result = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        result.copyPixelsFromBuffer(pixelBuffer)

        GLES30.glDeleteTextures(2, intArrayOf(tempRenderer.photoTexId, tempRenderer.maskTexId), 0)
        GLES30.glDeleteProgram(tempRenderer.program)
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, surface)
        EGL14.eglDestroyContext(display, context)
        EGL14.eglTerminate(display)

        return result
    }

    private fun createTexture(): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        return ids[0]
    }

    private fun uploadBitmap(texId: Int, bmp: Bitmap) {
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
    }

    private fun buildProgram(vs: String, fs: String): Int {
        val vShader = compileShader(GLES30.GL_VERTEX_SHADER, vs)
        val fShader = compileShader(GLES30.GL_FRAGMENT_SHADER, fs)
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vShader)
        GLES30.glAttachShader(prog, fShader)
        GLES30.glLinkProgram(prog)
        GLES30.glDeleteShader(vShader)
        GLES30.glDeleteShader(fShader)
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, src)
        GLES30.glCompileShader(shader)
        return shader
    }

    companion object {
        private const val VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUv;
uniform vec2 uScale;
uniform int uRotation;
out vec2 vUv;
void main() {
    vec2 uv = aUv - 0.5;
    if (uRotation == 90) {
        uv = vec2(uv.y, -uv.x);
    } else if (uRotation == 180) {
        uv = vec2(-uv.x, -uv.y);
    } else if (uRotation == 270) {
        uv = vec2(-uv.y, uv.x);
    }
    vUv = uv + 0.5;
    gl_Position = vec4(aPos * uScale, 0.0, 1.0);
}
"""

        private const val FRAGMENT_SHADER = """#version 300 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uPhoto;
uniform sampler2D uMask;
uniform vec2 uTexelSize;
uniform int uShowOriginal;

uniform float uGcamHdr;
uniform float uAmbiance;
uniform float uExposure;
uniform float uContrast;
uniform float uHighlights;
uniform float uShadows;
uniform float uWhites;
uniform float uBlacks;
uniform float uWarmth;
uniform float uTint;
uniform float uSaturation;
uniform float uVibrance;
uniform float uPop;
uniform float uVignette;
uniform float uGrain;

uniform float uBlurStrength;
uniform int uBokehShape;
uniform float uBokehHighlight;
uniform float uEdgeRefine;
uniform float uDepthFalloff;
uniform int uInvertFocus;

float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float refinedMask(vec2 uv) {
    float centerM = texture(uMask, uv).r;
    if (uEdgeRefine <= 0.01) return centerM;
    vec3 centerCol = texture(uPhoto, uv).rgb;
    float sumM = centerM;
    float sumW = 1.0;
    vec2 stepUv = uTexelSize * 2.5;
    for (int x = -1; x <= 1; x++) {
        for (int y = -1; y <= 1; y++) {
            if (x == 0 && y == 0) continue;
            vec2 off = vec2(float(x), float(y)) * stepUv;
            vec3 nCol = texture(uPhoto, uv + off).rgb;
            float nMask = texture(uMask, uv + off).r;
            float w = exp(-length(nCol - centerCol) * (10.0 + uEdgeRefine * 18.0));
            sumM += nMask * w;
            sumW += w;
        }
    }
    return smoothstep(0.32, 0.68, sumM / sumW);
}

vec3 applyDslrBokeh(vec2 uv, vec3 baseCol) {
    float fgMask = refinedMask(uv);
    float bgFactor = (uInvertFocus == 1) ? fgMask : (1.0 - fgMask);
    float depthGrad = mix(1.0, clamp(1.35 - uv.y * 0.7, 0.45, 1.35), uDepthFalloff);
    float radius = uBlurStrength * bgFactor * depthGrad * 18.0;
    if (radius < 0.35) return baseCol;

    vec3 acc = vec3(0.0);
    float totalW = 0.0;
    for (int r = 1; r <= 3; r++) {
        float rf = float(r) / 3.0;
        for (int s = 0; s < 8; s++) {
            float angle = (float(s) / 8.0) * 6.2831853 + float(r) * 0.4;
            vec2 dir = vec2(cos(angle), sin(angle));
            if (uBokehShape == 1) {
                vec2 fc = uv - 0.5;
                float sw = length(fc) * 1.6;
                dir = mat2(cos(sw), -sin(sw), sin(sw), cos(sw)) * vec2(dir.x * 1.25, dir.y * 0.78);
            } else if (uBokehShape == 2) {
                float hex = cos(3.14159 / 6.0) / cos(mod(angle, 1.04719) - 0.52359);
                dir *= clamp(hex, 0.8, 1.15);
            } else if (uBokehShape == 3) {
                dir = vec2(dir.x * 0.55, dir.y * 1.65);
            }
            vec2 sUv = clamp(uv + dir * radius * rf * uTexelSize, 0.001, 0.999);
            float sFg = texture(uMask, sUv).r;
            float sBg = (uInvertFocus == 1) ? sFg : (1.0 - sFg);
            float bleedGuard = mix(0.15, 1.0, sBg);
            vec3 sCol = texture(uPhoto, sUv).rgb;
            float specBoost = 1.0 + smoothstep(0.65, 1.0, luma(sCol)) * uBokehHighlight * 3.2;
            float ringW = (uBokehShape == 4) ? mix(0.4, 2.2, rf) : (1.2 - rf * 0.3);
            float w = bleedGuard * specBoost * ringW;
            acc += sCol * w;
            totalW += w;
        }
    }
    vec3 blurred = (totalW > 0.001) ? (acc / totalW) : baseCol;
    return mix(baseCol, blurred, smoothstep(0.05, 0.55, bgFactor));
}

vec3 applyGcamHdr(vec2 uv, vec3 col) {
    if (uGcamHdr <= 0.01 && uPop <= 0.01) return col;
    vec2 off = uTexelSize * 2.2;
    vec3 blur = (
        texture(uPhoto, uv + vec2(off.x, 0.0)).rgb +
        texture(uPhoto, uv - vec2(off.x, 0.0)).rgb +
        texture(uPhoto, uv + vec2(0.0, off.y)).rgb +
        texture(uPhoto, uv - vec2(0.0, off.y)).rgb
    ) * 0.25;
    vec3 detail = col - blur;
    if (uGcamHdr > 0.01) {
        float y = luma(col);
        col = col + pow(1.0 - y, 2.4) * uGcamHdr * 0.42 - smoothstep(0.65, 1.0, y) * uGcamHdr * 0.22;
        col += detail * (uGcamHdr * 0.45);
        col = mix(col, col * col * (3.0 - 2.0 * col), uGcamHdr * 0.18);
    }
    if (uPop > 0.01) col += detail * (uPop * 0.85);
    return clamp(col, 0.0, 1.0);
}

void main() {
    vec3 col = texture(uPhoto, vUv).rgb;
    if (uShowOriginal == 1) {
        fragColor = vec4(col, 1.0);
        return;
    }
    if (uBlurStrength > 0.01) col = applyDslrBokeh(vUv, col);
    col = applyGcamHdr(vUv, col);
    col *= pow(2.0, uExposure);

    if (abs(uAmbiance) > 0.005) {
        float y = luma(col);
        float midMask = 1.0 - abs(y * 2.0 - 1.0);
        col += vec3(uAmbiance * 0.16 * midMask);
        col = mix(vec3(luma(col)), col, 1.0 + uAmbiance * 0.28);
    }

    float lum = luma(col);
    col += uShadows * 0.35 * pow(1.0 - clamp(lum, 0.0, 1.0), 2.0);
    col += uHighlights * 0.35 * pow(clamp(lum, 0.0, 1.0), 2.0);
    col += uWhites * 0.25 * smoothstep(0.6, 1.0, lum);
    col += uBlacks * 0.25 * (1.0 - smoothstep(0.0, 0.35, lum));
    col = (col - 0.5) * (1.0 + uContrast) + 0.5;
    col.r += uWarmth * 0.14;
    col.b -= uWarmth * 0.14;
    col.g += uTint * 0.12;

    float sat = max(col.r, max(col.g, col.b)) - min(col.r, min(col.g, col.b));
    col = mix(vec3(luma(col)), col, 1.0 + uSaturation + (1.0 - sat) * uVibrance);

    if (uVignette > 0.01) {
        float dist = distance(vUv, vec2(0.5));
        col *= smoothstep(0.95, 0.35, dist * (0.85 + uVignette * 0.7));
    }
    if (uGrain > 0.01) {
        col += vec3((hash12(vUv * 800.0) - 0.5) * uGrain * 0.22);
    }
    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
"""
    }
}
