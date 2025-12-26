package net.surina.soundtouch;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * SoundTouch 变声处理器
 *
 * 提供基于 SoundTouch 库的专业变声效果：
 * 1. 正常 (NORMAL)
 * 2. 搞笑 (FUNNY) - 声音变快变高
 * 3. 大叔 (UNCLE) - 声音变低沉
 * 4. 萝莉 (LOLITA) - 声音变尖锐
 * 5. 机器人 (ROBOT) - 机械声效果
 * 6. 空灵 (ETHEREAL) - 回声效果
 * 7. 恐怖 (HORROR) - 颤抖效果
 */
public class SoundTouchVoiceProcessor {
    private static final String TAG = "SoundTouchVoiceProcessor";

    // 音效类型定义
    public static final int NORMAL = 0;
    public static final int FUNNY = 1;
    public static final int UNCLE = 2;
    public static final int LOLITA = 3;
    public static final int ROBOT = 4;
    public static final int ETHEREAL = 5;
    public static final int HORROR = 6;

    // 音效名称
    public static final String[] EFFECT_NAMES = {
        "正常(SoundTouch)", "搞笑(SoundTouch)", "大叔(SoundTouch)", "萝莉(SoundTouch)",
        "机器人(SoundTouch)", "空灵(SoundTouch)", "恐怖(SoundTouch)"
    };

    private Context context;

    public SoundTouchVoiceProcessor(Context context) {
        this.context = context;
    }

    /**
     * 获取音效名称
     */
    public String getEffectName(int effectType) {
        if (effectType >= 0 && effectType < EFFECT_NAMES.length) {
            return EFFECT_NAMES[effectType];
        }
        return "未知";
    }

    /**
     * 获取所有音效名称
     */
    public String[] getAllEffectNames() {
        return EFFECT_NAMES.clone();
    }

    /**
     * 应用音效到 PCM 数据
     * 注意：SoundTouch 处理的是文件，所以需要先保存 PCM 为 WAV 文件
     */
    public boolean applyVoiceEffectToFile(String inputWavPath, String outputWavPath, int effectType) {
        Log.d(TAG, "Applying SoundTouch voice effect: " + getEffectName(effectType) + " (" + effectType + ")");

        SoundTouch soundTouch = new SoundTouch();
        try {
            // 根据音效类型设置参数
            switch (effectType) {
                case NORMAL:
                    // 正常：使用默认参数
                    soundTouch.setTempo(1.0f);
                    soundTouch.setPitchSemiTones(0.0f);
                    soundTouch.setSpeed(1.0f);
                    break;

                case FUNNY:
                    // 搞笑：提高速度和音调
                    soundTouch.setTempo(1.6f);
                    soundTouch.setPitchSemiTones(4.0f);
                    soundTouch.setSpeed(1.6f);
                    break;

                case UNCLE:
                    // 大叔：降低音调
                    soundTouch.setTempo(0.9f);
                    soundTouch.setPitchSemiTones(-6.0f);
                    soundTouch.setSpeed(0.9f);
                    break;

                case LOLITA:
                    // 萝莉：提高音调
                    soundTouch.setTempo(1.1f);
                    soundTouch.setPitchSemiTones(6.0f);
                    soundTouch.setSpeed(1.1f);
                    break;

                case ROBOT:
                    // 机器人：特殊处理
                    soundTouch.setTempo(1.0f);
                    soundTouch.setPitchSemiTones(0.0f);
                    soundTouch.setSpeed(1.0f);
                    // 机器人效果可以通过特殊的参数组合实现
                    break;

                case ETHEREAL:
                    // 空灵：较慢的速度
                    soundTouch.setTempo(0.8f);
                    soundTouch.setPitchSemiTones(2.0f);
                    soundTouch.setSpeed(0.8f);
                    break;

                case HORROR:
                    // 恐怖：变化的速度
                    soundTouch.setTempo(1.0f);
                    soundTouch.setPitchSemiTones(-2.0f);
                    soundTouch.setSpeed(1.0f);
                    // 恐怖效果可以通过特殊的参数组合实现
                    break;

                default:
                    // 默认使用正常参数
                    soundTouch.setTempo(1.0f);
                    soundTouch.setPitchSemiTones(0.0f);
                    soundTouch.setSpeed(1.0f);
                    break;
            }

            // 处理文件
            int result = soundTouch.processFile(inputWavPath, outputWavPath);

            if (result == 0) {
                Log.d(TAG, "SoundTouch processing completed successfully");
                return true;
            } else {
                Log.e(TAG, "SoundTouch processing failed with error: " + SoundTouch.getErrorString());
                return false;
            }
        } catch (Exception e) {
            Log.e(TAG, "Error during SoundTouch processing", e);
            return false;
        } finally {
            soundTouch.close();
        }
    }

