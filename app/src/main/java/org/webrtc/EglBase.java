package org.webrtc;

/**
 * WebRTC EGL 上下文最小实现类（对齐官方 APK 的 org/webrtc/EglBase）。
 *
 * librtcsdk 的 JavaWrapperVideoSourceController 会通过 FindClass("org/webrtc/EglBase")
 * 查找 getEglBaseContext()/release() 并缓存 MethodID；本项目只接收远端画面，
 * 不需要本地 OpenGL 渲染/采集，这里提供最小对象即可满足 JNI 调用链。
 */
public class EglBase {

    /** EGL 上下文标记接口（对应官方 EglBase$Context）。 */
    public interface Context {
    }

    /** EGL 连接对象占位类（对应官方 EglBase$EglConnection）。 */
    public static class EglConnection implements Context {
    }

    /** 返回一个非空上下文对象，避免原生侧对返回值判空后中止初始化。 */
    public Context getEglBaseContext() {
        StubTrace.log("EglBase.getEglBaseContext");
        return new EglConnection();
    }

    /** 释放 EGL 资源（本实现无真实资源，空操作）。 */
    public void release() {
        StubTrace.log("EglBase.release");
    }
}
