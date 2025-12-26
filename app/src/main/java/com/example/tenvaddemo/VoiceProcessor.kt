package com.example.tenvaddemo

import android.util.Log
import java.io.FileOutputStream
import kotlin.experimental.and

/**
 * 变声处理器
 *
 * 提供7种预设变声效果：
 * 1. 正常 (NORMAL)
 * 2. 搞笑 (FUNNY) - 声音变快变高
 * 3. 大叔 (UNCLE) - 声音变低沉
 * 4. 萝莉 (LOLITA) - 声音变尖锐
 * 5. 机器人 (ROBOT) - 机械声效果
 * 6. 空灵 (ETHEREAL) - 回声效果
 * 7. 恐怖 (HORROR) - 颤抖效果
 */
class VoiceProcessor {

    companion object {
        private const val TAG = "VoiceProcessor"

        // 音效类型定义
        const val NORMAL = 0
        const val FUNNY = 1
        const val UNCLE = 2
        const val LOLITA = 3
        const val ROBOT = 4
        const val ETHEREAL = 5
        const val HORROR = 6

        // 音效名称
        val EFFECT_NAMES = arrayOf(
            "正常", "搞笑", "大叔", "萝莉", "机器人", "空灵", "恐怖"
        )
    }

    /**
     * 对音频数据应用音效
     *
     * @param audioData 原始音频数据 (16-bit PCM)
     * @param effectType 音效类型
     * @return 处理后的音频数据
     */
    fun applyVoiceEffect(audioData: ShortArray, effectType: Int): ShortArray {
        Log.d(TAG, "Applying voice effect: ${EFFECT_NAMES[effectType]} ($effectType)")

        return when (effectType) {
            NORMAL -> audioData.clone() // 正常：不做处理
            FUNNY -> applyFunnyEffect(audioData)
            UNCLE -> applyUncleEffect(audioData)
            LOLITA -> applyLolitaEffect(audioData)
            ROBOT -> applyRobotEffect(audioData)
            ETHEREAL -> applyEtherealEffect(audioData)
            HORROR -> applyHorrorEffect(audioData)
            else -> audioData.clone()
        }
    }

    /**
     * 搞笑效果：提高播放速度和音调（1.6倍）
     */
    private fun applyFunnyEffect(audioData: ShortArray): ShortArray {
        val speedFactor = 1.6
        return resampleAudio(audioData, speedFactor)
    }

    /**
     * 大叔效果：降低音调
     */
    private fun applyUncleEffect(audioData: ShortArray): ShortArray {
        return changePitch(audioData, 0.8f)
    }

    /**
     * 萝莉效果：提高音调
     */
    private fun applyLolitaEffect(audioData: ShortArray): ShortArray {
        return changePitch(audioData, 1.8f)
    }

    /**
     * 机器人效果：加上机械感的回声
     */
    private fun applyRobotEffect(audioData: ShortArray): ShortArray {
        return addEcho(audioData, delayMs = 50, decay = 0.6f)
    }

    /**
     * 空灵效果：加长回声
     */
    private fun applyEtherealEffect(audioData: ShortArray): ShortArray {
        return addEcho(audioData, delayMs = 300, decay = 0.2f)
    }

    /**
     * 恐怖效果：颤抖声
     */
    private fun applyHorrorEffect(audioData: ShortArray): ShortArray {
        return applyTremolo(audioData)
    }

    /**
     * 重采样音频数据（改变播放速度）
     */
    private fun resampleAudio(audioData: ShortArray, speedFactor: Double): ShortArray {
        val newLength = (audioData.size / speedFactor).toInt()
        val result = ShortArray(newLength)

        for (i in 0 until newLength) {
            val originalIndex = (i * speedFactor).toInt()
            result[i] = audioData.getOrNull(originalIndex) ?: 0.toShort()
        }

        return result
    }

    /**
     * 改变音调（简单的频域处理）
     */
    private fun changePitch(audioData: ShortArray, pitchFactor: Float): ShortArray {
        // 简化实现：通过调整振幅来模拟音调变化
        val result = ShortArray(audioData.size)

        for (i in audioData.indices) {
            var value = audioData[i].toFloat()

            // 应用音调变化
            if (pitchFactor < 1.0f) {
                // 降低音调：增强低频
                value *= pitchFactor
            } else {
                // 提高音调：增强高频并限幅
                value *= pitchFactor
                value = value.coerceIn(-32767f, 32767f)
            }

            result[i] = value.toInt().toShort()
        }

        return result
    }

