package com.example.tenvaddemo

/**
 * TEN VAD (Voice Activity Detection) 语音活动检测封装类
 *
 * 这个类封装了 TEN VAD 的 C/C++ 原生库，通过 JNI 调用底层 VAD 算法。
 * VAD 的作用是检测音频中是否包含人声。
 *
 * ============== 音频格式要求 ==============
 * - 采样率 (Sample Rate): 16kHz (每秒16000个采样点)
 * - 音频格式: 16-bit PCM (每个采样点用 Short 类型表示，范围 -32768 ~ 32767)
 * - 声道数: 单声道 (Mono)
 * - 帧大小 (Hop Size): 256 个采样点 (对应 16ms 的音频)
 *
 * ============== 工作原理 ==============
 * 1. 调用 create() 初始化 VAD 引擎
 * 2. 每次传入 256 个采样点 (16ms音频) 调用 process()
 * 3. process() 返回该帧的语音概率和是否为语音的判断
 * 4. 使用完毕调用 destroy() 释放资源
 *
 * @param hopSize 每帧的采样点数量，默认256 (即16ms)
 * @param threshold 语音判断阈值，范围[0.0, 1.0]，默认0.5
 *                  当概率 >= threshold 时，判定为语音
 */
class TenVad(
    private val hopSize: Int = HOP_SIZE,
    private val threshold: Float = DEFAULT_THRESHOLD
) {
    companion object {
        // ============== 音频参数常量 ==============

        /** 采样率: 16000Hz，即每秒采集16000个音频样本 */
        const val SAMPLE_RATE = 16000

        /**
         * 帧大小/跳跃大小: 256个采样点
         * 计算: 256 / 16000 = 0.016秒 = 16毫秒
         * 即每次 VAD 处理 16ms 的音频数据
         */
        const val HOP_SIZE = 256  // 16ms per frame at 16kHz

        /**
         * 默认语音检测阈值: 0.5
         * - 概率 >= 0.5 判定为语音 (isSpeech = true)
         * - 概率 < 0.5 判定为非语音 (isSpeech = false)
         */
        const val DEFAULT_THRESHOLD = 0.5f

        // 静态初始化块：加载 JNI 原生库
        init {
            // 加载编译好的 libtenvaddemo.so 库
            // 该库包含了 TEN VAD 的 C++ 实现和 JNI 桥接代码
            System.loadLibrary("tenvaddemo")
        }
    }

    /**
     * 原生层 VAD 实例的句柄 (指针)
     * - 0 表示未初始化或已销毁
     * - 非0值表示有效的 VAD 实例
     */
    private var nativeHandle: Long = 0

    /**
     * VAD 处理结果数据类
     *
     * @property probability 语音概率值，范围 [0.0, 1.0]
     *                       - 0.0: 完全是静音/噪音，没有人声
     *                       - 1.0: 非常确定是人声
     *                       - 例如 0.85 表示 85% 的概率是人在说话
     *
     * @property isSpeech 是否检测到语音的布尔值
     *                    - true: 检测到语音 (probability >= threshold)
     *                    - false: 未检测到语音 (probability < threshold)
     */
    data class VadResult(
        val probability: Float,
        val isSpeech: Boolean
    )

    /**
     * 创建并初始化 VAD 引擎
     *
     * 流程:
     * 1. 如果之前有实例，先销毁
     * 2. 调用原生层创建新的 VAD 实例
     * 3. 返回是否创建成功
     *
     * @return true 创建成功，false 创建失败
     */
    fun create(): Boolean {
        // 如果已有实例，先销毁旧的
        if (nativeHandle != 0L) {
            destroy()
        }
        // 调用 JNI 方法创建原生 VAD 实例
        // 返回值是原生层分配的内存地址（句柄）
        nativeHandle = nativeCreate(hopSize, threshold)
        // 句柄非0表示创建成功
        return nativeHandle != 0L
    }

    /**
     * 处理一帧音频数据，进行语音活动检测
     *
     * 这是 VAD 的核心方法，每次传入 16ms 的音频数据，返回该帧的检测结果。
     *
     * @param audioData 音频数据数组
     *                  - 类型: ShortArray (16-bit PCM)
     *                  - 长度: 必须等于 hopSize (默认256)
     *                  - 每个元素范围: -32768 ~ 32767
     *
     * @return VadResult 检测结果，包含概率和是否为语音
     *         返回 null 表示处理失败（句柄无效或数据长度错误）
     *
     * 使用示例:
     * ```kotlin
     * val audioFrame = ShortArray(256) // 从麦克风读取的音频帧
     * val result = tenVad.process(audioFrame)
     * if (result != null) {
     *     println("语音概率: ${result.probability}")
     *     println("是否说话: ${result.isSpeech}")
     * }
     * ```
     */
    fun process(audioData: ShortArray): VadResult? {
        // 检查 VAD 是否已初始化
        if (nativeHandle == 0L) {
            return null
        }
        // 检查音频数据长度是否正确
        // TEN VAD 要求每次处理的数据长度必须等于 hopSize
        if (audioData.size != hopSize) {
            return null
        }

        // 准备输出参数数组
        // JNI 通过数组引用返回结果
        val outProbability = FloatArray(1)  // 用于接收语音概率
        val outFlag = IntArray(1)           // 用于接收语音标志 (0或1)

        // 调用原生层进行 VAD 处理
        val result = nativeProcess(nativeHandle, audioData, outProbability, outFlag)

        // result != 0 表示处理出错
        if (result != 0) {
            return null
        }

        // 封装并返回结果
        return VadResult(
            probability = outProbability[0],      // 语音概率 [0.0, 1.0]
            isSpeech = outFlag[0] == 1            // 1=语音, 0=非语音
        )
    }

    /**
     * 销毁 VAD 引擎，释放原生层资源
     *
     * 重要: 使用完 VAD 后必须调用此方法，否则会造成内存泄漏
     */
    fun destroy() {
        if (nativeHandle != 0L) {
            // 调用原生层销毁方法
            nativeDestroy(nativeHandle)
            // 重置句柄为0，表示已销毁
            nativeHandle = 0
        }
    }

    /**
     * 获取 TEN VAD 库的版本号
     *
     * @return 版本字符串，如 "1.0"
     */
    fun getVersion(): String {
        return nativeGetVersion()
    }

    // ============== JNI 原生方法声明 ==============
    // 这些方法在 native-lib.cpp 中实现

    /** 创建 VAD 实例，返回句柄 */
    private external fun nativeCreate(hopSize: Int, threshold: Float): Long

    /** 处理音频帧，返回0表示成功 */
    private external fun nativeProcess(handle: Long, audioData: ShortArray, outProbability: FloatArray, outFlag: IntArray): Int

    /** 销毁 VAD 实例 */
    private external fun nativeDestroy(handle: Long)

    /** 获取版本号 */
    private external fun nativeGetVersion(): String
}
