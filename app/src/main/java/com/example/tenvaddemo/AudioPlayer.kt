package com.example.tenvaddemo

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
/**
 * 音频播放器
 *
 * 用于播放录制的 PCM 音频数据。
 * 这个类负责将 ShortArray 格式的 PCM 音频数据通过 AudioTrack 播放出来。
 *
 * ============== 音频格式 ==============
 * - 采样率: 16kHz (与录制时一致)
 * - 声道: 单声道 (Mono)
 * - 格式: 16-bit PCM
 *
 * ============== 变声模式 ==============
 * 1. 简化模式 (Simple): 纯 Kotlin 算法实现，无需额外库
 * 2. SoundTouch 模式: 基于 SoundTouch 库的专业音效处理，音质更好
 *
 * ============== 播放流程 ==============
 * 1. 调用 play(audioData) 开始播放
 * 2. 应用选定的音效效果
 * 3. 播放完成后自动调用 onPlaybackComplete 回调
 * 4. 可以调用 stop() 随时停止播放
 */
class AudioPlayer {
    companion object {
        private const val TAG = "AudioPlayer"

        /** 采样率: 16kHz，与 TEN VAD 和 AudioRecorder 保持一致 */
        private const val SAMPLE_RATE = TenVad.SAMPLE_RATE  // 16000

        /** 变声模式：简化版（纯算法） */
        const val MODE_SIMPLE = 0

        /** 变声模式：SoundTouch 专业版 */
        const val MODE_SOUNDTOUCH = 1
    }

    /**
     * 播放状态枚举
     */
    enum class PlaybackState {
        /** 空闲状态: 没有在播放 */
        IDLE,

        /** 播放中: 正在播放音频 */
        PLAYING
    }

    // ============== 状态流 (用于 UI 观察) ==============

    /** 当前播放状态 */
    private val _state = MutableStateFlow(PlaybackState.IDLE)
    val state: StateFlow<PlaybackState> = _state

    /** 播放进度，范围 [0.0, 1.0] */
    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress

    // ============== 内部组件 ==============

    /** Android 音频播放器 */
    private var audioTrack: AudioTrack? = null

    /** 播放协程任务 */
    private var playJob: Job? = null

    /** 播放完成回调 */
    var onPlaybackComplete: (() -> Unit)? = null

    /** 变声处理器 */
    private val voiceProcessor = VoiceProcessor()

    /** SoundTouch 变声处理器 */
    private var soundTouchProcessor: net.surina.soundtouch.SoundTouchVoiceProcessor? = null

    /** 当前选中的音效类型 */
    private var currentEffectType = VoiceProcessor.NORMAL

    /** 当前变声模式：0=简化版，1=SoundTouch专业版 */
    private var currentMode = MODE_SIMPLE

    /**
     * 初始化（需要在 Activity 中调用）
     */
    fun init(context: Context) {
        // 初始化 SoundTouch 处理器
        soundTouchProcessor = net.surina.soundtouch.SoundTouchVoiceProcessor(context)
        Log.d(TAG, "AudioPlayer initialized")
    }

    /**
     * 释放资源（需要在 Activity onDestroy 中调用）
     */
    fun release() {
        Log.d(TAG, "AudioPlayer released")
    }

    /**
     * 设置变声模式
     *
     * @param mode MODE_SIMPLE(0) 或 MODE_SOUNDTOUCH(1)
     */
    fun setVoiceMode(mode: Int) {
        if (mode in 0..1) {
            currentMode = mode
            Log.d(TAG, "Voice mode set to: ${if (mode == MODE_SIMPLE) "Simple" else "SoundTouch"}")
        }
    }

    /**
     * 获取当前变声模式
     */
    fun getVoiceMode(): Int = currentMode

    /**
     * 设置音效类型
     *
     * @param effectType 音效类型 (0-6)
     */
    fun setVoiceEffect(effectType: Int) {
        if (effectType in 0..6) {
            currentEffectType = effectType
            Log.d(TAG, "Voice effect set to: ${getEffectName(effectType)}")
        }
    }

    /**
     * 获取当前音效类型
     */
    fun getCurrentEffectType(): Int = currentEffectType

    /**
     * 获取音效名称
     */
    fun getEffectName(effectType: Int): String {
        return if (currentMode == MODE_SOUNDTOUCH) {
            soundTouchProcessor?.getAllEffectNames()?.getOrNull(effectType) ?: "未知"
        } else {
            voiceProcessor.getEffectName(effectType)
        }
    }

