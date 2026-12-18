package org.webrtc.audio;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;

/**
 * WebRTC 音频管理器工具类（对齐官方 APK 的 org/webrtc/audio/WebRtcAudioManager）。
 *
 * librtcsdk 初始化音频设备时通过类加载器加载本类并调用 getAudioManager(Context) 等静态方法；
 * 缺失该类会在 class_loader.cc 触发 RTC_CHECK 致命中止。
 */
public class WebRtcAudioManager {

    private static final int DEFAULT_FRAME_PER_BUFFER = 256;
    private static final int DEFAULT_SAMPLE_RATE_HZ = 16000;

    /** 获取系统 AudioManager。 */
    public static AudioManager getAudioManager(Context context) {
        return (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
    }

    /** 获取输入缓冲区帧数。 */
    public static int getInputBufferSize(Context context, AudioManager audioManager,
                                         int sampleRate, int channels) {
        if (isLowLatencyInputSupported(context)) {
            return getLowLatencyFramesPerBuffer(audioManager);
        }
        return getMinInputFrameSize(sampleRate, channels);
    }

    private static int getLowLatencyFramesPerBuffer(AudioManager audioManager) {
        String property = audioManager.getProperty(
                "android.media.property.OUTPUT_FRAMES_PER_BUFFER");
        if (property == null) {
            return DEFAULT_FRAME_PER_BUFFER;
        }
        return Integer.parseInt(property);
    }

    private static int getMinInputFrameSize(int sampleRate, int channels) {
        int channelConfig = channels == 1
                ? AudioFormat.CHANNEL_IN_MONO : AudioFormat.CHANNEL_IN_STEREO;
        int bytesPerFrame = channels * 2;
        return AudioRecord.getMinBufferSize(sampleRate, channelConfig,
                AudioFormat.ENCODING_PCM_16BIT) / bytesPerFrame;
    }

    private static int getMinOutputFrameSize(int sampleRate, int channels) {
        int channelConfig = channels == 1
                ? AudioFormat.CHANNEL_OUT_MONO
                : AudioFormat.CHANNEL_OUT_STEREO;
        int bytesPerFrame = channels * 2;
        return AudioTrack.getMinBufferSize(sampleRate, channelConfig,
                AudioFormat.ENCODING_PCM_16BIT) / bytesPerFrame;
    }

    /** 获取输出缓冲区帧数。 */
    public static int getOutputBufferSize(Context context, AudioManager audioManager,
                                          int sampleRate, int channels) {
        if (isLowLatencyOutputSupported(context)) {
            return getLowLatencyFramesPerBuffer(audioManager);
        }
        return getMinOutputFrameSize(sampleRate, channels);
    }

    /** 获取输出采样率（读系统属性，缺省 16000）。 */
    public static int getSampleRate(AudioManager audioManager) {
        String property = audioManager.getProperty(
                "android.media.property.OUTPUT_SAMPLE_RATE");
        if (property == null) {
            return DEFAULT_SAMPLE_RATE_HZ;
        }
        try {
            return Integer.parseInt(property);
        } catch (NumberFormatException e) {
            return DEFAULT_SAMPLE_RATE_HZ;
        }
    }

    /** 是否支持低延迟输入。 */
    public static boolean isLowLatencyInputSupported(Context context) {
        return isLowLatencyOutputSupported(context);
    }

    /** 是否支持低延迟输出。 */
    public static boolean isLowLatencyOutputSupported(Context context) {
        return context.getPackageManager()
                .hasSystemFeature("android.hardware.audio.low_latency");
    }
}
