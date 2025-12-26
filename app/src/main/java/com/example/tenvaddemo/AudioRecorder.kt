package com.example.tenvaddemo

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 带 VAD (语音活动检测) 的音频录制器
 *
 * ============== 核心功能 ==============
 * 1. 从麦克风实时采集音频
 * 2. 将音频帧送入 VAD 进行语音检测
 * 3. 自动检测说话开始和结束
 * 4. 说话结束后回调返回录制的音频数据
 *
 * ============== 工作流程（状态机）==============
 *
 *   [IDLE] --startListening()--> [LISTENING] --检测到语音--> [RECORDING]
 *     ^                              ^                           |
 *     |                              |                           |
 *     +-----stopListening()---------+                           |
 *     |                              |                           v
 *     |                              +--静音超时/语音太短--[PROCESSING]
 *     |                                                         |
 *     +------------------------stopListening()------------------+
 *
 * ============== 音频参数 ==============
 * - 采样率: 16kHz (TEN VAD 要求)
 * - 声道: 单声道 (Mono)
 * - 格式: 16-bit PCM
 */
class AudioRecorder {
    companion object {
        private const val TAG = "AudioRecorder"

        // ============== 音频采集参数 ==============
        /** 采样率: 16kHz，与 TEN VAD 要求一致 */
        private const val SAMPLE_RATE = TenVad.SAMPLE_RATE  // 16000

        /** 声道配置: 单声道输入 */
        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO

        /** 音频格式: 16位 PCM */
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT

        // ============== VAD 语音检测参数 ==============

        /**
         * 静音超时时间: 1000毫秒 (1秒)
         * 当检测到语音后，如果持续1秒没有检测到新的语音，则认为说话结束
         * 这个值可以根据需求调整:
         * - 值越小: 响应越快，但可能会在说话停顿时误判结束
         * - 值越大: 更稳定，但用户需要等待更久才能触发播放
         */
        private const val SILENCE_TIMEOUT_MS = 1000

        /**
         * 最小有效语音时长: 300毫秒
         * 如果录制的语音总时长小于这个值，会被忽略
         * 用于过滤掉短暂的噪音或误触
         */
        private const val MIN_SPEECH_MS = 300
    }

    /**
     * 录制状态枚举
     * 用于表示录制器当前所处的状态
     */
    enum class RecordingState {
        /** 空闲状态: 未开始录制 */
        IDLE,

        /** 监听状态: 正在监听，等待检测到语音开始 */
        LISTENING,

        /** 录制状态: 检测到语音，正在录制音频 */
        RECORDING,

        /** 处理状态: 语音结束，正在处理录制的数据 */
        PROCESSING
    }

    /**
     * 录制结果数据类
     *
     * @property audioData 录制的音频数据 (16-bit PCM Short数组)
     * @property durationMs 录制时长（毫秒）
     */
    data class RecordingResult(
        val audioData: ShortArray,
        val durationMs: Long
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false
            other as RecordingResult
            return audioData.contentEquals(other.audioData) && durationMs == other.durationMs
        }

