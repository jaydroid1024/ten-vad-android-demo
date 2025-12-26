package net.surina.soundtouch;

/**
 * SoundTouch Audio Processing Library for Android
 *
 * This is a Java interface to the SoundTouch audio processing library,
 * which can change tempo, pitch and playback rate parameters independently.
 *
 * SoundTouch库的Java接口包装器
 * 支持音调、速度、播放速率的独立调节
 */
public final class SoundTouch
{
    // Native interface function that returns SoundTouch version string.
    // This invokes the native c++ routine defined in "soundtouch-jni.cpp".
    public native final static String getVersionString();

    private native final void setTempo(long handle, float tempo);

    private native final void setPitchSemiTones(long handle, float pitch);

    private native final void setSpeed(long handle, float speed);

    private native final int processFile(long handle, String inputFile, String outputFile);

    public native final static String getErrorString();

    private native final static long newInstance();

    private native final void deleteInstance(long handle);

    long handle = 0;


    public SoundTouch()
    {
    	handle = newInstance();
    }


    public void close()
    {
    	deleteInstance(handle);
    	handle = 0;
    }


    /**
     * 设置速度（仅影响播放速度，不影响音调）
     * @param tempo 速度系数（1.0 = 正常速度, 0.5 = 半速, 2.0 = 两倍速）
     */
    public void setTempo(float tempo)
    {
    	setTempo(handle, tempo);
    }


    /**
     * 设置音调（以半音为单位）
     * @param pitch 音调调整值（0 = 正常音调, -12 = 降低一个八度, 12 = 提高一个八度）
     */
    public void setPitchSemiTones(float pitch)
    {
    	setPitchSemiTones(handle, pitch);
    }


    /**
     * 设置播放速率（同时影响速度和音调）
     * @param speed 播放速率（1.0 = 正常速率, 0.5 = 半速, 2.0 = 两倍速）
     */
    public void setSpeed(float speed)
    {
    	setSpeed(handle, speed);
    }


    /**
     * 处理音频文件
     * @param inputFile 输入文件路径
     * @param outputFile 输出文件路径
     * @return 0表示成功，非0表示失败
     */
    public int processFile(String inputFile, String outputFile)
    {
    	return processFile(handle, inputFile, outputFile);
    }

    // Load the native library upon startup
    static
    {
        System.loadLibrary("soundtouch");
    }
}