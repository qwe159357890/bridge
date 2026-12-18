package org.webrtc;

import android.content.Context;

/**
 * WebRTC 应用上下文提供类（对齐官方 APK 的 org/webrtc/ApplicationContextProvider）。
 *
 * librtcsdk 的 FindClassFromClassLoader 会加载本类并调用静态方法 getApplicationContext()；
 * 缺失时 class_loader.cc 的 RTC_CHECK(!env->ExceptionCheck()) 触发致命中止。
 */
public class ApplicationContextProvider {

    /** 返回应用 Context（由 ContextUtils.initialize 提前注入）。 */
    public static Context getApplicationContext() {
        return ContextUtils.getApplicationContext();
    }
}
