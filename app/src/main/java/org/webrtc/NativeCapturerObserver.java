package org.webrtc;

/**
 * WebRTC 原生采集观察者最小实现类（对齐官方 APK 的 org/webrtc/NativeCapturerObserver）。
 *
 * librtcsdk 的 JavaWrapperVideoSourceController 会 FindClass("org/webrtc/NativeCapturerObserver")
 * 并调用构造方法 (J)V；缺失该类会在 class_loader.cc 触发 RTC_CHECK 致命中止。
 * 本项目不启用本地摄像头采集，回调方法均为空实现。
 */
public class NativeCapturerObserver implements CapturerObserver {

    private final long nativeAndroidVideoTrackSource;

    /** 构造：保存 native 侧视频源指针（不执行任何原生回调）。 */
    public NativeCapturerObserver(long nativeAndroidVideoTrackSource) {
        StubTrace.log("NativeCapturerObserver.<init>");
        this.nativeAndroidVideoTrackSource = nativeAndroidVideoTrackSource;
    }

    /** 采集启动回调（空实现）。 */
    @Override
    public void onCapturerStarted(boolean success) {
    }

    /** 采集停止回调（空实现）。 */
    @Override
    public void onCapturerStopped() {
    }

    /** 收到采集帧回调（空实现）。 */
    @Override
    public void onFrameCaptured(VideoFrame frame) {
    }
}
