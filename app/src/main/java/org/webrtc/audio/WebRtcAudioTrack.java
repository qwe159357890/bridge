package org.webrtc.audio;

import android.content.Context;
import android.media.AudioManager;
import android.media.AudioTrack;

import java.nio.ByteBuffer;

/**
 * WebRTC 播放设备最小实现类（对齐官方 APK 的 org/webrtc/audio/WebRtcAudioTrack）。
 *
 * librtcsdk 的 audio_track_jni 在初始化音频设备时通过类加载器加载本类，
 * 调用构造方法 WebRtcAudioTrack(Context, AudioManager) 并继续查找
 * setNativeAudioTrack / initPlayout / startPlayout / stopPlayout 等方法；
 * 缺失该类会让 FindClassFromClassLoader 抛异常并触发 RTC_CHECK 致命中止。
 * 本项目 OVT 的本地播放由 ExoPlayer 负责，SDK 自身播放轨仅需满足 JNI 调用即可。
 */
public class WebRtcAudioTrack {

    private static final int CALLBACK_BUFFER_SIZE_MS = 10;
    private static final int BUFFERS_PER_SECOND = 1000 / CALLBACK_BUFFER_SIZE_MS;
    private static final int BYTES_PER_SAMPLE = 2;
    private static final int DEFAULT_SAMPLE_RATE_HZ = 16000;

    private final Context context;
    private final AudioManager audioManager;

    private long nativeAudioTrack;
    private ByteBuffer byteBuffer;
    private AudioTrack audioTrack;
    private volatile boolean speakerMute;

    /** 构造：保存 Context 与 AudioManager（JNI 通过 2 参构造创建实例）。 */
    public WebRtcAudioTrack(Context context, AudioManager audioManager) {
        this.context = context;
        this.audioManager = audioManager;
    }

    /** 保存 native 侧音频播放对象指针（JNI 调用）。 */
    public void setNativeAudioTrack(long nativeAudioTrack) {
        this.nativeAudioTrack = nativeAudioTrack;
    }

    /** 初始化播放（官方新版为 3 参签名：采样率、声道数、音量/延迟参数）。 */
    private int initPlayout(int sampleRate, int channels, double unused) {
        return initPlayoutInternal(sampleRate, channels);
    }

    /** 初始化播放（兼容 2 参调用签名：采样率、声道数）。 */
    private int initPlayout(int sampleRate, int channels) {
        return initPlayoutInternal(sampleRate, channels);
    }

    /** 初始化播放缓冲：分配直接 ByteBuffer 并通知 native 侧缓存地址。 */
    private int initPlayoutInternal(int sampleRate, int channels) {
        int frameSize = Math.max(1, sampleRate / BUFFERS_PER_SECOND);
        int bytesPerFrame = BYTES_PER_SAMPLE * Math.max(1, channels);
        byteBuffer = ByteBuffer.allocateDirect(frameSize * bytesPerFrame);
        if (nativeAudioTrack != 0) {
            nativeCacheDirectBufferAddress(nativeAudioTrack, byteBuffer);
        }
        return frameSize;
    }

    /** 启动播放：本地播放由 ExoPlayer 负责，这里直接返回成功。 */
    private boolean startPlayout() {
        return true;
    }

    /** 停止播放并释放本地 AudioTrack 引用。 */
    private boolean stopPlayout() {
        if (audioTrack != null) {
            try {
                audioTrack.release();
            } catch (Throwable ignored) {
            }
            audioTrack = null;
        }
        return true;
    }

    /** 开关扬声器静音（仅记录状态）。 */
    public void setSpeakerMute(boolean mute) {
        this.speakerMute = mute;
    }

    /** 读取播放欠载次数（本实现无真实播放线程，固定返回 0）。 */
    private int GetPlayoutUnderrunCount() {
        return 0;
    }

    /** 读取当前播放缓冲帧数（JNI 查询，固定返回 0）。 */
    private int getBufferSizeInFrames() {
        return 0;
    }

    /** 读取初始播放缓冲帧数（JNI 查询，固定返回 0）。 */
    private int getInitialBufferSizeInFrames() {
        return 0;
    }

    /** 读取系统音乐流最大音量（JNI 查询，返回 0）。 */
    private int getStreamMaxVolume() {
        return 0;
    }

    /** 读取当前音乐流音量（JNI 查询，返回 0）。 */
    private int getStreamVolume() {
        return 0;
    }

    /** 设置音乐流音量（JNI 调用，无真实播放设备，直接返回 true）。 */
    private boolean setStreamVolume(int volume) {
        return true;
    }

    /** 缓存 native 侧共享的直接 ByteBuffer 地址（由 librtcsdk 导出实现）。 */
    private static native void nativeCacheDirectBufferAddress(long nativeAudioTrack, ByteBuffer byteBuffer);

    /** 从 native 侧取播放数据（由 librtcsdk 导出实现，本实现不启动播放线程不会调用）。 */
    private static native void nativeGetPlayoutData(long nativeAudioTrack, int bytes);
}