        override fun hashCode(): Int {
            var result = audioData.contentHashCode()
            result = 31 * result + durationMs.hashCode()
            return result
        }
    }

    // ============== 状态流 (用于 UI 观察) ==============

    /** 当前录制状态，UI 可以订阅这个 Flow 来更新界面 */
    private val _state = MutableStateFlow(RecordingState.IDLE)
    val state: StateFlow<RecordingState> = _state

    /** 当前 VAD 检测的语音概率值，范围 [0.0, 1.0] */
    private val _vadProbability = MutableStateFlow(0f)
    val vadProbability: StateFlow<Float> = _vadProbability

    // ============== 内部组件 ==============

    /** Android 音频录制器 */
    private var audioRecord: AudioRecord? = null

    /** 录制协程任务 */
    private var recordJob: Job? = null

    /** TEN VAD 实例 */
    private val tenVad = TenVad()

    /** 录制完成回调 */
    private var onRecordingComplete: ((RecordingResult) -> Unit)? = null

    /**
     * 设置录制完成的回调监听器
     * 当检测到用户说话结束后，会调用此回调并传入录制的音频数据
     *
     * @param listener 回调函数，参数为录制结果
     */
    fun setOnRecordingCompleteListener(listener: (RecordingResult) -> Unit) {
        onRecordingComplete = listener
    }

    /**
     * 开始监听麦克风
     *
     * 执行流程:
     * 1. 检查当前状态，避免重复启动
     * 2. 计算并创建 AudioRecord 缓冲区
     * 3. 初始化 TEN VAD 引擎
     * 4. 启动录制
     * 5. 在后台协程中持续处理音频流
     */
    @SuppressLint("MissingPermission")
    fun startListening() {
        Log.d(TAG, "startListening called, current state: ${_state.value}")
        // 状态检查: 只有在 IDLE 状态才能开始
        if (_state.value != RecordingState.IDLE) {
            Log.w(TAG, "Already recording or processing, current state: ${_state.value}")
            return
        }

        // ========== 步骤1: 计算音频缓冲区大小 ==========
        // getMinBufferSize 返回录制所需的最小缓冲区大小（字节）
        val bufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        if (bufferSize == AudioRecord.ERROR_BAD_VALUE || bufferSize == AudioRecord.ERROR) {
            Log.e(TAG, "Invalid buffer size")
            return
        }

        // ========== 步骤2: 创建 AudioRecord 实例 ==========
        audioRecord = AudioRecord(
            MediaRecorder.AudioSource.MIC,  // 音频源: 麦克风
            SAMPLE_RATE,                     // 采样率: 16kHz
            CHANNEL_CONFIG,                  // 声道: 单声道
            AUDIO_FORMAT,                    // 格式: 16-bit PCM
            bufferSize * 2                   // 缓冲区大小 (2倍最小值，更稳定)
        )

        // 检查初始化是否成功
        if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
            Log.e(TAG, "AudioRecord initialization failed")
            audioRecord?.release()
            audioRecord = null
            return
        }

        // ========== 步骤3: 初始化 VAD 引擎 ==========
        if (!tenVad.create()) {
            Log.e(TAG, "TenVad initialization failed")
            audioRecord?.release()
            audioRecord = null
            return
        }

        Log.i(TAG, "TenVad version: ${tenVad.getVersion()}")

        // ========== 步骤4: 开始录制 ==========
        audioRecord?.startRecording()
        _state.value = RecordingState.LISTENING

        // ========== 步骤5: 启动后台协程处理音频流 ==========
        // 使用 IO 调度器，避免阻塞主线程
        recordJob = CoroutineScope(Dispatchers.IO).launch {
            processAudioStream()
        }
    }

    /**
     * 停止监听
     * 释放所有资源，重置状态
     */
    fun stopListening() {
        Log.d(TAG, "stopListening called, current state: ${_state.value}")
        // 取消协程任务
        recordJob?.cancel()
        recordJob = null

        // 停止并释放 AudioRecord
        audioRecord?.stop()
        audioRecord?.release()
        audioRecord = null

        // 销毁 VAD 引擎
        tenVad.destroy()

        // 重置状态
        _state.value = RecordingState.IDLE
        _vadProbability.value = 0f
        Log.d(TAG, "stopListening completed, state set to IDLE")
    }

    /**
     * 核心方法: 处理音频流
     *
     * 这是整个录制器的核心逻辑，在后台协程中持续运行。
     *
     * ============== 处理流程 ==============
     *
     * while(运行中) {
     *     1. 从麦克风读取一帧音频 (256个采样点 = 16ms)
     *     2. 将音频帧送入 VAD 进行检测
     *     3. 根据当前状态和 VAD 结果执行相应逻辑:
     *
     *        [LISTENING 状态]:
     *        - 如果检测到语音 → 切换到 RECORDING，开始保存音频
     *
     *        [RECORDING 状态]:
     *        - 始终保存当前音频帧
     *        - 如果检测到语音 → 更新最后语音时间
     *        - 如果没检测到语音 → 检查是否静音超时
     *          - 超时且语音够长 → 触发回调，返回录音
     *          - 超时但语音太短 → 忽略，继续监听
     * }
     */
    private suspend fun processAudioStream() {
        // VAD 帧大小: 256 个采样点 (16ms)
        val hopSize = TenVad.HOP_SIZE

        // 帧缓冲区: 每次从麦克风读取的数据存放在这里
        val frameBuffer = ShortArray(hopSize)

        // 录音缓冲区: 存放检测到语音后录制的所有音频数据
        val recordedAudio = mutableListOf<Short>()

        // ========== 时间戳变量 ==========
        /** 语音开始时间 (用于计算录音总时长) */
        var speechStartTime = 0L

        /** 最后一次检测到语音的时间 (用于检测静音超时) */
        var lastSpeechTime = 0L

        /** 是否已经开始说话 */
        var hasSpeechStarted = false

        try {
            // ========== 主循环: 持续处理音频帧 ==========
            while (isActive) {

                // -------------------- 步骤1: 读取音频帧 --------------------
                // 从麦克风读取 hopSize(256) 个采样点
                // 返回值 readCount 是实际读取的采样点数
                val readCount = audioRecord?.read(frameBuffer, 0, hopSize) ?: -1

                // 检查读取结果
                if (readCount != hopSize) {
                    if (readCount < 0) {
                        // 负值表示错误
                        Log.e(TAG, "AudioRecord read error: $readCount")
                        break
                    }
                    // 读取数量不足，跳过这一帧
                    continue
                }

                // -------------------- 步骤2: VAD 检测 --------------------
                // 将音频帧送入 VAD 进行语音活动检测
                val vadResult = tenVad.process(frameBuffer)

                Log.e(TAG, "VAD process vadResult： $vadResult")

                if (vadResult == null) {
                    Log.e(TAG, "VAD process failed")
                    continue
                }

                // 更新 UI 显示的概率值 (切换到主线程)
                withContext(Dispatchers.Main) {
                    _vadProbability.value = vadResult.probability
                }

                // 获取当前时间戳
                val currentTime = System.currentTimeMillis()

                // -------------------- 步骤3: 状态机逻辑 --------------------
                when (_state.value) {

                    // ========== LISTENING 状态: 等待语音开始 ==========
                    RecordingState.LISTENING -> {
                        if (vadResult.isSpeech) {
                            // 检测到语音开始!
                            Log.i(TAG, "Speech detected, starting recording")

                            // 更新状态变量
                            hasSpeechStarted = true
                            speechStartTime = currentTime   // 记录开始时间
                            lastSpeechTime = currentTime    // 最后语音时间

                            // 清空录音缓冲区，开始新的录制
                            recordedAudio.clear()
                            // 保存当前帧（第一帧语音数据）
                            recordedAudio.addAll(frameBuffer.toList())

                            // 切换状态到 RECORDING
                            withContext(Dispatchers.Main) {
                                _state.value = RecordingState.RECORDING
                            }
                        }
                        // 如果没检测到语音，继续监听（不做任何处理）
                    }

                    // ========== RECORDING 状态: 正在录制 ==========
                    RecordingState.RECORDING -> {
                        // 无论是否检测到语音，都保存当前帧
                        // 这样可以保留说话中的短暂停顿
                        recordedAudio.addAll(frameBuffer.toList())

                        if (vadResult.isSpeech) {
                            // 检测到语音，更新最后语音时间
                            lastSpeechTime = currentTime
                        } else {
                            // 没检测到语音，检查是否静音超时

                            // 计算静音持续时间
                            val silenceDuration = currentTime - lastSpeechTime

                            if (silenceDuration >= SILENCE_TIMEOUT_MS) {
                                // 静音超过 1 秒，认为说话结束
                                val speechDuration = currentTime - speechStartTime
                                Log.i(TAG, "Speech ended after ${speechDuration}ms")

                                if (speechDuration >= MIN_SPEECH_MS) {
                                    // ========== 有效语音: 触发回调 ==========

                                    // 先切换到 PROCESSING 状态
                                    withContext(Dispatchers.Main) {
                                        _state.value = RecordingState.PROCESSING
                                    }

                                    // 构建录制结果
                                    val result = RecordingResult(
                                        audioData = recordedAudio.toShortArray(),
                                        durationMs = speechDuration
                                    )

                                    // 在主线程回调并切换状态
                                    withContext(Dispatchers.Main) {
                                        // 触发回调，将录音数据传给调用者
                                        onRecordingComplete?.invoke(result)
                                        // 不再自动切换回 LISTENING 状态，让调用者决定何时重新开始
                                        _state.value = RecordingState.IDLE
                                    }

                                    // 重置状态变量，准备下一次录制
                                    hasSpeechStarted = false
                                    recordedAudio.clear()

                                } else {
                                    // ========== 语音太短: 忽略 ==========
                                    Log.i(TAG, "Speech too short (${speechDuration}ms), ignoring")

                                    // 直接切换回 LISTENING 状态
                                    withContext(Dispatchers.Main) {
                                        _state.value = RecordingState.LISTENING
                                    }
                                    hasSpeechStarted = false
                                    recordedAudio.clear()
                                }
                            }
                            // 如果静音时间还不够，继续录制（等待更长的静音或新的语音）
                        }
                    }

                    // ========== 其他状态 (IDLE/PROCESSING): 不处理 ==========
                    else -> { /* do nothing */ }
                }
            }
        } catch (e: CancellationException) {
            // 协程被取消（正常停止）
            Log.i(TAG, "Recording cancelled")
        } catch (e: Exception) {
            // 其他异常
            Log.e(TAG, "Error in audio processing", e)
        }
    }

    /**
     * 检查协程是否仍在运行
     */
    private val isActive: Boolean
        get() = recordJob?.isActive == true
}
