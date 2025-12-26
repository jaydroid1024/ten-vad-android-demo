package com.example.tenvaddemo

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.tenvaddemo.databinding.ActivityMainBinding
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * TEN VAD Demo 主界面
 *
 * 这是应用的主 Activity，负责：
 * 1. 管理 UI 界面和用户交互
 * 2. 协调录音器 (AudioRecorder) 和播放器 (AudioPlayer) 的工作
 * 3. 处理麦克风权限请求
 * 4. 根据状态更新 UI 显示
 *
 * ============== 整体工作流程 ==============
 *
 * 用户点击 Start
 *       ↓
 * 检查麦克风权限 → 无权限 → 请求权限
 *       ↓ 有权限
 * 启动 AudioRecorder 开始监听
 *       ↓
 * [LISTENING] 等待用户说话，UI 显示绿色
 *       ↓ VAD 检测到语音
 * [RECORDING] 正在录音，UI 显示红色
 *       ↓ 静音超过1秒
 * [PROCESSING] 处理完成
 *       ↓
 * 回调触发 → AudioPlayer 自动播放录音，UI 显示蓝色
 *       ↓ 播放完成
 * 回到 [LISTENING] 继续监听下一次说话
 *
 * ============== UI 状态颜色 ==============
 * - 灰色: 空闲状态 (IDLE)
 * - 绿色: 监听中 (LISTENING)
 * - 红色: 录音中 (RECORDING)
 * - 蓝色: 播放中 (PLAYING)
 */
class MainActivity : AppCompatActivity() {

    // ============== 视图绑定 ==============
    /** ViewBinding 对象，用于访问布局中的 View */
    private lateinit var binding: ActivityMainBinding

    // ============== 核心组件 ==============
    /** 音频录制器：负责录音和 VAD 检测 */
    private val audioRecorder = AudioRecorder()
    private val TAG = "MainActivity"

    /** 音频播放器：负责播放录制的音频 */
    private val audioPlayer = AudioPlayer()

    /** 运行状态标志：true 表示正在监听/录音/播放 */
    private var isRunning = false

