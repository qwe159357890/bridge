package org.webrtc;

/**
 * WebRTC EGL 工厂最小实现类（对齐官方 APK 的 org/webrtc/JEglBase）。
 *
 * librtcsdk 的 JavaWrapperVideoSourceController 构造函数会 FindClass("org/webrtc/JEglBase")
 * 并缓存静态方法 create() 的 MethodID；缺失该类会在 class_loader.cc 触发 RTC_CHECK 致命中止。
 */
public class JEglBase {

    /** 创建默认 EGL 上下文包装对象。 */
    public static EglBase create() {
        StubTrace.log("JEglBase.create");
        return new EglBase();
    }

    /** 基于已有上下文创建 EGL 包装对象。 */
    public static EglBase create(EglBase.Context sharedContext) {
        return new EglBase();
    }

    /** 基于已有上下文与配置属性创建 EGL 包装对象。 */
    public static EglBase create(EglBase.Context sharedContext, int[] configAttributes) {
        return new EglBase();
    }

    /** 基于 EGL 连接对象创建 EGL 包装对象。 */
    public static EglBase create(EglBase.EglConnection eglConnection) {
        return new EglBase();
    }

    /** 基于 EGL10 原生上下文创建 EGL10 包装对象。 */
    public static EglBase10 createEgl10(javax.microedition.khronos.egl.EGLContext eglContext, int[] configAttributes) {
        return new EglBase10();
    }

    /** 基于 EGL10 上下文接口创建 EGL10 包装对象。 */
    public static EglBase10 createEgl10(EglBase10.Context sharedContext, int[] configAttributes) {
        return new EglBase10();
    }

    /** 使用默认 EGL10 上下文创建 EGL10 包装对象。 */
    public static EglBase10 createEgl10(int[] configAttributes) {
        return new EglBase10();
    }

    /** 基于 EGL14 原生上下文创建 EGL14 包装对象。 */
    public static EglBase14 createEgl14(android.opengl.EGLContext eglContext, int[] configAttributes) {
        return new EglBase14();
    }

    /** 基于 EGL14 上下文接口创建 EGL14 包装对象。 */
    public static EglBase14 createEgl14(EglBase14.Context sharedContext, int[] configAttributes) {
        return new EglBase14();
    }

    /** 使用默认 EGL14 上下文创建 EGL14 包装对象。 */
    public static EglBase14 createEgl14(int[] configAttributes) {
        return new EglBase14();
    }
}
