package org.webrtc;

/**
 * 摄像头采集观察者接口占位（对齐官方 APK 的 org/webrtc/CapturerObserver）。
 *
 * 仅用于满足 Camera2Capturer.initialize 方法签名所需类型，本项目不使用本地采集回调。
 */
public interface CapturerObserver {

    /** 采集启动通知（占位方法）。 */
    void onCapturerStarted(boolean success);

    /** 采集停止通知（占位方法）。 */
    void onCapturerStopped();

    /** 收到一帧画面通知（占位方法）。 */
    void onFrameCaptured(VideoFrame frame);
}