    // ============== 权限请求 ==============
    /**
     * 麦克风权限请求启动器
     *
     * 使用 Activity Result API 处理权限请求结果
     * - isGranted = true: 用户授予权限，开始录音
     * - isGranted = false: 用户拒绝权限，显示提示
     */
    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            // 权限已授予，开始录音
            startRecording()
        } else {
            // 权限被拒绝，提示用户
            Toast.makeText(this, "Microphone permission required", Toast.LENGTH_SHORT).show()
        }
    }

    // ============== 生命周期方法 ==============

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 初始化 ViewBinding
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 初始化音频播放器
        audioPlayer.init(this)

        // 初始化 UI 和事件监听
        setupUI()

        // 设置状态观察者
        observeStates()
    }

    /**
     * Activity 进入后台时停止所有操作
     * 这样可以避免在后台持续录音
     */
    override fun onPause() {
        super.onPause()
        stopAll()
    }

    /**
     * Activity 销毁时释放所有资源
     */
    override fun onDestroy() {
        super.onDestroy()
        stopAll()
        // 释放音频播放器资源
        audioPlayer.release()
    }

    // ============== UI 初始化 ==============

    /**
     * 初始化 UI 组件和事件监听
     *
     * 主要工作：
     * 1. 设置变声模式选择
     * 2. 设置音效选择 Spinner
     * 3. 设置 Start/Stop 按钮点击事件
     * 4. 设置录音完成回调（自动播放）
     * 5. 设置播放完成回调（清空时长显示）
     */
    private fun setupUI() {
        // ========== 变声模式选择 ==========
        setupVoiceModeSpinner()

        // ========== 音效选择 Spinner ==========
        setupVoiceEffectSpinner()

        // ========== Start/Stop 按钮点击事件 ==========
        binding.btnStart.setOnClickListener {
            if (isRunning) {
                // 正在运行，点击停止
                stopAll()
            } else {
                // 未运行，点击开始（先检查权限）
                checkPermissionAndStart()
            }
        }

        // ========== 录音完成回调 ==========
        // 当 AudioRecorder 检测到用户说完话后，会触发这个回调
        audioRecorder.setOnRecordingCompleteListener { result ->
            // 显示录音时长
            binding.tvDuration.text = "Recorded: ${result.durationMs}ms"

            // 【核心功能】自动播放录音，实现汤姆猫效果（带变声）
            // result.audioData 包含了刚刚录制的音频数据
            // 在播放前停止录音，避免播放声音被再次录制
            Log.d(TAG, "Recording complete, stopping recording before playback. Current recorder state: ${audioRecorder.state.value}")
            audioRecorder.stopListening()
            Log.d(TAG, "Recorder state after stopListening: ${audioRecorder.state.value}")
            audioPlayer.play(result.audioData)
        }

        // ========== 播放完成回调 ==========
        // 当 AudioPlayer 播放完成后，会触发这个回调
        audioPlayer.onPlaybackComplete = {
            // 清空时长显示
            binding.tvDuration.text = ""

            // 播放完成后重新开始录音
            // 即使 isRunning 为 false，我们也应该尝试重启录音（除非用户明确停止）
            Log.d(TAG, "Playback complete, restarting recording. isRunning: $isRunning, Current recorder state: ${audioRecorder.state.value}")
            audioRecorder.startListening()
            Log.d(TAG, "Recorder state after startListening: ${audioRecorder.state.value}")
        }
    }

    
    /**
     * 设置变声模式选择 Spinner
     */
    private fun setupVoiceModeSpinner() {
        val modeNames = arrayOf("简化版", "SoundTouch专业版")

        val adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            modeNames
        )
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)

        binding.spinnerVoiceMode.adapter = adapter

        // 设置选择监听器
        binding.spinnerVoiceMode.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                // 设置变声模式
                audioPlayer.setVoiceMode(position)
                Log.d(TAG, "Selected voice mode: ${if (position == AudioPlayer.MODE_SIMPLE) "简化版" else "SoundTouch专业版"}")

                // 当模式改变时，更新音效选择Spinner的内容
                updateVoiceEffectSpinner()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {
                // 默认选择简化版
                audioPlayer.setVoiceMode(AudioPlayer.MODE_SIMPLE)
            }
        }

        // 重置选择为第一项（简化版）
        binding.spinnerVoiceMode.setSelection(0)
        audioPlayer.setVoiceMode(0)
    }

    /**
     * 设置音效选择 Spinner
     */
    private fun setupVoiceEffectSpinner() {
        val effectNames = audioPlayer.getAllEffectNames().toList()

        val adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            effectNames
        )
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)

        binding.spinnerVoiceEffect.adapter = adapter

        // 设置选择监听器
        binding.spinnerVoiceEffect.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                // 设置音效类型
                audioPlayer.setVoiceEffect(position)
                Log.d(TAG, "Selected voice effect: ${audioPlayer.getEffectName(position)}")
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {
                // 默认选择正常音效
                audioPlayer.setVoiceEffect(VoiceProcessor.NORMAL)
            }
        }

        // 重置选择为第一项
        binding.spinnerVoiceEffect.setSelection(0)
        audioPlayer.setVoiceEffect(0)
    }

    /**
     * 更新音效选择 Spinner 的内容
     * 当变声模式改变时调用，以显示对应模式下的音效选项
     */
    private fun updateVoiceEffectSpinner() {
        val effectNames = audioPlayer.getAllEffectNames().toList()

        val adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            effectNames
        )
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)

        binding.spinnerVoiceEffect.adapter = adapter

        // 重置选择为第一项
        binding.spinnerVoiceEffect.setSelection(0)
        audioPlayer.setVoiceEffect(0)
    }

    // ============== 状态观察 ==============

    /**
     * 设置状态观察者
     *
     * 使用 Kotlin Flow 观察 AudioRecorder 和 AudioPlayer 的状态变化
     * 当状态改变时，自动更新 UI
     *
     * 观察的状态：
     * 1. audioRecorder.state - 录音状态
     * 2. audioRecorder.vadProbability - VAD 概率值
     * 3. audioPlayer.state - 播放状态
     */
    private fun observeStates() {
        // ========== 观察录音状态 ==========
        // 当录音状态变化时，更新 UI 文字和指示器颜色
        lifecycleScope.launch {
            audioRecorder.state.collectLatest { state ->
                updateRecordingState(state)
            }
        }

        // ========== 观察 VAD 概率值 ==========
        // 实时更新界面上的概率数值显示
        lifecycleScope.launch {
            audioRecorder.vadProbability.collectLatest { probability ->
                updateVadDisplay(probability)
            }
        }

        // ========== 观察播放状态 ==========
        // 当播放状态变化时，更新 UI
        lifecycleScope.launch {
            audioPlayer.state.collectLatest { state ->
                updatePlaybackState(state)
            }
        }
    }

    // ============== UI 更新方法 ==============

    /**
     * 根据录音状态更新 UI
     *
     * @param state 当前录音状态
     *
     * 状态对应的 UI 变化：
     * - IDLE: 显示 "Press Start to begin"，灰色指示器
     * - LISTENING: 显示 "Listening... Speak now!"，绿色指示器
     * - RECORDING: 显示 "Recording speech..."，红色指示器
     * - PROCESSING: 显示 "Processing..."
     */
    private fun updateRecordingState(state: AudioRecorder.RecordingState) {
        // 如果播放器正在播放，不要更新录音状态的 UI
        if (audioPlayer.state.value == AudioPlayer.PlaybackState.PLAYING) {
            return
        }

        when (state) {
            AudioRecorder.RecordingState.IDLE -> {
                // 空闲状态：只有在播放器也空闲时才更新 UI
                // （避免播放时显示错误的状态）
                if (audioPlayer.state.value == AudioPlayer.PlaybackState.IDLE) {
                    binding.tvStatus.text = "Press Start"  // 手表适配：精简文字
                    setIndicatorColor(getColor(R.color.idle_color))
                }
            }
            AudioRecorder.RecordingState.LISTENING -> {
                // 监听状态：等待用户开始说话
                binding.tvStatus.text = "Listening..."  // 手表适配：精简文字
                setIndicatorColor(getColor(R.color.listening_color))
            }
            AudioRecorder.RecordingState.RECORDING -> {
                // 录音状态：检测到语音，正在录制
                binding.tvStatus.text = "Recording..."  // 手表适配：精简文字
                setIndicatorColor(getColor(R.color.recording_color))
            }
            AudioRecorder.RecordingState.PROCESSING -> {
                // 处理状态：语音结束，正在处理
                binding.tvStatus.text = "Processing..."
            }
        }
    }

    /**
     * 根据播放状态更新 UI
     *
     * @param state 当前播放状态
     *
     * 状态对应的 UI 变化：
     * - IDLE: 如果录音也空闲，显示初始状态
     * - PLAYING: 显示 "Playing back..."，蓝色指示器
     */
    private fun updatePlaybackState(state: AudioPlayer.PlaybackState) {
        when (state) {
            AudioPlayer.PlaybackState.IDLE -> {
                // 播放空闲：检查录音器状态
                when (audioRecorder.state.value) {
                    AudioRecorder.RecordingState.IDLE -> {
                        binding.tvStatus.text = "Press Start"  // 手表适配：精简文字
                        setIndicatorColor(getColor(R.color.idle_color))
                    }
                    AudioRecorder.RecordingState.LISTENING -> {
                        binding.tvStatus.text = "Listening..."  // 手表适配：精简文字
                        setIndicatorColor(getColor(R.color.listening_color))
                    }
                    AudioRecorder.RecordingState.RECORDING -> {
                        binding.tvStatus.text = "Recording..."  // 手表适配：精简文字
                        setIndicatorColor(getColor(R.color.recording_color))
                    }
                    AudioRecorder.RecordingState.PROCESSING -> {
                        binding.tvStatus.text = "Processing..."
                    }
                }
            }
            AudioPlayer.PlaybackState.PLAYING -> {
                // 播放中：显示蓝色指示器
                binding.tvStatus.text = "Playing..."  // 手表适配：精简文字
                setIndicatorColor(getColor(R.color.playing_color))
            }
        }
    }

    /**
     * 更新 VAD 概率值显示
     *
     * @param probability VAD 检测的语音概率，范围 [0.0, 1.0]
     *
     * 功能：
     * 1. 更新数值文本显示（保留2位小数）
     * 2. 根据概率值动态调整指示器颜色和透明度
     *    - 概率 >= 0.5: 红色（检测到语音）
     *    - 概率 < 0.5: 绿色（未检测到语音）
     *    - 透明度随概率值变化，概率越高越不透明
     */
    private fun updateVadDisplay(probability: Float) {
        // 更新概率数值文本
        binding.tvVadValue.text = String.format("%.2f", probability)

        // 只在监听或录音状态时更新指示器颜色
        // （播放状态保持蓝色，空闲状态保持灰色）
        if (audioRecorder.state.value == AudioRecorder.RecordingState.LISTENING ||
            audioRecorder.state.value == AudioRecorder.RecordingState.RECORDING) {

            // 计算透明度：概率越高，透明度越高（越不透明）
            // 范围限制在 100-255，避免完全透明
            val alpha = (probability * 255).toInt().coerceIn(100, 255)

            // 根据概率选择颜色
            val color = if (probability >= 0.5f) {
                // 概率 >= 0.5，认为是语音，显示红色
                getColor(R.color.recording_color)
            } else {
                // 概率 < 0.5，认为是非语音，显示绿色
                getColor(R.color.listening_color)
            }

            // 设置指示器颜色
            setIndicatorColor(color, alpha)
        }
    }

    /**
     * 设置圆形指示器的边框颜色
     *
     * @param color 颜色值 (ARGB)
     * @param alpha 透明度 (0-255)，默认255（不透明）
     *
     * 实现原理：
     * 指示器是一个圆形的 GradientDrawable，通过修改其 stroke 颜色来改变外观
     */
    private fun setIndicatorColor(color: Int, alpha: Int = 255) {
        // 获取指示器的背景 Drawable
        val drawable = binding.viewIndicator.background as? GradientDrawable
        drawable?.let {
            // 将颜色和透明度合并
            // color and 0x00FFFFFF: 清除原有的透明度
            // alpha shl 24: 将透明度移到高8位
            val colorWithAlpha = (color and 0x00FFFFFF) or (alpha shl 24)
            // 设置边框颜色，宽度8dp
            it.setStroke(8, colorWithAlpha)
        }
    }

    // ============== 权限处理 ==============

    /**
     * 检查麦克风权限并启动录音
     *
     * 权限检查流程：
     * 1. 已有权限 → 直接开始录音
     * 2. 需要解释 → 显示 Toast 说明，然后请求权限
     * 3. 首次请求 → 直接请求权限
     */
    private fun checkPermissionAndStart() {
        when {
            // 情况1: 已经有权限
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED -> {
                // 直接开始录音
                startRecording()
            }

            // 情况2: 需要向用户解释为什么需要这个权限
            // （用户之前拒绝过权限，但没有选择"不再询问"）
            shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) -> {
                // 先显示解释
                Toast.makeText(
                    this,
                    "Microphone permission is needed to detect speech",
                    Toast.LENGTH_LONG
                ).show()
                // 然后请求权限
                requestPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }

            // 情况3: 首次请求或用户选择了"不再询问"
            else -> {
                // 直接请求权限
                requestPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    // ============== 控制方法 ==============

    /**
     * 开始录音
     *
     * 1. 更新运行状态标志
     * 2. 更新按钮文字为 "Stop"
     * 3. 启动 AudioRecorder 开始监听
     */
    private fun startRecording() {
        isRunning = true
        binding.btnStart.text = "Stop"
        // 启动录音器，开始监听麦克风
        audioRecorder.startListening()
    }

    /**
     * 停止所有操作
     *
     * 1. 更新运行状态标志
     * 2. 更新按钮文字为 "Start"
     * 3. 停止录音器
     * 4. 停止播放器
     * 5. 重置 UI 显示
     */
    private fun stopAll() {
        isRunning = false
        binding.btnStart.text = "Start"
        // 停止录音
        audioRecorder.stopListening()
        // 停止播放
        audioPlayer.stop()
        // 重置 UI
        binding.tvVadValue.text = "0.00"
        binding.tvDuration.text = ""
    }
}