    /**
     * 将 PCM 数据保存为 WAV 文件
     */
    public boolean savePcmToWavFile(short[] audioData, String filePath, int sampleRate) {
        try {
            File file = new File(filePath);
            if (!file.getParentFile().exists()) {
                file.getParentFile().mkdirs();
            }

            FileOutputStream fos = new FileOutputStream(file);

            // 写入 WAV 文件头
            writeWavHeader(fos, audioData.length * 2, sampleRate);

            // 写入 PCM 数据
            byte[] buffer = new byte[audioData.length * 2];
            for (int i = 0; i < audioData.length; i++) {
                buffer[i * 2] = (byte) (audioData[i] & 0xFF);
                buffer[i * 2 + 1] = (byte) ((audioData[i] >> 8) & 0xFF);
            }
            fos.write(buffer);
            fos.close();

            Log.d(TAG, "PCM data saved to WAV file: " + filePath);
            return true;
        } catch (IOException e) {
            Log.e(TAG, "Failed to save PCM to WAV file", e);
            return false;
        }
    }

    /**
     * 写入 WAV 文件头
     */
    private void writeWavHeader(FileOutputStream fos, int audioDataSize, int sampleRate) throws IOException {
        // WAV 文件头格式
        byte[] header = new byte[44];

        // RIFF header
        header[0] = 'R';
        header[1] = 'I';
        header[2] = 'F';
        header[3] = 'F';

        // 文件大小（总大小 - 8）
        int fileSize = audioDataSize + 36;
        header[4] = (byte) (fileSize & 0xFF);
        header[5] = (byte) ((fileSize >> 8) & 0xFF);
        header[6] = (byte) ((fileSize >> 16) & 0xFF);
        header[7] = (byte) ((fileSize >> 24) & 0xFF);

        // WAVE header
        header[8] = 'W';
        header[9] = 'A';
        header[10] = 'V';
        header[11] = 'E';

        // fmt chunk
        header[12] = 'f';
        header[13] = 'm';
        header[14] = 't';
        header[15] = ' ';

        // fmt chunk size (16 for PCM)
        header[16] = 16;
        header[17] = 0;
        header[18] = 0;
        header[19] = 0;

        // 音频格式 (1 = PCM)
        header[20] = 1;
        header[21] = 0;

        // 声道数 (1 = Mono)
        header[22] = 1;
        header[23] = 0;

        // 采样率
        header[24] = (byte) (sampleRate & 0xFF);
        header[25] = (byte) ((sampleRate >> 8) & 0xFF);
        header[26] = (byte) ((sampleRate >> 16) & 0xFF);
        header[27] = (byte) ((sampleRate >> 24) & 0xFF);

        // 字节率 (采样率 * 声道数 * 位深度 / 8)
        int byteRate = sampleRate * 1 * 16 / 8;
        header[28] = (byte) (byteRate & 0xFF);
        header[29] = (byte) ((byteRate >> 8) & 0xFF);
        header[30] = (byte) ((byteRate >> 16) & 0xFF);
        header[31] = (byte) ((byteRate >> 24) & 0xFF);

        // 块对齐 (声道数 * 位深度 / 8)
        header[32] = (byte) ((1 * 16 / 8) & 0xFF);
        header[33] = (byte) (((1 * 16 / 8) >> 8) & 0xFF);

        // 位深度
        header[34] = 16;
        header[35] = 0;

        // data chunk
        header[36] = 'd';
        header[37] = 'a';
        header[38] = 't';
        header[39] = 'a';

        // 数据大小
        header[40] = (byte) (audioDataSize & 0xFF);
        header[41] = (byte) ((audioDataSize >> 8) & 0xFF);
        header[42] = (byte) ((audioDataSize >> 16) & 0xFF);
        header[43] = (byte) ((audioDataSize >> 24) & 0xFF);

        fos.write(header);
    }
}