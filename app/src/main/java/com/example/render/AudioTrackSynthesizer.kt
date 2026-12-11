package com.example.render

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.model.VideoProductionPlan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

private const val TAG = "AudioTrackSynth"
private const val SAMPLE_RATE = 44100
private const val CHANNEL_COUNT = 1
private const val AAC_BITRATE = 128_000

class AudioTrackSynthesizer(private val context: Context) {

    data class ChapterVoicePcm(
        val startSample: Long,
        val samples: ShortArray
    )

    suspend fun synthesizeToM4a(
        plan: VideoProductionPlan,
        enableVoiceover: Boolean,
        outputAudioFile: File,
        onProgress: (Float) -> Unit
    ) = withContext(Dispatchers.IO) {
        val tempWavFiles = mutableListOf<File>()
        try {
            val chapterVoices = if (enableVoiceover) {
                synthesizeAllChapters(plan, tempWavFiles, onProgress)
            } else {
                emptyList()
            }

            encodePcmStreamToAac(
                totalDurationSeconds = plan.totalDurationSeconds,
                chapterVoices = chapterVoices,
                outputFile = outputAudioFile,
                onProgress = onProgress
            )
        } finally {
            tempWavFiles.forEach { runCatching { it.delete() } }
        }
    }

    private suspend fun synthesizeAllChapters(
        plan: VideoProductionPlan,
        tempFiles: MutableList<File>,
        onProgress: (Float) -> Unit
    ): List<ChapterVoicePcm> {
        val ttsDeferred = CompletableDeferred<TextToSpeech?>()
        var ttsInstance: TextToSpeech? = null
        withContext(Dispatchers.Main) {
            ttsInstance = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    ttsDeferred.complete(ttsInstance)
                } else {
                    ttsDeferred.complete(null)
                }
            }
        }

        val tts = withTimeoutOrNull(5_000L) { ttsDeferred.await() }
        if (tts == null) {
            Log.w(TAG, "TextToSpeech unavailable; continuing with ambient cinematic score only.")
            withContext(Dispatchers.Main) { runCatching { ttsInstance?.shutdown() } }
            return emptyList()
        }

        val voices = mutableListOf<ChapterVoicePcm>()
        try {
            val sampleText = plan.chapters.firstOrNull()?.narration.orEmpty()
            val hasArabic = sampleText.any { it in '\u0600'..'\u06FF' }
            val desiredLocale = if (hasArabic) Locale("ar") else Locale.US
            val langResult = tts.setLanguage(desiredLocale)
            if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                Log.w(TAG, "Desired TTS locale $desiredLocale missing/unsupported; using default.")
            }
            tts.setSpeechRate(0.95f)

            plan.chapters.forEachIndexed { index, chapter ->
                currentCoroutineContext().ensureActive()
                val text = chapter.narration.trim()
                if (text.isNotEmpty()) {
                    val wavFile = File(context.cacheDir, "tts_${UUID.randomUUID()}.wav")
                    tempFiles.add(wavFile)
                    val ok = synthesizeSingleUtterance(tts, text, wavFile)
                    if (ok && wavFile.exists() && wavFile.length() > 44) {
                        val pcm = readWavAsMono44100(wavFile)
                        if (pcm.isNotEmpty()) {
                            voices.add(
                                ChapterVoicePcm(
                                    startSample = chapter.startSeconds.toLong() * SAMPLE_RATE,
                                    samples = pcm
                                )
                            )
                        }
                    }
                }
                onProgress(((index + 1).toFloat() / plan.chapters.size) * 0.5f)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Error during TTS synthesis; using available audio.", e)
        } finally {
            withContext(Dispatchers.Main) {
                runCatching {
                    tts.stop()
                    tts.shutdown()
                }
            }
        }
        return voices
    }

    private suspend fun synthesizeSingleUtterance(
        tts: TextToSpeech,
        text: String,
        targetFile: File
    ): Boolean {
        val utteranceId = UUID.randomUUID().toString()
        val done = CompletableDeferred<Boolean>()
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) {
                if (id == utteranceId) done.complete(true)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) {
                if (id == utteranceId) done.complete(false)
            }

            override fun onError(id: String?, errorCode: Int) {
                if (id == utteranceId) done.complete(false)
            }
        })
        val params = Bundle()
        val res = tts.synthesizeToFile(text.take(3500), params, targetFile, utteranceId)
        if (res != TextToSpeech.SUCCESS) return false
        return withTimeoutOrNull(18_000L) { done.await() } ?: false
    }

    private fun readWavAsMono44100(wavFile: File): ShortArray {
        return try {
            RandomAccessFile(wavFile, "r").use { raf ->
                val bytes = ByteArray(raf.length().toInt())
                raf.readFully(bytes)
                if (bytes.size < 44) return ShortArray(0)
                val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

                var pos = 12
                var srcSampleRate = 22050
                var srcChannels = 1
                var bitsPerSample = 16
                var dataStart = -1
                var dataSize = 0

                while (pos + 8 <= bytes.size) {
                    val chunkId = String(bytes, pos, 4, Charsets.US_ASCII)
                    val chunkSize = buf.getInt(pos + 4)
                    val bodyPos = pos + 8
                    if (chunkId == "fmt " && bodyPos + 16 <= bytes.size) {
                        srcChannels = buf.getShort(bodyPos + 2).toInt().coerceAtLeast(1)
                        srcSampleRate = buf.getInt(bodyPos + 4).coerceAtLeast(8000)
                        bitsPerSample = buf.getShort(bodyPos + 14).toInt().coerceAtLeast(8)
                    } else if (chunkId == "data") {
                        dataStart = bodyPos
                        dataSize = min(chunkSize, bytes.size - bodyPos)
                        break
                    }
                    pos = bodyPos + chunkSize + (chunkSize % 2)
                }

                if (dataStart < 0 || dataSize <= 0 || bitsPerSample != 16) {
                    return ShortArray(0)
                }

                val frameBytes = srcChannels * 2
                val srcFrames = dataSize / frameBytes
                val monoSrc = ShortArray(srcFrames)
                for (i in 0 until srcFrames) {
                    var sum = 0
                    val base = dataStart + i * frameBytes
                    for (c in 0 until srcChannels) {
                        sum += buf.getShort(base + c * 2).toInt()
                    }
                    monoSrc[i] = (sum / srcChannels).toShort()
                }

                if (srcSampleRate == SAMPLE_RATE) return monoSrc

                val ratio = SAMPLE_RATE.toDouble() / srcSampleRate.toDouble()
                val outLen = (srcFrames * ratio).toInt().coerceAtLeast(1)
                val resampled = ShortArray(outLen)
                for (i in 0 until outLen) {
                    val srcPos = i / ratio
                    val idx0 = srcPos.toInt().coerceIn(0, srcFrames - 1)
                    val idx1 = (idx0 + 1).coerceIn(0, srcFrames - 1)
                    val frac = srcPos - idx0
                    val s = monoSrc[idx0] * (1.0 - frac) + monoSrc[idx1] * frac
                    resampled[i] = s.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
                resampled
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed parsing WAV ${wavFile.name}", e)
            ShortArray(0)
        }
    }

    private suspend fun encodePcmStreamToAac(
        totalDurationSeconds: Int,
        chapterVoices: List<ChapterVoicePcm>,
        outputFile: File,
        onProgress: (Float) -> Unit
    ) {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, CHANNEL_COUNT).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, AAC_BITRATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }

        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()

        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        var muxerStarted = false

        val bufferInfo = MediaCodec.BufferInfo()
        val totalSamples = totalDurationSeconds.toLong() * SAMPLE_RATE
        val chunkSamples = 2048
        var currentSample = 0L
        var inputDone = false
        var outputDone = false

        // Warm cinematic pad harmonic frequencies (C minor / D Dorian atmospheric chord)
        val baseFreq1 = 130.81 // C3
        val baseFreq2 = 196.00 // G3
        val baseFreq3 = 233.08 // Bb3

        try {
            while (!outputDone) {
                currentCoroutineContext().ensureActive()

                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(10_000L)
                    if (inIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inIndex)!!
                        inputBuffer.clear()

                        if (currentSample >= totalSamples) {
                            codec.queueInputBuffer(
                                inIndex,
                                0,
                                0,
                                (currentSample * 1_000_000L) / SAMPLE_RATE,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        } else {
                            val count = min(chunkSamples.toLong(), totalSamples - currentSample).toInt()
                            val ptsUs = (currentSample * 1_000_000L) / SAMPLE_RATE
                            val byteBuf = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)

                            for (i in 0 until count) {
                                val gIdx = currentSample + i
                                val tSec = gIdx.toDouble() / SAMPLE_RATE

                                // Gentle fade-in (2s) and fade-out (3s)
                                val fadeIn = (tSec / 2.0).coerceIn(0.0, 1.0)
                                val fadeOut = ((totalDurationSeconds - tSec) / 3.0).coerceIn(0.0, 1.0)
                                val lfo = 0.72 + 0.28 * sin(2.0 * PI * 0.08 * tSec)

                                val padRaw = (
                                    0.55 * sin(2.0 * PI * baseFreq1 * tSec) +
                                        0.30 * sin(2.0 * PI * baseFreq2 * tSec) +
                                        0.15 * sin(2.0 * PI * baseFreq3 * tSec)
                                    ) * lfo

                                var voiceSample = 0.0
                                var voiceActive = false
                                for (v in chapterVoices) {
                                    val offset = gIdx - v.startSample
                                    if (offset >= 0 && offset < v.samples.size) {
                                        voiceSample += v.samples[offset.toInt()] / 32767.0
                                        voiceActive = true
                                    }
                                }

                                val padGain = if (voiceActive) 0.04 else 0.11
                                val mixed = (padRaw * padGain + voiceSample * 0.85) * fadeIn * fadeOut
                                val clamped = (mixed * 32767.0)
                                    .toInt()
                                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                                    .toShort()
                                byteBuf.putShort(clamped)
                            }

                            inputBuffer.put(byteBuf.array())
                            codec.queueInputBuffer(inIndex, 0, count * 2, ptsUs, 0)
                            currentSample += count
                            onProgress(0.5f + (currentSample.toFloat() / totalSamples.coerceAtLeast(1L)) * 0.5f)
                        }
                    }
                }

                val outIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            trackIndex = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    outIndex >= 0 -> {
                        val encodedData = codec.getOutputBuffer(outIndex)!!
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                            bufferInfo.size = 0
                        }
                        if (bufferInfo.size != 0 && muxerStarted) {
                            encodedData.position(bufferInfo.offset)
                            encodedData.limit(bufferInfo.offset + bufferInfo.size)
                            muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            if (muxerStarted) {
                runCatching { muxer.stop() }
            }
            runCatching { muxer.release() }
        }
    }
}
