package org.webrtc.audio;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioRecord;

import java.nio.ByteBuffer;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

/**
 * WebRTC 录音设备最小实现类（对齐官方 APK 的 org/webrtc/audio/WebRtcAudioRecord）。
 *
 * librtcsdk 的 audio_record_jni 在初始化音频设备时通过类加载器加载本类，
 * 调用构造方法 WebRtcAudioRecord(Context, AudioManager) 并继续查找
 * setNativeAudioRecord / initRecording / startRecording / stopRecording 等方法；
 * 缺失该类会让 FindClassFromClassLoader 抛异常并触发 RTC_CHECK 致命中止。
 * 本项目 OVT 只做下行观看与音频转发，不启用麦克风采集，因此这里只实现 JNI 必需的方法。
 */
public class WebRtcAudioRecord {

    private static final int CALLBACK_BUFFER_SIZE_MS = 10;
    private static final int BUFFERS_PER_SECOND = 1000 / CALLBACK_BUFFER_SIZE_MS;
    private static final int BYTES_PER_SAMPLE = 2;
    private static final int DEFAULT_SAMPLE_RATE_HZ = 16000;

    private final Context context;
    private final AudioManager audioManager;

    private long nativeAudioRecord;
    private ByteBuffer byteBuffer;
    private AudioRecord audioRecord;
    private volatile boolean microphoneMute;
    private AudioDeviceInfo preferredDevice;

    /** 构造：保存 Context 与 AudioManager（JNI 通过 2 参构造创建实例）。 */
    public WebRtcAudioRecord(Context context, AudioManager audioManager) {
        this.context = context;
        this.audioManager = audioManager;
    }

    /** 返回默认调度线程池（与官方方法签名保持一致）。 */
    public static ScheduledExecutorService newDefaultScheduler() {
        return Executors.newSingleThreadScheduledExecutor();
    }

    /** 保存 native 侧音频录音对象指针（JNI 调用）。 */
    public void setNativeAudioRecord(long nativeAudioRecord) {
        this.nativeAudioRecord = nativeAudioRecord;
    }

    /** 初始化录音参数：分配直接 ByteBuffer 并通知 native 侧缓存地址。 */
    private int initRecording(int sampleRate, int channels) {
        int frameSize = Math.max(1, sampleRate / BUFFERS_PER_SECOND);
        int bytesPerFrame = BYTES_PER_SAMPLE * Math.max(1, channels);
        byteBuffer = ByteBuffer.allocateDirect(frameSize * bytesPerFrame);
        if (nativeAudioRecord != 0) {
            nativeCacheDirectBufferAddress(nativeAudioRecord, byteBuffer);
        }
        return frameSize;
    }

    /** 启动录音：下行观看不需要麦克风，直接返回成功。 */
    private boolean startRecording() {
        return true;
    }

    /** 停止录音并释放本地 AudioRecord 引用。 */
    private boolean stopRecording() {
        if (audioRecord != null) {
            try {
                audioRecord.release();
            } catch (Throwable ignored) {
            }
            audioRecord = null;
        }
        return true;
    }

    /** 是否支持硬件回声消除（本实现不启用）。 */
    public boolean isAcousticEchoCancelerSupported() {
        return false;
    }

    /** 是否支持硬件噪声抑制（本实现不启用）。 */
    public boolean isNoiseSuppressorSupported() {
        return false;
    }

    /** 开关麦克风静音（仅记录状态）。 */
    public void setMicrophoneMute(boolean mute) {
        this.microphoneMute = mute;
    }

    /** 设置首选音频输入设备（仅记录状态）。 */
    public void setPreferredDevice(AudioDeviceInfo deviceInfo) {
        this.preferredDevice = deviceInfo;
    }

    /** 设置噪声抑制开关（本实现不支持，返回 false）。 */
    public boolean setNoiseSuppressorEnabled(boolean enabled) {
        return false;
    }

    /** 音频配置校验结果（返回 true 避免 native 侧重试）。 */
    public boolean isAudioConfigVerified() {
        return true;
    }

    /** 当前录音会话是否与音频源匹配（返回 true 避免 native 侧重试）。 */
    public boolean isAudioSourceMatchingRecordingSession() {
        return true;
    }

    /** 缓存 native 侧共享的直接 ByteBuffer 地址（由 librtcsdk 导出实现）。 */
    private native void nativeCacheDirectBufferAddress(long nativeAudioRecord, ByteBuffer byteBuffer);

    /** 上报已录制的音频数据（由 librtcsdk 导出实现，本实现不启动采集线程不会调用）。 */
    private native void nativeDataIsRecorded(long nativeAudioRecord, int bytes, long captureTimeNs);
}
