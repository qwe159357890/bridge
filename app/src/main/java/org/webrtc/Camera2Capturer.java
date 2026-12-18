package org.webrtc;

import android.content.Context;

/**
 * Camera2 采集器最小实现类（对齐官方 APK 的 org/webrtc/Camera2Capturer）。
 *
 * librtcsdk 的 JavaWrapperVideoSourceController 会 FindClass("org/webrtc/Camera2Capturer")
 * 并缓存构造方法与 initialize/startCapture/stopCapture/changeCaptureFormat/dispose/isScreencast；
 * 本项目只做远端观看，不需要开启手机本地摄像头，所有方法均为安全空实现。
 */
public class Camera2Capturer {

    /** 构造：保存参数（不打开任何摄像头）。 */
    public Camera2Capturer(Context context, String cameraName,
                           CameraVideoCapturer.CameraEventsHandler eventsHandler) {
        StubTrace.log("Camera2Capturer.<init>");
    }

    /** 初始化采集器（空实现）。 */
    public void initialize(SurfaceTextureHelper surfaceTextureHelper, Context context,
                           CapturerObserver capturerObserver) {
        StubTrace.log("Camera2Capturer.initialize");
    }

    /** 开始采集（空实现）。 */
    public void startCapture(int width, int height, int framerate) {
        StubTrace.log("Camera2Capturer.startCapture");
    }

    /** 停止采集（空实现）。 */
    public void stopCapture() {
        StubTrace.log("Camera2Capturer.stopCapture");
    }

    /** 切换采集格式（空实现）。 */
    public void changeCaptureFormat(int width, int height, int framerate) {
        StubTrace.log("Camera2Capturer.changeCaptureFormat");
    }

    /** 释放采集器（空实现）。 */
    public void dispose() {
        StubTrace.log("Camera2Capturer.dispose");
    }

    /** 是否为屏幕采集（固定返回 false）。 */
    public boolean isScreencast() {
        StubTrace.log("Camera2Capturer.isScreencast");
        return false;
    }
}
