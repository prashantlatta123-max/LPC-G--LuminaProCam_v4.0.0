package com.luminapro.cam.video

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.view.Surface
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

class MotoG31VideoRecorder(
    private val context: Context,
    private val config: MotoG31VideoConfig
) {
    var inputSurface: Surface? = null
        private set

    private var videoCodec: MediaCodec? = null
    private var audioCodec: MediaCodec? = null
    private var audioRecord: AudioRecord? = null
    private var muxer: MediaMuxer? = null
    private var pfd: ParcelFileDescriptor? = null

    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var muxerStarted = false
    private val isRecording = AtomicBoolean(false)
    private val muxerLock = Any()

    private var startTimeNs = 0L
    private var videoDrainThread: Thread? = null
    private var audioThread: Thread? = null

    private val hasAudio: Boolean
        get() = config.audioSource != G31AudioSource.MUTE

    @SuppressLint("MissingPermission")
    fun start(orientationDegrees: Int = 90): Surface {
        val name = "LUMINA_VID_${System.currentTimeMillis()}.mp4"
        val cv = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/LuminaPro")
            }
        }
        val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv)
            ?: throw IllegalStateException("MediaStore video URI create failed")
        pfd = context.contentResolver.openFileDescriptor(uri, "w")
            ?: throw IllegalStateException("FileDescriptor open failed")

        muxer = MediaMuxer(pfd!!.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).apply {
            setOrientationHint(orientationDegrees)
        }

        val vFormat = MediaFormat.createVideoFormat(
            MediaFormat.MIMETYPE_VIDEO_AVC,
            config.resolution.width,
            config.resolution.height
        ).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, config.bitrate.bps)
            setInteger(MediaFormat.KEY_FRAME_RATE, config.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        videoCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
            configure(vFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = createInputSurface()
            start()
        }

        if (hasAudio) {
            val sampleRate = 44100
            val aFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }
            audioCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(aFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }

            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            val src = if (config.audioSource == G31AudioSource.CAMCORDER) {
                MediaRecorder.AudioSource.CAMCORDER
            } else {
                MediaRecorder.AudioSource.MIC
            }
            audioRecord = AudioRecord(
                src, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf * 2
            ).apply { startRecording() }
        }

        startTimeNs = System.nanoTime()
        isRecording.set(true)

        videoDrainThread = Thread { drainVideoLoop() }.apply { start() }
        if (hasAudio) {
            audioThread = Thread { recordAndDrainAudioLoop() }.apply { start() }
        }

        return inputSurface!!
    }

    fun currentPresentationTimeNs(): Long = (System.nanoTime() - startTimeNs).coerceAtLeast(0L)

    fun stop() {
        if (!isRecording.getAndSet(false)) return
        try { videoCodec?.signalEndOfInputStream() } catch (_: Exception) {}

        videoDrainThread?.join(2000)
        audioThread?.join(2000)

        try { audioRecord?.stop(); audioRecord?.release() } catch (_: Exception) {}
        try { videoCodec?.stop(); videoCodec?.release() } catch (_: Exception) {}
        try { audioCodec?.stop(); audioCodec?.release() } catch (_: Exception) {}
        try {
            if (muxerStarted) muxer?.stop()
            muxer?.release()
        } catch (_: Exception) {}
        try { pfd?.close() } catch (_: Exception) {}

        inputSurface?.release()
        inputSurface = null
        muxerStarted = false
        videoTrackIndex = -1
        audioTrackIndex = -1
    }

    private fun tryStartMuxerLocked() {
        val videoReady = videoTrackIndex >= 0
        val audioReady = !hasAudio || audioTrackIndex >= 0
        if (!muxerStarted && videoReady && audioReady) {
            muxer?.start()
            muxerStarted = true
        }
    }

    private fun drainVideoLoop() {
        val codec = videoCodec ?: return
        val info = MediaCodec.BufferInfo()
        while (true) {
            val outIdx = codec.dequeueOutputBuffer(info, 10_000)
            when {
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        videoTrackIndex = muxer!!.addTrack(codec.outputFormat)
                        tryStartMuxerLocked()
                    }
                }
                outIdx >= 0 -> {
                    val buf = codec.getOutputBuffer(outIdx)
                    if (buf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        synchronized(muxerLock) {
                            if (muxerStarted) {
                                buf.position(info.offset)
                                buf.limit(info.offset + info.size)
                                muxer?.writeSampleData(videoTrackIndex, buf, info)
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
                !isRecording.get() && outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> break
            }
        }
    }

    private fun recordAndDrainAudioLoop() {
        val codec = audioCodec ?: return
        val rec = audioRecord ?: return
        val info = MediaCodec.BufferInfo()
        val tempBuf = ByteArray(2048)

        while (isRecording.get()) {
            val read = rec.read(tempBuf, 0, tempBuf.size)
            if (read > 0) {
                val inIdx = codec.dequeueInputBuffer(10_000)
                if (inIdx >= 0) {
                    val inBuf: ByteBuffer? = codec.getInputBuffer(inIdx)
                    inBuf?.clear()
                    inBuf?.put(tempBuf, 0, read)
                    val ptsUs = (System.nanoTime() - startTimeNs) / 1000L
                    codec.queueInputBuffer(inIdx, 0, read, ptsUs, 0)
                }
            }
            drainAudioEncoder(codec, info, eos = false)
        }
        val inIdx = codec.dequeueInputBuffer(10_000)
        if (inIdx >= 0) {
            codec.queueInputBuffer(inIdx, 0, 0, (System.nanoTime() - startTimeNs) / 1000L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        }
        drainAudioEncoder(codec, info, eos = true)
    }

    private fun drainAudioEncoder(codec: MediaCodec, info: MediaCodec.BufferInfo, eos: Boolean) {
        while (true) {
            val outIdx = codec.dequeueOutputBuffer(info, if (eos) 10_000 else 0)
            when {
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        audioTrackIndex = muxer!!.addTrack(codec.outputFormat)
                        tryStartMuxerLocked()
                    }
                }
                outIdx >= 0 -> {
                    val buf = codec.getOutputBuffer(outIdx)
                    if (buf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        synchronized(muxerLock) {
                            if (muxerStarted) {
                                buf.position(info.offset)
                                buf.limit(info.offset + info.size)
                                muxer?.writeSampleData(audioTrackIndex, buf, info)
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
                else -> break
            }
        }
    }
}