    /**
     * 获取所有音效名称
     */
    fun getAllEffectNames(): Array<String> {
        return if (currentMode == MODE_SOUNDTOUCH) {
            soundTouchProcessor?.getAllEffectNames() ?: arrayOf("未知")
        } else {
            VoiceProcessor.EFFECT_NAMES
        }
    }

    /**
     * 播放音频数据
     *
     * @param audioData 要播放的音频数据
     *                  - 类型: ShortArray (16-bit PCM)
     *                  - 来源: 通常是 AudioRecorder.RecordingResult.audioData
     */
    fun play(audioData: ShortArray) {
        // 如果正在播放，先停止
        if (_state.value == PlaybackState.PLAYING) {
            stop()
        }

        // 根据当前模式选择播放方式
        if (currentMode == MODE_SOUNDTOUCH && soundTouchProcessor != null) {
            playWithSoundTouch(audioData)
        } else {
            playWithSimple(audioData)
        }
    }

    /**
     * 使用简化版算法播放
     */
    private fun playWithSimple(audioData: ShortArray) {
        // ========== 步骤1: 应用音效 ==========
        val processedAudioData = if (currentEffectType != VoiceProcessor.NORMAL) {
            Log.d(TAG, "Applying voice effect: ${voiceProcessor.getEffectName(currentEffectType)}")
            voiceProcessor.applyVoiceEffect(audioData, currentEffectType)
        } else {
            audioData
        }

        // ========== 步骤2: 计算缓冲区大小 ==========
        val bufferSize = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )

        // ========== 步骤3: 创建 AudioTrack 实例 ==========
        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufferSize * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        // 设置音量到最大
        audioTrack?.setVolume(1.0f)

        if (audioTrack?.state != AudioTrack.STATE_INITIALIZED) {
            Log.e(TAG, "AudioTrack initialization failed")
            audioTrack?.release()
            audioTrack = null
            return
        }

        // ========== 步骤4: 更新状态 ==========
        _state.value = PlaybackState.PLAYING
        _progress.value = 0f

