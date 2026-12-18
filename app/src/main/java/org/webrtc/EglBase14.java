package org.webrtc;

/**
 * EGL14 实现占位类（对齐官方 APK 的 org/webrtc/EglBase14）。
 *
 * 仅用于满足 JEglBase 静态工厂方法的返回类型与签名匹配，不执行真实 EGL14 操作。
 */
public class EglBase14 extends EglBase {

    /** EGL14 上下文标记接口（对应官方 EglBase14$Context）。 */
    public interface Context extends EglBase.Context {
    }
}
