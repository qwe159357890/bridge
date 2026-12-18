package org.webrtc;

import android.content.Context;

/**
 * WebRTC 应用上下文保存类（对齐官方 APK 的 org/webrtc/ContextUtils）。
 *
 * librtcsdk 的 qax::jni::InitAndroid 通过 FindClass("org/webrtc/ContextUtils") 取静态方法
 * initialize(Context) 注入应用 Context；缺失该类会在 helpers_android.cc 触发 RTC_CHECK 致命崩溃。
 */
public class ContextUtils {

    private static Context applicationContext;

    /** 保存应用 Context（SDK 通过 JNI 调用）。 */
    public static void initialize(Context applicationContext) {
        if (applicationContext == null) {
            throw new IllegalArgumentException("Application context cannot be null.");
        }
        ContextUtils.applicationContext = applicationContext;
    }

    /** 获取应用 Context。 */
    public static Context getApplicationContext() {
        if (applicationContext == null) {
            throw new RuntimeException("ContextUtils is not initialized.");
        }
        return applicationContext;
    }
}