        // ========== 步骤5: 启动后台协程播放 ==========
        playJob = CoroutineScope(Dispatchers.IO).launch {
            try {
                audioTrack?.play()

                val totalSamples = processedAudioData.size
                var writtenSamples = 0
                val chunkSize = SAMPLE_RATE / 10

                // 使用协程的isActive属性来检查是否被取消
                while (writtenSamples < totalSamples && this@AudioPlayer.playJob?.isActive == true) {
                    val remaining = totalSamples - writtenSamples
                    val toWrite = minOf(chunkSize, remaining)
                    val written = audioTrack?.write(processedAudioData, writtenSamples, toWrite) ?: -1

                    if (written < 0) {
                        Log.e(TAG, "AudioTrack write error: $written")
                        break
                    }

                    writtenSamples += written

                    withContext(Dispatchers.Main) {
                        _progress.value = writtenSamples.toFloat() / totalSamples
                    }
                }

                audioTrack?.let { track ->
                    val remainingMs = (totalSamples * 1000L / SAMPLE_RATE) -
                        (writtenSamples * 1000L / SAMPLE_RATE)
                    if (remainingMs > 0) {
                        delay(remainingMs + 100)
                    }
                }

                withContext(Dispatchers.Main) {
                    _progress.value = 1f
                    stop()
                    onPlaybackComplete?.invoke()
                }

            } catch (e: CancellationException) {
                Log.i(TAG, "Playback cancelled")
            } catch (e: Exception) {
                Log.e(TAG, "Error during playback", e)
                withContext(Dispatchers.Main) {
                    stop()
                }
            }
        }
    }

    /**
     * 使用 SoundTouch 播放（专业音效处理）
     */
    private fun playWithSoundTouch(audioData: ShortArray) {
        _state.value = PlaybackState.PLAYING
        _progress.value = 0f

        playJob = CoroutineScope(Dispatchers.IO).launch {
            try {
                // 创建临时文件路径
                val tempDir = File(System.getProperty("java.io.tmpdir") ?: "/tmp")
                val inputWavFile = File(tempDir, "soundtouch_input_${System.currentTimeMillis()}.wav")
                val outputWavFile = File(tempDir, "soundtouch_output_${System.currentTimeMillis()}.wav")

                // 保存原始音频数据为 WAV 文件
                val saved = soundTouchProcessor?.savePcmToWavFile(audioData, inputWavFile.absolutePath, SAMPLE_RATE) ?: false

                if (!saved) {
                    Log.e(TAG, "Failed to save input WAV file")
                    withContext(Dispatchers.Main) {
                        _state.value = PlaybackState.IDLE
                        onPlaybackComplete?.invoke()
                    }
                    return@launch
                }

                // 应用 SoundTouch 音效
                val processed = soundTouchProcessor?.applyVoiceEffectToFile(
                    inputWavFile.absolutePath,
                    outputWavFile.absolutePath,
                    currentEffectType
                ) ?: false

                if (!processed) {
                    Log.e(TAG, "SoundTouch processing failed")
                    // 清理临时文件
                    inputWavFile.delete()
                    outputWavFile.delete()
                    withContext(Dispatchers.Main) {
                        _state.value = PlaybackState.IDLE
                        onPlaybackComplete?.invoke()
                    }
                    return@launch
                }

                // 读取处理后的 WAV 文件
                val processedAudioData = readWavFile(outputWavFile.absolutePath)

                // 清理临时文件
                inputWavFile.delete()
                outputWavFile.delete()

                if (processedAudioData != null) {
                    // 使用 AudioTrack 播放处理后的音频
                    playAudioWithAudioTrack(processedAudioData)
                } else {
                    Log.e(TAG, "Failed to read processed WAV file")
                    withContext(Dispatchers.Main) {
                        _state.value = PlaybackState.IDLE
                        onPlaybackComplete?.invoke()
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "SoundTouch playback error", e)
                withContext(Dispatchers.Main) {
                    _state.value = PlaybackState.IDLE
                    onPlaybackComplete?.invoke()
                }
            }
        }
    }

    /**
     * 读取 WAV 文件并返回 PCM 数据
     */
    private fun readWavFile(filePath: String): ShortArray? {
        try {
            val file = File(filePath)
            if (!file.exists()) return null

            val bytes = file.readBytes()
            if (bytes.size < 44) return null // WAV header is 44 bytes

            // 简单的 WAV 文件解析（假设 16-bit PCM mono）
            val dataSize = bytes.size - 44
            val sampleCount = dataSize / 2
            val audioData = ShortArray(sampleCount)

            for (i in 0 until sampleCount) {
                val lowByte = bytes[44 + i * 2].toInt() and 0xFF
                val highByte = bytes[44 + i * 2 + 1].toInt() and 0xFF
                audioData[i] = ((highByte shl 8) or lowByte).toShort()
            }

            return audioData
        } catch (e: Exception) {
            Log.e(TAG, "Error reading WAV file", e)
            return null
        }
    }

    /**
     * 使用 AudioTrack 播放音频数据
     */
    private suspend fun playAudioWithAudioTrack(audioData: ShortArray) {
        val bufferSize = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )

        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufferSize * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        // 设置音量到最大
        audioTrack?.setVolume(1.0f)

        if (audioTrack?.state != AudioTrack.STATE_INITIALIZED) {
            Log.e(TAG, "AudioTrack initialization failed")
            audioTrack?.release()
            audioTrack = null
            return
        }

        try {
            audioTrack?.play()

            val totalSamples = audioData.size
            var writtenSamples = 0
            val chunkSize = SAMPLE_RATE / 10

            // 使用协程的isActive属性来检查是否被取消
            while (writtenSamples < totalSamples && this@AudioPlayer.playJob?.isActive == true) {
                val remaining = totalSamples - writtenSamples
                val toWrite = minOf(chunkSize, remaining)
                val written = audioTrack?.write(audioData, writtenSamples, toWrite) ?: -1

                if (written < 0) {
                    Log.e(TAG, "AudioTrack write error: $written")
                    break
                }

                writtenSamples += written

                withContext(Dispatchers.Main) {
                    _progress.value = writtenSamples.toFloat() / totalSamples
                }
            }

            audioTrack?.let { track ->
                val remainingMs = (totalSamples * 1000L / SAMPLE_RATE) -
                    (writtenSamples * 1000L / SAMPLE_RATE)
                if (remainingMs > 0) {
                    delay(remainingMs + 100)
                }
            }

            withContext(Dispatchers.Main) {
                _progress.value = 1f
                stop()
                onPlaybackComplete?.invoke()
            }

        } catch (e: CancellationException) {
            Log.i(TAG, "Playback cancelled")
        } catch (e: Exception) {
            Log.e(TAG, "Error during playback", e)
            withContext(Dispatchers.Main) {
                stop()
            }
        }
    }

    /**
     * 停止播放
     * 释放所有资源，重置状态
     */
    fun stop() {
        // 取消协程任务
        playJob?.cancel()
        playJob = null

        // 停止并释放 AudioTrack
        audioTrack?.stop()
        audioTrack?.release()
        audioTrack = null

        // 重置状态
        _state.value = PlaybackState.IDLE
        _progress.value = 0f
    }
}
