package org.webrtc;

/**
 * WebRTC 纹理辅助类最小实现（对齐官方 APK 的 org/webrtc/SurfaceTextureHelper）。
 *
 * librtcsdk 通过 FindClass("org/webrtc/SurfaceTextureHelper") 查找静态 create(String, EglBase.Context)
 * 与实例 dispose()；本项目不启用本地摄像头采集，仅提供满足 JNI 查找的对象壳。
 */
public class SurfaceTextureHelper {

    /** 创建纹理辅助对象（无真实 SurfaceTexture，仅返回占位实例）。 */
    public static SurfaceTextureHelper create(String threadName, EglBase.Context eglContext) {
        StubTrace.log("SurfaceTextureHelper.create");
        return new SurfaceTextureHelper();
    }

    /** 释放纹理辅助资源（本实现无真实资源，空操作）。 */
    public void dispose() {
        StubTrace.log("SurfaceTextureHelper.dispose");
    }
}
