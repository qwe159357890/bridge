package org.webrtc;

/**
 * EGL10 实现占位类（对齐官方 APK 的 org/webrtc/EglBase10）。
 *
 * 仅用于满足 JEglBase 静态工厂方法的返回类型与签名匹配，不执行真实 EGL10 操作。
 */
public class EglBase10 extends EglBase {

    /** EGL10 上下文标记接口（对应官方 EglBase10$Context）。 */
    public interface Context extends EglBase.Context {
    }
}