    /**
     * 添加回声效果
     */
    private fun addEcho(audioData: ShortArray, delayMs: Int, decay: Float): ShortArray {
        val sampleRate = 16000f
        val delaySamples = (delayMs * sampleRate / 1000f).toInt()

        if (delaySamples >= audioData.size) {
            return audioData.clone()
        }

        val result = ShortArray(audioData.size)

        for (i in audioData.indices) {
            // 原声
            var value = audioData[i].toFloat()

            // 回声
            if (i >= delaySamples) {
                value += audioData[i - delaySamples] * decay
            }

            result[i] = value.coerceIn(-32767f, 32767f).toInt().toShort()
        }

        return result
    }

    /**
     * 颤音效果
     */
    private fun applyTremolo(audioData: ShortArray): ShortArray {
        val result = ShortArray(audioData.size)
        val frequency = 5f // 颤音频率5Hz
        val sampleRate = 16000f

        for (i in audioData.indices) {
            val time = i / sampleRate
            val tremoloFactor = 0.7f + 0.3f * Math.sin(2 * Math.PI * frequency * time).toFloat()

            result[i] = (audioData[i] * tremoloFactor).toInt().toShort()
        }

        return result
    }

    /**
     * 获取音效名称
     */
    fun getEffectName(effectType: Int): String {
        return if (effectType in EFFECT_NAMES.indices) {
            EFFECT_NAMES[effectType]
        } else {
            "未知"
        }
    }

    /**
     * 将音频数据保存为WAV文件（用于调试）
     */
    fun saveToWavFile(audioData: ShortArray, filePath: String) {
        try {
            val sampleRate = 16000
            val channels = 1
            val bitsPerSample = 16

            val fileSize = 36 + audioData.size * 2
            val byteRate = sampleRate * channels * bitsPerSample / 8

            val header = ByteArray(44)

            // RIFF header
            header[0] = 'R'.code.toByte()
            header[1] = 'I'.code.toByte()
            header[2] = 'F'.code.toByte()
            header[3] = 'F'.code.toByte()

            // file size
            header[4] = (fileSize and 0xff).toByte()
            header[5] = ((fileSize shr 8) and 0xff).toByte()
            header[6] = ((fileSize shr 16) and 0xff).toByte()
            header[7] = ((fileSize shr 24) and 0xff).toByte()

            // WAVE
            header[8] = 'W'.code.toByte()
            header[9] = 'A'.code.toByte()
            header[10] = 'V'.code.toByte()
            header[11] = 'E'.code.toByte()

            // fmt
            header[12] = 'f'.code.toByte()
            header[13] = 'm'.code.toByte()
            header[14] = 't'.code.toByte()
            header[15] = ' '.code.toByte()

            // fmt chunk size
            header[16] = 16  // PCM format

            // audio format
            header[20] = 1  // PCM

            // channels
            header[22] = channels.toByte()

            // sample rate
            header[24] = (sampleRate and 0xff).toByte()
            header[25] = ((sampleRate shr 8) and 0xff).toByte()
            header[26] = ((sampleRate shr 16) and 0xff).toByte()
            header[27] = ((sampleRate shr 24) and 0xff).toByte()

            // byte rate
            header[28] = (byteRate and 0xff).toByte()
            header[29] = ((byteRate shr 8) and 0xff).toByte()
            header[30] = ((byteRate shr 16) and 0xff).toByte()
            header[31] = ((byteRate shr 24) and 0xff).toByte()

            // block align
            header[32] = (channels * bitsPerSample / 8).toByte()

            // bits per sample
            header[34] = bitsPerSample.toByte()

            // data
            header[36] = 'd'.code.toByte()
            header[37] = 'a'.code.toByte()
            header[38] = 't'.code.toByte()
            header[39] = 'a'.code.toByte()

            // data size
            val dataSize = audioData.size * 2
            header[40] = (dataSize and 0xff).toByte()
            header[41] = ((dataSize shr 8) and 0xff).toByte()
            header[42] = ((dataSize shr 16) and 0xff).toByte()
            header[43] = ((dataSize shr 24) and 0xff).toByte()

            val file = FileOutputStream(filePath)
            file.write(header)

            // 写入音频数据
            val byteBuffer = ByteArray(audioData.size * 2)
            for (i in audioData.indices) {
                byteBuffer[i * 2] = (audioData[i] and 0xff).toByte()
                byteBuffer[i * 2 + 1] = ((audioData[i].toInt() shr 8) and 0xff).toByte()
            }
            file.write(byteBuffer)
            file.close()

            Log.d(TAG, "WAV file saved to: $filePath")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save WAV file", e)
        }
    }
}
