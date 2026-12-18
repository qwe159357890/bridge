package org.webrtc;

/**
 * 摄像头采集器接口占位（对齐官方 APK 的 org/webrtc/CameraVideoCapturer）。
 *
 * librtcsdk 构造 Camera2Capturer 时需要 CameraVideoCapturer$CameraEventsHandler 类型，
 * 这里只保留该嵌套事件回调接口。
 */
public interface CameraVideoCapturer {

    /** 摄像头事件回调接口占位（对应官方 CameraVideoCapturer$CameraEventsHandler）。 */
    interface CameraEventsHandler {
    }
}
