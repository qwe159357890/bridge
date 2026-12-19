package org.webrtc.audio;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;

import java.nio.ByteBuffer;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

/**
 * WebRTC 录音设备实现（对齐官方 APK 的 org/webrtc/audio/WebRtcAudioRecord）。
 *
 * librtcsdk 的 OVT 对讲通过官方两步序 848 + RtcForappEnableMicrophone(1) 启用
 * SDK 内嵌 WebRTC 引擎采集上行；引擎经本类 initRecording/startRecording 启动
 * AudioRecord，并在采集线程中把每帧 PCM 通过 nativeDataIsRecorded 送入原生
 * AudioDeviceBuffer（后续 NS/AGC/AEC 与编码均在 SDK 内完成）。
 *
 * 早期只做占位实现（startRecording 直接返回 true 不采集），导致 OVT 对讲
 * “显示已开启但摄像头无声”，且与原生录音状态机不匹配可能触发崩溃；
 * 现改为真实采集实现。
 */
public class WebRtcAudioRecord {

    private static final int CALLBACK_BUFFER_SIZE_MS = 10;
    private static final int BUFFERS_PER_SECOND = 1000 / CALLBACK_BUFFER_SIZE_MS;
    private static final int BYTES_PER_SAMPLE = 2;

    private final Context context;
    private final AudioManager audioManager;

    private long nativeAudioRecord;
    private ByteBuffer byteBuffer;
    private AudioRecord audioRecord;
    private volatile boolean microphoneMute;
    private AudioDeviceInfo preferredDevice;

    private int sampleRate = 16000;
    private int channels = 1;
    private Thread audioThread;
    private volatile boolean isRecording;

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

    /** 返回初始化后的录音采样率。 */
    public int getSampleRate() {
        return sampleRate;
    }

    /** 初始化录音参数：分配直接 ByteBuffer、创建 AudioRecord 并通知 native 侧缓存地址。 */
    private int initRecording(int sampleRate, int channels) {
        this.sampleRate = sampleRate;
        this.channels = channels;
        stopAndReleaseAudioRecord();
        int frameSize = Math.max(1, sampleRate / BUFFERS_PER_SECOND);
        int bytesPerFrame = BYTES_PER_SAMPLE * Math.max(1, channels);
        byteBuffer = ByteBuffer.allocateDirect(frameSize * bytesPerFrame);
        if (nativeAudioRecord != 0) {
            nativeCacheDirectBufferAddress(nativeAudioRecord, byteBuffer);
        }
        int channelMask = channels == 1 ? AudioFormat.CHANNEL_IN_MONO : AudioFormat.CHANNEL_IN_STEREO;
        int minBuffer = AudioRecord.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuffer <= 0) {
            minBuffer = frameSize * bytesPerFrame * 4;
        }
        int bufferBytes = Math.max(minBuffer * 2, frameSize * bytesPerFrame * 4);
        AudioRecord rec = createAudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                sampleRate, channelMask, bufferBytes);
        if (rec == null) {
            rec = createAudioRecord(MediaRecorder.AudioSource.MIC, sampleRate, channelMask, bufferBytes);
        }
        audioRecord = rec;
        if (rec == null) {
            return -1;
        }
        return frameSize;
    }

    /** 创建并校验 AudioRecord（初始化失败或权限异常返回 null）。 */
    private AudioRecord createAudioRecord(int source, int sampleRate, int channelMask, int bufferBytes) {
        AudioRecord rec = null;
        try {
            rec = new AudioRecord(source, sampleRate, channelMask,
                    AudioFormat.ENCODING_PCM_16BIT, bufferBytes);
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                try {
                    rec.release();
                } catch (Throwable ignored) {
                }
                return null;
            }
            return rec;
        } catch (Throwable t) {
            if (rec != null) {
                try {
                    rec.release();
                } catch (Throwable ignored) {
                }
            }
            return null;
        }
    }

    /** 启动录音：拉起采集线程，持续把 PCM 送入 native 侧 AudioDeviceBuffer。 */
    private boolean startRecording() {
        final AudioRecord rec = audioRecord;
        if (rec == null) {
            return false;
        }
        if (preferredDevice != null) {
            try {
                rec.setPreferredDevice(preferredDevice);
            } catch (Throwable ignored) {
            }
        }
        try {
            rec.startRecording();
        } catch (Throwable t) {
            return false;
        }
        if (rec.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
            return false;
        }
        isRecording = true;
        final int frameBytes = Math.max(1, sampleRate / BUFFERS_PER_SECOND) * BYTES_PER_SAMPLE * Math.max(1, channels);
        final byte[] tmp = new byte[frameBytes];
        audioThread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (isRecording && !Thread.currentThread().isInterrupted()) {
                    int n;
                    try {
                        n = rec.read(tmp, 0, frameBytes);
                    } catch (Throwable t) {
                        break;
                    }
                    if (n <= 0) {
                        if (n < 0) {
                            break;
                        }
                        continue;
                    }
                    ByteBuffer bb = byteBuffer;
                    if (bb == null) {
                        break;
                    }
                    bb.clear();
                    if (microphoneMute) {
                        for (int i = 0; i < n; i++) {
                            tmp[i] = 0;
                        }
                    }
                    bb.put(tmp, 0, n);
                    bb.position(n);
                    if (nativeAudioRecord == 0) {
                        continue;
                    }
                    try {
                        nativeDataIsRecorded(nativeAudioRecord, n, System.nanoTime());
                    } catch (Throwable t) {
                        break;
                    }
                }
            }
        }, "WebRtcAudioRecord");
        audioThread.start();
        return true;
    }

    /** 停止录音：停止采集线程并释放 AudioRecord。 */
    private boolean stopRecording() {
        isRecording = false;
        AudioRecord rec = audioRecord;
        if (rec != null) {
            try {
                rec.stop();
            } catch (Throwable ignored) {
            }
        }
        Thread t = audioThread;
        audioThread = null;
        if (t != null && t != Thread.currentThread()) {
            try {
                t.join(600);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        stopAndReleaseAudioRecord();
        return true;
    }

    /** 释放当前 AudioRecord（幂等）。 */
    private void stopAndReleaseAudioRecord() {
        AudioRecord rec = audioRecord;
        audioRecord = null;
        if (rec != null) {
            try {
                rec.stop();
            } catch (Throwable ignored) {
            }
            try {
                rec.release();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 是否支持硬件回声消除（软件 APM 由 SDK 引擎内置，硬件不启用）。 */
    public boolean isAcousticEchoCancelerSupported() {
        return false;
    }

    /** 是否支持硬件噪声抑制（软件 NS 由 SDK 引擎内置，硬件不启用）。 */
    public boolean isNoiseSuppressorSupported() {
        return false;
    }

    /** 开关麦克风静音（静音时送入全零 PCM 维持时序）。 */
    public void setMicrophoneMute(boolean mute) {
        this.microphoneMute = mute;
    }

    /** 设置首选音频输入设备。 */
    public void setPreferredDevice(AudioDeviceInfo deviceInfo) {
        this.preferredDevice = deviceInfo;
    }

    /** 设置硬件噪声抑制开关（不支持）。 */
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

    /** 上报已录制的音频数据（由 librtcsdk 导出实现）。 */
    private native void nativeDataIsRecorded(long nativeAudioRecord, int bytes, long captureTimeNs);
}
