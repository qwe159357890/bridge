package org.webrtc;

/**
 * WebRTC 类加载器桥接类（对齐官方乔安 APK 的 org/webrtc/WebRtcClassLoader）。
 *
 * librtcsdk.so 的 qax::jni::InitGlobalJniVariables 在 libja-rtc.so 的 JNI_OnLoad 中
 * 通过 FindClass("org/webrtc/WebRtcClassLoader") 获取应用类加载器并缓存；
 * 缺失该类会触发原生 fatal 导致点击乔安 OVT 直播崩溃。
 */
class WebRtcClassLoader {

    /** 返回应用类加载器（JNI 通过 GetStaticMethodID + CallStaticObjectMethod 调用）。 */
    public static Object getClassLoader() {
        ClassLoader classLoader = WebRtcClassLoader.class.getClassLoader();
        if (classLoader != null) {
            return classLoader;
        }
        throw new RuntimeException("Failed to get WebRTC class loader.");
    }
}
