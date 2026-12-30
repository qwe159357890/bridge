# Bridge 混淆规则
# 保活模块：KeepAliveService 通过反射注册入口 Activity，保持相关类
-keep class my.bridge.com.keepalive.** { *; }
# VNT 组网（v0.2.131，2.x）：com.vnt.* 是官方 VntApp 2.0 的 JNI 绑定，
# native 侧符号按「包名+类名」硬编码（Java_com_vnt_VntManager_nativeCreateNetwork 等）。
# R8 混淆或移除会直接抛 UnsatisfiedLinkError。
-keep class com.vnt.** { *; }
# 乔安 JaRTC/OVT（v0.3.039）：librtcsdk 通过 FindClass("org/webrtc/WebRtcClassLoader")
# 取应用 ClassLoader，R8 不可移除/改名。
-keep class org.webrtc.WebRtcClassLoader { *; }
# librtcsdk 的 InitAndroid 通过 FindClass("org/webrtc/ContextUtils") 调 initialize(Context)
-keep class org.webrtc.ContextUtils { *; }
# librtcsdk 通过类加载器取 org/webrtc/ApplicationContextProvider.getApplicationContext()
-keep class org.webrtc.ApplicationContextProvider { *; }
# librtcsdk 音频设备初始化通过类加载器取 org.webrtc.audio.WebRtcAudioManager
-keep class org.webrtc.audio.WebRtcAudioManager { *; }
# librtcsdk 音频设备初始化通过类加载器取 org/webrtc/audio/WebRtcAudioRecord 与 WebRtcAudioTrack
-keep class org.webrtc.audio.WebRtcAudioRecord { *; }
-keep class org.webrtc.audio.WebRtcAudioTrack { *; }
# librtcsdk 视频源控制器会按类名加载 org/webrtc/JEglBase、EglBase、SurfaceTextureHelper、Camera2Capturer 等
-keep class org.webrtc.** { *; }

# SSH 服务器（v0.2.34）：MINA SSHD / Apache MINA / BouncyCastle 内部大量反射与
# 安全 provider 注册，整包 keep 换取 release 构建确定性（R8 只影响 release，debug 不混淆）。
-keep class org.apache.sshd.** { *; }
-keep class org.apache.mina.** { *; }
-keep class org.bouncycastle.** { *; }
-dontwarn org.apache.sshd.**
-dontwarn org.apache.mina.**
-dontwarn org.bouncycastle.**
-dontwarn org.slf4j.**

# 斗地主本地战绩/未完成对局存档使用 Gson 按字段名序列化，R8 不可改名/移除模型字段
-keep class my.bridge.com.game.doudizhu.DdzCard { *; }
-keep class my.bridge.com.game.doudizhu.DdzCardTypeInfo { *; }
-keep class my.bridge.com.game.doudizhu.DdzLastPlay { *; }
-keep class my.bridge.com.game.doudizhu.DdzPlay { *; }
-keep class my.bridge.com.game.doudizhu.DdzStats { *; }
-keep class my.bridge.com.game.doudizhu.DdzSavedGame { *; }


