plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// 内部测试阶段统一签名配置：本机与 CI 共用同一份 keystore，
// 避免「签名冲突」导致无法覆盖安装。keystore 入库（PKCS12 格式）。
val keystoreFile = rootProject.file("app/bridge-debug.keystore")

android {
    namespace = "my.bridge.com"
    compileSdk = 36

    defaultConfig {
        applicationId = "my.bridge.com"
        minSdk = 24
        targetSdk = 36
        // 版本号单一来源：release.py 会自动递增并写回此处，CI 打包直接读取。
        // v0.3.021：快递扫码多端同步（服务端权威 + 本地缓存 + 实时订阅 scan_changed），
        //   记录 id 改全局 UUID、上传状态机（回写 hit/miss/duplicate + 待重传 FAILED 标记）、
        //   存量迁移（同日会话按日期合并）、PC 端零改动。
        // v0.3.020：工具页新增「家谱」入口（WebView 内嵌 familytree 前端，复用借鉴项目图标）。
        // v0.3.019：花费统计「其他」类别支持自定义类型名录入，图标替换为用户提供 SVG。
        // v0.3.018：工具宫格名称「网络」→「网络测速」（与功能实际语义对齐）。
        // v0.3.017：测速修复（速率换算 bps→Mbps 降 1e6 倍、累计均值替代瞬时采样、
        // 完成态仪表定格下载均值）；工具宫格「网络」置顶第一位，图标改 🚀。
        // v0.3.016：工具页新增「网络测速」：LibreSpeed 协议客户端（8 个国内高校公共节点 +
        // Cloudflare 兜底），下载/上传流量双闸（30MB/15MB/10s），圆环仪表 UI + 节点选择 +
        // 移动数据流量确认弹窗。
        // v0.3.015：保活新增「防杀加固」引导卡（appops 放行命令 + 一键复制）；
        // 蓝牙钥匙页电池优化按钮升级为一键豁免系统对话框（原为跳设置列表页）。
        // v0.3.014：极空新增「花费统计」页（维修/保养花费台账，不含充电；服务端同步留档），
        // 原「统计」页改名「里程统计」；底部导航扩为 5 Tab。
        // v0.3.022：修复 v0.3.021 升级启动崩溃（Gson 反序列化旧扫码存档时新增字段被置
        // null，ScanRecord.copy 非空校验抛 NPE；ScanStore 改 GsonBuilder + InstanceCreator）。
        // v0.3.021：快递扫码多端同步（服务端 scan_store 权威 + 本地缓存 + 实时订阅 +
        // 上传状态机/回写/待重传；设备端记录 id Long→UUID；PC 端零改动）。
        // v0.3.023：崩溃红线全量审计后扫码页 4 处加固（ensureLoaded 反序列化兜底 /
        // dateFmt 串行化 / replace 排序兜底 / 手电筒 runCatching）+ 连接状态横幅
        // （取景框上方全宽横幅 + 结果卡未上报提示 + 横幅点击立即重连）。
        // v0.3.024：修复 v0.3.023 会话排序回归（ScanState.replace 排序主键误用 key=UUID
        // 导致乱序，改回 date 按创建日期倒序「今日在前」）。
        // v0.3.026：工具页新增「新闻」聚合页（纯文字，客户端 OkHttp 直连公开接口，
        // 热榜 8 源 + RSS 5 源，聚合榜单 + 单源视图 + 跨源去重 + 点击打开原文）。
        // v0.3.027：新闻页改版——左侧源边栏（聚合榜单+分类分组，☰ 可收缩/展开）
        // 替代顶部横滑 Tab；点击新闻内嵌 WebView 打开原文（不再跳系统浏览器）。
        // v0.3.028：边栏宽度由固定 200dp 改为按最宽标题自适应（IntrinsicSize.Max +
        // 上限 176dp），避免窄屏手机边栏占据大半屏幕。
        // v0.3.029：新增 NewsPrefs，记忆边栏折叠/展开状态（SharedPreferences），下次进入恢复。
        // v0.3.030：新增 5 个信息查询工具（历史今天/今日金价/金价趋势/今日油价/天气预报），
        // 借鉴 wxhelper nonebot 插件，纯客户端直连 + Canvas 自绘图表（涨红跌绿）。
        // v0.3.031：查询工具优化——历史今天 Tab 切换滚动复位；金价/油价走势图支持点选节点
        // 查看数值；天气预报支持 10/15/30 天预设 + 任意 1-30 天（付费档位自动降级 7 天提示）。
        // v0.3.032：查询工具再优化——天气自定义天数输入框高度修正（placeholder 不再被遮挡）；
        // 金价/油价走势图支持双指缩放 + 单指拖动平移 + 双击复位。
        // v0.3.033：主页顶部新增独立「聚合监控」页（与旧「监控」页零关系）：六平台账号中枢 +
        // 设备列表/封面 + 五平台告警消息（本地 SQLite + 筛选 + 缩略图缓存）；千里眼/和家亲
        // 实时观看（RTSP / HTTP MPEG-TS）；旧监控页代码与配置零改动。
        // v0.3.034：聚合监控完善——六平台内置默认账号密码自动预置预填、平台筛选芯片登录成功高亮；
        // 设备卡片长按右键菜单（刷新状态/查看封面/平台专属/设备信息/设置昵称/显示实际名称）、
        // 在线离线差异化样式、自定义昵称；全链路详细诊断日志；和家亲 GST-G360-CM 完整移植：
        // relay 实时直播 + 自研 MPEG-TS 复用（A-law→AAC，本地 HTTP 供 ExoPlayer）、nhe 事件告警、
        // SD 卡远程回放 + MediaCodec HEVC 解码生成告警缩略图。
        // v0.3.035：聚合监控六平台直播全接入——卡片对齐参考布局（左上刷新按钮/左下刷新时间角标/
        // 封面下方平台名+昵称+在线状态）、默认昵称映射内置；新增小翼管家（ICE/TURN）、Wosee（PPCS UDP）、
        // 大华云联（getRtspUrl + DHAV 解密）、乔安智联（arm64 JNI：TUTK 老款 + JaRTC/OVT 新款 I420→H264）
        // 实时观看；小翼新增 ehomeToken 默认值；旧监控页零改动。
        // v0.3.036：聚合监控兜底补齐——Wosee直连失败自动转 cs2pppp relay 兜底（wosee_prop_table.bin 资产 +
        //   RLY_HELLO/RLY_PORT/RLY_REQ/RLY_PKT/RLY_RDY/REPORT_SESSION_RDY/ALIVE 握手与 loopback 检测）；
        //   乔安 OVT 音频——native hook librtcsdk SRTP 解密出口抓取 PT=100 RTP（AAC-ADTS），
        //   Kotlin 按 RTP seq 排序去重提取 ADTS 并按实际采样率写入 TS 音轨（16kHz→5760 tick/帧）。
        // v0.3.037：修复乔安 OVT 点击直播崩溃——Android arm64 官方 librtcsdk 的 RtcForappInitiate 为
        //   5 参 (JavaVM*, Context jobject, RtcInitArgs*, RtcEventCb*, void*)，此前沿用 Windows 3 参签名
        //   导致 SDK 解引用非法配置指针 SIGSEGV；现补齐 JavaVM/Context 入参并按 Android RtcInitArgs 默认值
        //   填充 log_enable_console/enable_ulpfec/fec_rate/max_fec_frames 等附加字段。
        // v0.3.038：乔安新旧机型点击都崩修复——libqiaoan_jni.so 改为静态链接 libc++（原依赖缺失的
        //   libc++_shared.so 导致加载失败）；原生库按 TUTK/OVT 分离按需加载（不再启动即全量加载两套 SDK），
        //   每步 DiagLog 同步落盘定位；start/ovtInit/StartP2P 关键调用前后补诊断日志。
        // v0.3.039：乔安 OVT 崩溃精确到 libja-rtc.so 加载阶段——其 JNI_OnLoad 调 librtcsdk 的
        //   qax::jni::InitGlobalJniVariables，FindClass("org/webrtc/WebRtcClassLoader") 缺失触发原生 fatal；
        //   新增官方同款 org.webrtc.WebRtcClassLoader 桥接类（proguard keep）；老款 TUTK 改为只开选定通道
        //   （避免第二路 AV 会话冲突）、-20012 静默重试、音频轨首帧 ADTS 到达后才启用（避免无音频包导致
        //   ExoPlayer 永久缓冲），并补 66336/511/768 返回值与音频首包诊断日志。
        // v0.3.040：乔安 OVT 已过 libja-rtc 加载，崩溃点推进到 RtcForappInitiate 内 WrapperCreateEncoder/
        //   DecoderFactory 加载 org/webrtc/DefaultVideo*Factory（App 无 WebRTC Java 层）——在 librtcsdk 两个
        //   工厂函数入口写 16B 绝对跳转钩子，改返回原生 BuiltinVideoEncoderFactory / InternalDecoderFactory；
        //   拆分 ovtPrepare/ovtInitiate/ovtSetLogLevel/ovtInstallAudioHook 四级同步日志；去掉重复显式
        //   QaWakeupGlobalInit（由 ClientApp::Initiate 内部调用）。TUTK 改为视频线程先启动、首个视频帧
        //   到达后再启动音频线程，并补无帧轮询日志。
        // v0.3.041：OVT 钩子改用 W^X 合规映射（跳板先 RW 写完再 mprotect RX；代码页优先 RWX 失败回退 RW）
        //   并新增 ovt_native_diag.txt 逐步原生诊断（CrashReporter 下次启动读取上传云端）；TUTK 按参考
        //   puller 恢复双镜头 ch0+ch1 同会话都打开（v0.3.039 单开通道导致设备不推流、-20012 持续无帧）。
        // v0.3.042：OVT 原生诊断证明工厂钩子已安装但未被调用，崩溃发生在 ClientApp::Initiate 进入
        //   PeerClientFactory 之前——新增致命信号处理器（SIGSEGV/SIGBUS/SIGILL/SIGABRT/SIGFPE）把 PC/LR/
        //   寄存器/故障地址写入诊断文件；并复制官方 APK CA 证书 qacloud_client.cer 到 XQSdkCer 目录。
        //   TUTK：首帧日志增加 head 十六进制并将视频帧裁剪到首个 Annex-B 起始码；音频改为全包扫描 ADTS
        //   同步字（兼容帧前头部），并记录首包 48B 十六进制与 adtsSync 下标。
        // v0.3.043：信号现场定位 OVT 崩溃为 helpers_android.cc 的 RTC_CHECK——qax::jni::InitAndroid 通过
        //   FindClass("org/webrtc/ContextUtils") 调 initialize(Context) 失败触发致命中止；补官方同款
        //   org.webrtc.ContextUtils 类（proguard keep）。TUTK：H.264 帧前插入 AUD(00 00 00 01 09 F0)
        //   帮助 ExoPlayer H264Reader 切分访问单元，解决视频写入 415 帧仍 BUFFERING。
        // v0.3.044：TUTK 视频已可出画面（READY）；音频原始包非 ADTS（8B 头+载荷）先记录首包完整 hex 供
        //   离线分析；OVT 崩溃推进到 class_loader.cc !env->ExceptionCheck()（FindClassFromClassLoader 抛
        //   ClassNotFoundException）——在 librtcsdk 0x105e4e0 入口装 16B 绝对跳转追踪钩子，裸汇编跳板
        //   记录每次查找的类名到原生诊断文件，下次崩溃即可看到缺失类名。
        // v0.3.045：类名追踪定位缺失 org/webrtc/ApplicationContextProvider（SDK 取应用 Context），
        //   补官方同款类并 keep；TUTK 音频前 3 个原始包输出完整 hex（最多 640B）供本机 ffmpeg 验证
        //   8B 头后是否原始 AAC（自封 ADTS）；同步建立 docs/聚合监控功能进度表.md 六平台四功能台账。
        // v0.3.046：类名追踪定位下一个缺失类 org/webrtc/audio/WebRtcAudioManager（SDK 取 AudioManager
        //   与采样率/缓冲参数），补完整官方同签名类；TUTK 音频前 3 包均为 13B（12B 头+1B 载荷），改为
        //   记录前 5 个 >16B 的大音频包完整 hex 供本机 ffmpeg 验证真实编码。
        // v0.3.047：类名追踪定位下一个缺失类 org/webrtc/audio/WebRtcAudioRecord（并预判补
        //   WebRtcAudioTrack），补官方同签名最小实现类 + proguard keep；老款 TUTK 音频根因实锤：
        //   avRecvAudioData 参数顺序错位（官方 Java 为 frameInfo[24]/24/&frameNo），24B frameInfo
        //   写进栈上 &frameNo 越界覆盖紧邻 abuf 头部（前 12=frameInfo 残留），改为官方参数序后
        //   abuf 从 0 字节即为 AAC-ADTS 真帧。
        // v0.3.048：OVT 类名追踪已越过 AudioRecord/Track，initiate/setloglevel/audiohook 全成功，
        //   崩溃推进到 ovtStartP2P 内 JavaWrapperVideoSourceController 加载 org/webrtc/JEglBase；
        //   一次性补 JEglBase/EglBase/EglBase10/EglBase14/SurfaceTextureHelper/Camera2Capturer/
        //   CameraVideoCapturer/CapturerObserver/VideoFrame 最小同签名实现类。TUTK 音频帧已确认是
        //   合法 AAC-ADTS（ffmpeg 解码 8kHz mono），无声根因=视频先写首个 PMT（无音频轨）后
        //   ExoPlayer 忽略后补 PMT 音频；改为音频线程与视频并行启动、首个关键帧前等待音频首帧
        //   置位（<=800ms）并缓存/补写早到音频帧，保证首个 PMT 同时含视频+音频。
        // v0.3.049：OVT 类名追踪再推进到 org/webrtc/NativeCapturerObserver（JEglBase/EglBase/
        //   SurfaceTextureHelper/Camera2Capturer 已通过），补最小同签名实现类；老款 TUTK 音频轨已
        //   正常激活（日志 READY 时触发其它媒体开播判定，说明 AudioTrack 在播），但摄像头原生
        //   音量极低（ffmpeg 实测 max=-49.6dB 均值 -69.6dB）致手机听不见，AggLivePlayer 对乔安老款
        //   使用 PcmGainAudioProcessor +24dB 播放侧放大。
        // v0.3.050：真机确认老款 TUTK 已有声音（功能打通，进度表标记 ✅）；新款 OVT 在
        //   NativeCapturerObserver 类查找后改崩在 jni_generator_helper.cc 的 RTC 断言。新增
        //   sub_b63220 致命断言钩子（记录 file/line/cond/格式化参数）+ Java 桩类调用追踪
        //   (StubTrace 写 ovt_native_diag.txt)，用于精确定位是哪个 JNI 步骤抛异常。
        // v0.3.051：v0.3.050 诊断命中 RTCFATAL "error during GetMethodID: getBufferSizeInFrames"
        //   （NativeCapturerObserver 创建成功后，音频播放轨 JNI 查找缺失方法）；给
        //   WebRtcAudioTrack 补齐 getBufferSizeInFrames/getInitialBufferSizeInFrames/
        //   getStreamMaxVolume/getStreamVolume/setStreamVolume 五个缺失方法。
        // v0.3.052：OVT 不再崩溃并成功收到 I420 640x360/1920x1080、媒体编码器已启动，但一直
        //   BUFFERING——根因=MediaCodec getInputImage 路径 queueInputBuffer size 传 0 被当空帧，
        //   编码器累计输出 0 帧；改为传入 w*h*3/2 有效长度。另 EnableSpeaker 改 true 开启 SDK
        //   音频 RTP 接收/解密（本地放音仍由 TS+ExoPlayer 负责），并记录 RTP PT 分布诊断。
        // v0.3.053：v0.3.052 编码器已输出 538 帧但仍 BUFFERING——根因=OVT 在首个 ADTS 帧到达前
        //   就 audioEnabled=true 写入 PMT，声明 AAC 轨却永远无音频 PES（pt100=0），ExoPlayer 一直
        //   等音频；改为音频轨默认关闭、仅收到首个真实 ADTS 帧才 enableAudio(true)。同时 hook 对
        //   非 PT=100 但载荷含合法 ADTS 的 RTP 也兜底入队，并暴露首非100PT/自动ADTS 计数。
        // v0.3.054：乔安智联音视频定档；开始下一项小翼管家直播取址 HTTP 500 修复——根因是
        //   XiaoyiCloud.postSigned 误把 32 字节 SECRET 截成前 16 字节作 AES 密钥，而参考协议
        //   要求 AES-256 全 32 字节密钥 + SECRET[16:32] 作 IV；已改为完整密钥。
        // v0.3.055：v0.3.054 真机 e_appRegister 已返回 200，但报 JSONException
        //   "String cannot be converted to JSONObject"——根因=postSigned 手动设置了
        //   Accept-Encoding: gzip，OkHttp 不再透明解压，响应体是原始 gzip 字节；删除该手动头。
        // v0.3.056：小翼管家 ehomeToken 自动获取/续期（移植参考项目 2026-12-18 新实现）：
        //   新增 XiaoyiAuth（189 encryptConf/needcaptcha/oAuth2SdkLoginByPassword + XXTea 解密 +
        //   189 refreshToken 刷新 + 主 API loginMode=2 校验 + 失败冷却）；登录/自动登录与直播
        //   start 前自动 ensureToken，凭据存 ehomeToken/ehomeExpireAt/ehomeRefreshToken。
        // v0.3.057：① 删除小翼默认静态 ehomeToken 并一次性清空旧缓存，强制走 189 账密登录验证；
        //   ② 修复加载中返回/回桌面崩溃：LiveManager 不再持锁阻塞 start、onDispose 的 stopLive
        //   改后台 IO 执行、LaunchedEffect 单独透传 CancellationException；
        //   ③ 六平台统一 AudioEnhanceProcessor（90Hz 高通+人声频段增强+自适应噪声门+AGC+限幅）。
        // v0.3.058：音频增强改为成熟开源 WebRTC APM（webrtc-audio-processing 0.3.1，BSD-3）：
        //   新增 arm64 libapm_jni.so（高通+噪声抑制 NS+AGC 自适应数字增益/限幅，预留 AEC 采集模式），
        //   替换手写处理器；新增音频增强设置（关闭/低/中/高，默认中，六平台统一），
        //   聚合监控页与直播页均可实时切换档位。
        // v0.3.059：修复小翼 189 账密登录 result=-17（账户名或密码错误）：
        //   日志显示 Android 189 登录表单/加密链路正常但返回 -17，参考 Python 同账号默认密码可登录；
        //   疑似历史安装本地凭据密码与内置默认不一致（phoneToToken 不校验密码导致未暴露）。
        //   登录失败时先输出脱敏诊断（账号/密码长度/是否内置默认），若为默认账号且密码不一致则用
        //   内置默认密码重试并自动纠正本地凭据；错误提示补充到账号面板重新登录指引。
        // v0.3.060：登录密码框新增「显示/隐藏」切换；音频增强问题排查与加强：
        //   ① 修复 APM 缓冲残余处理在输出容量不足时丢样本的问题（改为原生侧待输出队列）；
        //   ② 档位映射加强：低=kLow、中=kHigh、高=kVeryHigh，AGC 压缩增益 9/15/24dB，新增
        //      档位补偿增益 1.0/1.2/1.5 倍率+限幅，使关闭/低/中/高听感差异明确；
        //   ③ 新增原生自检（底噪衰减/人声增益）与每 2 秒 APM 运行统计日志（帧数/错误码/输入输出
        //      RMS/波形变化率），用于云端日志验证 APM 是否真正生效。
        // v0.3.061：修复乔安双镜头枪机（ch1）一直缓冲：
        //   qiaoan_jni.cpp 的 g_vbufs[8] 只初始化首元素为 -1，其余槽位被零初始化为 ai=0，
        //   导致 ai=1 的 ch1 永远找不到可分配槽位，tutkRecvFrame 直接返回 -1006；
        //   现将 8 个槽位全部初始化为 -1。同时微调音频档位补偿增益：低 1.15x、中 1.25x、高 1.5x。
        // v0.3.062：聚合监控沉浸式 + 直播播放器手势/控制增强：
        //   ① 进入聚合监控页自动沉浸（隐藏主页顶部 Tab 与 APP 底部工具栏），双击返回退出沉浸、
        //      再双击返回主页；进入直播强制保持沉浸；
        //   ② 直播播放器新增数字缩放/平移（双指捏合 1~6x、放大后单指拖动、双击 1x/2x 切换、
        //      底部 +/- 0.5x 与复位按钮）、音量调节（滑块 0~100% + 静音切换，映射 ExoPlayer volume）、
        //      单指点屏显隐控制栏（连接后 4 秒自动隐藏）、返回键优先复位缩放再关闭播放器；
        //   ③ 音量按平台+设备ID 分开持久化记忆（AggPrefs.playerVolume/savePlayerVolume）；
        //   ④ 新增横竖屏切换按钮（ActivityInfo.SENSOR_LANDSCAPE/UNSPECIFIED），MainActivity 声明
        //      configChanges 避免切换方向重建 Activity 导致直播中断。
        // v0.3.062 补充：设备在线/离线状态准确性修复（非状态文件存储位置问题）：
        //   ① 和家亲 andlink 失败回退默认设备时不再写死 online=true，改为离线展示并记录日志；
        //   ② AggMonitorStore 增加全量刷新时间与并发守卫；进入页面/回到前台按可配置节流时长自动
        //      重新拉取各平台真实在线字段，修正长期驻留内存导致的千里眼等平台过期“在线”状态。
        // v0.3.062 补充：移植 Python 客户端设置页（新增 AggSettingsPage.kt）：
        //   ① 自动截取在线设备封面开关（默认关），刷新后自动排队逐台截取在线设备封面；
        //   ② 平台排序上移/下移即时持久化并同步筛选芯片/设备分组/账号面板；
        //   ③ 新增在线状态刷新节流时长设置（默认 60 秒，范围 10~600 秒，步进 10 秒）与「立即刷新」
        //      按钮（点击立即重新登录并拉取六平台真实在线状态，不受节流时长限制）；
        //   ④ 音频增强降噪强度入口整合进设置页；聚合监控顶栏齿轮改为打开设置页。
        // v0.3.063：直播播放器底部工具条与横屏沉浸优化（按已确认 HTML 原型）：
        //   ① 底部只保留 复位/隐藏/横屏/静音 四个图标+文字按钮（复位/横屏蓝色高亮、静音红色高亮），
        //      「隐藏」按钮主动立即收起控制栏；移除 −/+ 缩放按钮与固定倍率文字，放大时顶部显示倍率提示；
        //      顶栏移除横屏按钮，仅保留返回/标题/音频设置/平台标签；
        //   ② 横屏播放时隐藏系统状态栏与底部导航栏（WindowInsetsControllerCompat + 手势呼出），
        //      MainScreen 取消系统栏 padding 让窗口铺满全屏；竖屏/退出直播恢复系统栏和自动旋转。
        // v0.3.064：修复 v0.3.063 直播播放器体验与崩溃问题：
        //   ① 底部四按钮改为「图标在左+文字在右」单行高度 38dp，避免文字被裁剪；
        //   ② 横屏时左上角返回键/系统返回先切回竖屏，再按才关闭播放器；
        //   ③ 横竖屏/系统栏切换后主动 requestApplyInsets + onConfigurationChanged 重发 inset，
        //      修复回竖屏右侧白色边、底部 APP 工具栏与系统导航栏重叠；
        //   ④ 点击隐藏按钮/控制栏不再穿透到画面手势层（记录按下点是否在控制栏区域），
        //      修复“点击后控制栏先隐藏又立刻显示”；
        //   ⑤ QiaoanLiveManager 用 lifecycleLock 串行 start/stop，修复快速关闭重开时
        //      OVT 原生 RtcForappInitiate 与旧会话 ovtTerminate 并发导致 SIGABRT 崩溃。
        // v0.3.065：修复横屏返回竖屏后右侧白边与 APP 底部工具栏和系统导航栏重叠：
        //   根因是隐藏/恢复系统栏后 Compose WindowInsets 残留横屏方向（导航栏 inset 在右侧而非底部）；
        //   AggMonitorUiState 缓存竖屏真实状态栏/导航栏高度（MainActivity 启动/onResume/onWindowFocusChanged 抓取），
        //   MainScreen 竖屏直接按缓存高度 padding(top/bottom，左右 0)，不再依赖可能脏掉的 Compose insets。
        // v0.3.083：修复 MP4 视频轨 codec=none——AOSP MPEG4Writer::makeHEVCCodecSpecificData 从 csd-0
        //   读取以 4 字节起始码开头的 VPS+SPS+PPS 拼接数据并构造 hvcC；改为合并写入 csd-0（AVC 为 SPS+PPS）。
        // v0.3.084：修复手机硬件解码器卡在 1 秒——剔除 CSD 参数集尾部多余 0x00（Media3 H265Reader 会带入
        //   下一个起始码首字节，导致 hvcC 的 PPS 比码流内多 1 字节）；同时把旁路录像改为独立写盘线程+事件队列，
        //   收流线程只入队不做文件 IO，消除点击录像时直播卡顿/BUFFERING。
        // v0.3.085：补齐录像读秒显示（对齐 Python 客户端“录像中 m:ss”），顶部栏红点+已录时长 250ms 采样刷新。
        // v0.3.086：跟进 Python 客户端和家亲更新——内置官方设备类型库 hardware.db（3885 条）+ DCS fullInfo 真实型号识别、
        //   多设备多型号云栈动态判定、设备信息与凭证分组弹窗、设备类型库查看弹窗、nhe token 状态摘要。
        // v0.3.087：跟进 Python 客户端和家亲对讲优化——按设备动态查询虚拟号 OPP（AES 加密 andlink ID）、INVITE 对端替换断言、
        //   握手耗时日志、ACK 后 1.5 秒提示音延迟转绿（可取消打断并走 BYE）、开启中可点击取消。
        // v0.3.088：工具页新增「黄历」：参考黄历查查 0.7.0 原生重绘——今日黄历（宜忌/冲煞/十二时辰/
        //   八字/神煞/生肖参考/五行穿衣）、万年历（1901-2100 周一首日 6 行定高月历 + 休/班角标）、
        //   择日（15 项活动 × 30/60/90 天匹配 + 近 15 天天气防雨）、生活（每日小历/今日穿衣/节气节日/
        //   祈愿抽签/日期工具/术语百科 439 条/时辰养生/梦境手记）、我的（安排+本地提醒/祈愿/收藏/10 套主题）；
        //   历法基于开源 lunar-java（6tail / MIT），数据本地 assets 离线可用，仅天气联网。
        // v0.3.089：跟进 Python 客户端和家亲 T242MC 适配——对讲 INVITE 音频 offer 收敛为仅 PCMA(8)+
        //   telephone-event(106)、200OK 音频块按 PT 词元精确匹配 8（避免视频 PT=98 误命中）；
        //   告警 getAlarmList / 区域 JWT 遇 1011/1014 登录态失效自动重登并重试。
        // v0.3.090：设置→通用→主页页面排序每项新增「隐藏/显示」切换，隐藏后的页面不再显示在主页顶部导航，
        //   至少保留一个可见页面；隐藏集合持久化到 ui_prefs（home_tab_hidden），主页 Tab 索引自动钳制防越界。
        // v0.3.091：工具页新增「实时公交」一步到位（车来了直连：城市/搜索/附近站/站点多站台/线路横纵走向图+车队雷达/
        //   时刻表/一起等；高德 SDK 地图与公交算路 + Web 兜底；收藏/追踪/到站与定时提醒/常驻通知/我的诊断；
        //   含域名轮换、自定义域名/参数覆盖、离线城市快照与降级）。
        // v0.3.092：实时公交首轮真机反馈修复——线路详情“下一班”字符串模板误展示整个对象、
        //   追踪卡片多子节点重叠（BusCard 改 Column + 按钮右对齐）、路线规划定位图标交互反馈、
        //   设置→通用→主页页面排序按钮改紧凑样式避免挤掉页面名称。
        // v0.3.093：实时公交二轮优化——路线规划起点/终点地图选点弹窗（搜索/点选/拖动/缩放/当前位置/逆地理解析）；
        //   追踪提醒改为每少一站提醒一次、剩余≤1站每60秒提醒、已到站只提醒一次、未发车不提醒；
        //   车辆已过目标站自动结束追踪并提示“已过站点”；未发车状态显示“未发车 + 预计发车时间”；
        //   主页页面排序按钮改 clickable Text 真正紧凑；修复输入提示协程取消误判回落。
        // v0.3.094：修复车来了“等待发车”在 line.shortDesc/desc/textTip 中标识时被误判为运行中的问题，
        //   未发车判定优先于已过站判定，发车时间兼容 preArrivalTime 与 textTip 提取。
        // v0.3.095：路线规划当前位置不再显示固定“我的位置”，自动定位与地图选点“使用当前位置”
        //   均经高德逆地理编码显示具体地址，失败才降级为“当前位置 纬度,经度”。
        // v0.3.096：工具页新增「喵喵机打印」（Paperang_P1S，蓝牙串口 + Protocol_02），本版为最小验证：
        //   连接并查询设备信息 + 打印自带测试图，协议尚未在真机上验证。
        // v0.3.097：喵喵机打印诊断版：真机串口已能连上，但注册帧无应答。改为先发 A5 协议探测帧再决定协议，
        //   两种协议都支持打印；注册帧最多重试 3 次；新增「③ 不注册直接打印」用于判断注册帧是否必需。
        // v0.3.098：修正喵喵机帧校验的初值（官方为 0xCA896ADE，此前误用普通 CRC32）。这是真机零应答的根因。
        // v0.3.099：喵喵机打印出纸过长修正：测试图由 280 行压缩到 240 行，结束走纸改为官方做法
        //   （A5 协议参数 0、02 协议 262 行，此前误写 280 行）；修正单包上限的读取（4096）。
        // v0.3.100：喵喵机打印改为正式页：相册选图、所见即所打的黑白预览、打印；自动裁掉上下空白行；
        //   保留「打印测试页」用于回归（`PaperangSession.printTestPage`）。
        // v0.3.103：喵喵机打印编辑器补齐「点纸张选中块」交互（真正根因）：① 纸张预览加点击命中
        //   （y 坐标反查块 → 选中高亮）；② 进入编辑器自动选中第一块；③ 文字块工具条补「文字」入口
        //   （打开输入框改内容）；④ 清单/边框/文字内容均可修改、A+/加粗/对齐/排序/删除即时生效刷新预览。
        // v0.3.104：喵喵机打印：① 点纸张选块的位置换算改用实际像素（原先按 244 像素算，只有碰巧才选得中）；
        //   ② 打印数据改为开头连发约 3 厘米、之后按打印机速度匀速发送，并显示「已发送 x/y 包」，
        //   超过预计时间自动中断并提示（原先一口气全写，内容稍长打印机只打出一部分且进度不结束）；
        //   ③ 保存草稿/模板/记录改到后台线程写盘。
        // v0.3.105：喵喵机编辑器重写（方案 docs/dev/paperang-editor-v4-design.md）。根因：内容块字段可变，
        //   「原地改字段再赋一份副本」被界面判定为没有变化而不刷新，所以改字号/加粗/对齐看不到效果。
        //   现改为：① 内容块与文档全部只读，所有修改经 PaperangEditor 的事件生成新文档；② 纸张上每块内容
        //   是独立元素，点哪块选哪块；③ 底部面板随选中内容变化，文字与样式同屏、改完即显示，不再弹窗；
        //   ④ 清单每项有勾选框；⑤ 新增撤销/重做、复制；⑥ 本机存储格式不变，旧模板、草稿、记录照常读取。
        // v0.3.108：对接 PC 端喵喵打印机工具的命令通道，新增 paperang_connect / paperang_print 两条命令
        //   （PC 排版渲染 1bpp 位图 → 安卓服务器下发 → 手机蓝牙 SPP 打印），服务端命令目录同步新增 paperang 类别。
        // v0.3.109：喵喵机连接保持不住修复。现象：连接后停留再打印报 Broken pipe、绿灯闪烁（官方 App 绿灯常亮）。
        //   根因：打印机 SPP 空闲超时自动断开，而 UI「已连接」状态不随底层断开更新，打印直接写已断 socket。
        //   修复：① PaperangSession 增加 onDisconnect 回调；② PaperangUi 增加保活定时器（默认 10s 发查询）+
        //   断开回调复位 + resetIfBroken()；③ PaperangPage 打印前 resetIfBroken()，已断则自动重连。
        // v0.3.110：修复两处 v0.3.105 编辑器重写埋下的回归。① DisposableEffect { ui.enter(); onDispose { ui.shutdown() } }
        //   整段丢失，导致自动连接/保活/电量刷新/退出释放资源全部失效（保活实际没跑、退出不断开蓝牙）；
        //   ② goHome() 漏了 sheet=null，打印完成自动回首页时进度弹窗不关闭、printed 被重置回 false、printStep 未复位，
        //   导致进度页卡在「走纸」不结束。恢复 DisposableEffect，并给 goHome 补 sheet=null 与 printStep/printDetail 复位。
        // v0.3.111：喵喵机对接 PC 端「常驻会话」升级（对接文档 v2）。原 paperang_connect/print 两条 connect-per-command
        //   命令改为 paperang_open/status/print/close 四条：新建 PaperangSessionManager 跨命令持有常驻会话 + 每 10 秒保活
        //   （queryBattery 打断打印机空闲超时）+ onDisconnect 断连复位；print 复用会话、断连自动重连、打印后不 close。
        // v0.3.112：修复 PC 端电量恒显示 3%。A5 电量应答参数域为 结果码(1)+长度(2B 小端)+值(2B 小端 1000)，
        //   旧代码错把最后一个字节 0x03 当电量；按官方 Protocol_A5.parse 改为小端取值后除以 10，并跳过异步状态帧。
        // v0.3.113：工具页新增「🎬 视频播放」内置播放器（单 APK，无需安装独立应用）：借鉴 MyPurePlayer
        //   的浅色玻璃界面、播放状态机与交互，四标签页（本地/网络/播放/更多）+ 手势播放页 + 队列/历史/设置；
        //   新增导出 PlayerActivity 承接系统 ACTION_VIEW 视频请求，用户选「始终」即可作为默认播放器。
        // v0.3.114：播放器新增屏幕方向设置（自动随视频/跟随系统/竖屏/横屏，设置页与播放页更多面板均可切换）；
        //   系统导航栏改为跟随底部控制栏同步显隐，恢复手势返回在控制栏隐藏时仍可用；退出播放页恢复系统栏。
        // v0.3.116：工具页新增「📻 收音机」：按定档原型原生实现（内置 1643 台在线电台、双旋钮调台/音量、
        //   30 柱音波、四频段/流源切换、地区类别筛选/搜索/分页、三标签/收藏/最近/随机听/睡眠定时、
        //   多源回退与自动换台、起播看门狗与源健康缓存、暂停超时回直播点）。
        // v0.3.117：收音机全量优化（按 docs/research/收音机工具全量优化实施设计.md SSOT）：
        //   MediaSessionService 后台播放与通知栏/锁屏/耳机/蓝牙控制、通知权限与通知点击跳转、
        //   音频焦点与视频/监控/蓝牙媒体键互斥、睡眠定时服务化与持久化、源健康持久化/测速排序/
        //   下一台预探测/断网重连、响度统一与 ICY 曲名、远程目录更新（服务端接口+客户端校验）、
        //   自定义电台 CRUD、M3U/PLS 导入导出、拼音搜索与历史、动画省电/LazyColumn/管理面板。
        // v0.3.118：修复收音机响度统一开启后“滴滴滴”杂音——LoudnessProcessor 正确处理输入缓冲消费，
        //   改为慢速 AGC + 跨缓冲限幅 + 缓冲内逐样本线性增益过渡，并旁路奇数长度缓冲。
        // v0.3.119：收音机后台/打断优化——任务划掉不再停播（保持通知与播放）；按电台记忆上次成功
        //   流源并自动回写界面/持久化；音频打断状态机（其它 App 停声约 1.4 秒后自动恢复、短暂停续播、
        //   超 30 秒回直播点、手动暂停/停止取消、通话中不抢焦点）；修复服务 onStartCommand 刷新回环
        //   与网络监听注册误报。
        // v0.3.120：工具页新增「🎮 游戏」→ 原生 Compose 九宫格游戏中心（3×3，首个内置五子棋，其余 8 项敬请期待）；
        //   原生五子棋全套实现（15 路无禁手连五胜、Canvas 棋盘与落子动画、执黑/执白、悔棋/认输/新局/设置、
        //   计时/战绩/音效持久化）；AI 全量优化（9 格窗口完整棋形查表 + 增量评估 + 候选排序 + 必赢/必防/
        //   活四双四前置 + Alpha-Beta 迭代加深 + 置换表 + 杀手/历史启发 + 威胁延伸 + 时间预算 + VCF/VCT +
        //   开局库 + 三档难度与拟人扰动）；AI 后台单线程计算 + 代次令牌防过期落子。
        // v0.3.121：游戏体验优化——落子/胜利/失败音效默认最大音量；新增游戏屏幕方向设置
        //   （跟随系统 / 竖屏 / 横屏），五子棋新增横屏布局（左棋盘 + 右侧信息与操作栏）。
        // v0.3.122：音效与方向细调——使用 SoundPool 播放独立内置音效（落子/点击/胜利/失败/
        //   和棋/认输各自不同旋律，默认满音量）；屏幕方向仅对当前五子棋页有效（不持久化），
        //   退出五子棋立即恢复原方向，重新进入恢复跟随系统。
        // v0.3.123：工具页新增「🎧 白噪音」→ 原生「声境 · 白噪音混音台」：16 种离线预渲染
        //   12 秒无缝循环采样（每种 3 变体，共 48 个 WAV，随机起点 + 循环随机换段抗重复）+ AudioTrack
        //   多轨混音引擎（16 路独立音量/等功率声像、平滑过渡、tanh 软限幅、RMS 电平回调）+ 声场光球
        //   拖拽（越近中心越响、左右决定声道）+ 4 预设场景/自定义场景（最多 12）/随机组合/漂移光球/
        //   定时关闭（15/30/45/60/90，安眠自动 45 分钟、到期前 5 秒渐隐）/总音量静音/分享摘要 +
        //   mediaPlayback 前台服务与通知栏控制 + 音频焦点与收音机/视频互斥 + 本地持久化。
        // v0.3.124：白噪音音源推倒重做——放弃手写离线 16kHz 单声道采样，按找Tab 声境真实 Web Audio
        //   合成算法逐声音移植原生实时合成（48kHz 立体声 AudioTrack）：6 秒立体声白/粉/棕噪声库，
        //   15 种实时合成声音（噪声层+随机 LFO 游走+泊松事件+双二阶滤波+等功率/立体声声像）+
        //   1 种溪流 64 秒 PCM 循环采样；按声音元数据 wet 建共享湿声总线（立体声混响）+ 主输出
        //   -9dB/10:1 软拐点压缩器；通道增益恢复为参考公式（声场增益×响度系数，去掉额外 0.28 衰减），
        //   暂停主音量快速淡出；移除 48 个旧 WAV 资产与 Python 生成脚本，APK 反而减小约 5MB。
        // v0.3.125：白噪音页交互补充——① 顶栏新增「■ 停止」按钮（播放中或设有定时时显示），
        //   点击一次停止播放并取消定时（不再只能从通知栏停止）；② 声场光球支持长按（带震动反馈）
        //   弹出移除确认弹窗，确认后移除该声音（播放中约 0.15 秒淡出），不再只能从底部声音库点击取消。
        // v0.3.126：白噪音资源清理加固——停止或未播放退出页面时释放 AudioTrack 线程、合成器轨道、
        //   6 秒噪声库、混响器、溪流 12MB PCM 采样与定时/流派生协程（含在途预热/加载完成后的丢弃保护），
        //   服务 onDestroy 补齐 stopForeground 移除通知；docs/INDEX.md 新增「工具页资源占用与清理规范」。
        // v0.3.127：白噪音音频通知与焦点退避/自动恢复对齐收音机——① 通知改为平台 MediaSession +
        //   Notification.MediaStyle（绑定 Session Token，系统识别为媒体/音频通知，进入媒体控制区与锁屏，
        //   支持系统媒体/耳机播放暂停停止命令）；② 焦点丢失/短暂丢失不再永久暂停：让出焦点并暂停引擎
        //   （保留前台服务与「已暂停」媒体通知），启动与收音机一致的干扰结束监听（每 700ms 检查系统音频
        //   模式与 isMusicActive，安静约 1.4 秒后重新申请焦点自动恢复，失败每 3 秒重试）；③ duck 仅压低
        //   主音量到 20% 并在焦点恢复后还原；④ 打断等待期间离开页面保留等待资源，用户停止/暂停才彻底释放。
        // v0.3.128：修复媒体通知只有暂停/播放没有停止——在 MediaSession 的 PlaybackState 注册「停止」
        //   CustomAction（icons ic_radio_stop）并处理 onCustomAction，让 Android 13+ 系统媒体控制卡片
        //   也显示停止按钮；MediaStyle 紧凑动作保持不变（0=暂停/播放，1=停止）。
        // v0.3.129：白噪音通知全面改用与收音机相同的 Media3 MediaSessionService 路线——
        //   ① 新增 WhiteNoiseMediaPlayer(SimpleBasePlayer) 把播放/暂停/元数据适配给 Media3，
        //     WhiteNoiseNotificationProvider 复用 Media3 媒体通知，自定义布局仅提供「■ 停止」按钮
        //     （不再出现系统默认后退/前进占位，播放/暂停按钮由 Media3 标准动作生成并真正切换暂停/播放）；
        //   ② 暂停语义修正：通知/页面暂停仅暂停引擎与漂移、归还焦点，保留「已暂停」媒体通知与暂停态，
        //     再点播放即恢复；通知「■ 停止」/页面停止/定时到点/划掉任务才彻底停止并释放全部资源；
        //   ③ WhiteNoiseState 增加 sessionActive 标记，暂停保留会话时页面顶栏仍可点停止；
        //     视频抢占/离开页面未播放时停止服务并释放。
        // v0.3.130：强制媒体通知显示停止按钮——WhiteNoiseNotificationProvider 覆写 getMediaButtons
        //   （只保留播放/暂停 + 强制补入「■ 停止」自定义按钮）与 addNotificationActions
        //   （紧凑视图索引同时包含播放/暂停与停止，折叠/系统媒体卡片也显示停止）；
        //   AndroidManifest 为 WhiteNoiseService 增加 androidx.media3.session.MediaSessionService
        //   intent-filter 并 export，与收音机服务声明完全对齐。
        // v0.3.131：对照一加 ColorOS 上收音机同款媒体卡片（标准三键 + 两个自定义动作）修复——
        //   白噪音媒体通知自定义布局改为「定时 + 停止」两个按钮，onConnect 同时注册两条自定义会话命令，
        //   通知按钮过滤/紧凑视图保留 播放暂停 + 定时 + 停止；ColorOS 媒体卡片按
        //   「系统标准三键 + PlaybackState 自定义动作」渲染，两个自定义动作齐全后停止按钮将与收音机同样显示；
        //   定时按钮可快速开启/取消 45 分钟睡眠定时（状态变化同步刷新通知图标与文案）。
        // v0.3.132：工具页新增「🧮 计算器」简易计算器——
        //   ① 新增 my.bridge.com.calculator 包：CalculatorEngine(BigDecimal 精确十进制 + 递归下降解析，
        //     支持四则/括号/一元负号/隐式乘法，除零、括号不匹配等中文错误提示)、CalculatorInput(纯函数按键输入：
        //     实时预览、连按运算符替换、前导零与小数点约束、等号后数字开新算式/运算符沿用结果继续算)、
        //     CalculatorPrefs(SharedPreferences JSON 历史最多 200 条 + 算式草稿)、CalculatorPage；
        //   ② 浅色纸感界面：顶部返回/标题/历史入口；算式与结果上下分开显示（长按结果复制）；
        //     键盘上方常驻「纸带历史」最近记录可滚动点击复用结果；底部 4×5 键盘（AC ( ) ÷ / 数字 / ⌫ =）；
        //   ③ 右上角「历史」进入全屏按日期分组历史页（今天/昨天/月日/年月日，单条删除、清空确认、点击复用结果）；
        //   ④ ToolsPage「计算器」宫格接入，MainScreen 挂载全屏覆盖层并隐藏底部工具栏；退出自动保存草稿与历史。
        // 版本号规则切换（自本版起）：versionName 采用「大版本.功能号两位.功能内流水三位」=
        //   0.04.001（功能号 04=计算器，流水 001；后续同功能 0.04.002…，新功能切到 0.05.001）；
        //   versionCode 按公式 大版本*100_000_000 + 功能号*1_000_000 + 流水号 = 4_000_001，
        //   严格大于旧 3132 且各功能块互不重叠（详见 docs/dev/release-pipeline.md 版本号规则）。
        // v0.04.002：计算器体验优化——① 工具页计算器图标由算盘 emoji 改为蓝色圆角底 + 白色
        //   「+ − × ÷」四则符号矢量图标（res/drawable/ic_calculator.xml）；② 修复按等号后纸带历史
        //   不立即刷新（原 LazyColumn 增删首项时按 key 保持滚动锚点导致新记录被顶到视口外，改为
        //   非惰性 Column 自适应渲染并每次从当前状态构造输入快照）；③ 纸带行数可由用户设置
        //   （1~10 行，默认 2 行，持久化到 CalculatorPrefs），纸带卡片填满结果区与键盘间全部空间、
        //   键盘紧挨其下；按设置行数显示完最新纸带历史后，剩余高度自动显示更早的「计算过程」行
        //   （能放几轮显示几轮，无序号）；④ 同步更新 docs/guides/计算器.md 与 docs/INDEX.md。
        // v0.04.003：计算器图标与界面按 HTML 原型定稿——
        //   ① 工具页计算器图标替换为用户提供的 200×200 PNG（res/drawable-nodpi/ic_calculator.png，
        //     蓝紫描边 + 白底黄角 + 加减乘除符号，移除原蓝色矢量 ic_calculator.xml）；
        //   ② 计算过程从纸带卡片迁到上方计算区最顶部：去掉「计算过程」小标题，字体样式与下方实时计算
        //     一致（22sp 墨色算式 + 34sp 蓝色半粗体结果，右对齐），按可用高度每轮最少 66dp 尽可能多显示
        //     并等分填满，最新一轮紧邻当前算式，之间绘制浅色虚线分割（仅存在过程时显示）；
        //   ③ 纸带卡片只显示用户设置行数（1~10，默认 2）的最新历史、高度随行数自适应并紧贴键盘上方；
        //     「行数 N」改为蓝色胶囊按钮；键盘边距与间距对齐原型；
        //   ④ 当前算式 22sp 墨色（空算式显示浅色占位 0）、结果 34sp 蓝色半粗体，错误提示 18sp 红色；
        //   ⑤ 同步更新 docs/guides/计算器.md 与 docs/INDEX.md。
        // v0.04.004：计算器去除重复的纸带历史卡片——原「纸带历史」与上方计算过程内容完全重复，
        //   ① 删除 PaperTapeCard/PaperTapeRow 与「行数 N」设置弹窗，释放的高度全部并入计算区，
        //     计算过程按可用高度自动显示更多轮（仍保持每轮最少 66dp、能显示几轮显示几轮、等分填满）；
        //   ② 移除 CalculatorPrefs 的 paper_tape_rows 配置项（旧值遗留在本机不影响使用）；
        //   ③ 完整历史仍由顶栏右上角「历史」进入（日期分组、单条删除、清空、点击复用）；
        //   ④ 同步更新 docs/guides/计算器.md 与 docs/INDEX.md。
        // v0.05.001：新功能「秒表」（功能号 05=秒表）——
        //   ① 新增 my.bridge.com.stopwatch：StopwatchModels（计时状态 + 时分秒/百分秒格式化）、
        //     StopwatchPrefs（SharedPreferences + JSON 持久化运行状态/累计时长/开始时间戳/计次记录）、
        //     StopwatchUiState、StopwatchPage；基于墙钟时间戳计算，退出页面或进程重建后按真实时间续计，
        //     不启动后台服务、不常驻通知；
        //   ② 界面按定稿 HTML 原型实现：圆形模拟表盘（60 个秒刻度与 5~60 数字、30 分钟子表盘、
        //     蓝色平滑秒针）、表盘内数字读数（不足 1 小时 MM:SS.cc，满 1 小时 HH:MM:SS.cc）、
        //     状态圆点与「本圈」实时用时、76dp 高双大按钮（计次/归零、开始/暂停/继续）、
        //     计次记录卡片（最新在前、最快/最慢标签、次数与平均用时）；
        //   ③ 工具页「秒表」宫格改用 res/drawable-nodpi/ic_stopwatch.png 图标并接入秒表页，
        //     MainScreen 挂载全屏覆盖层并隐藏底部工具栏；
        //   ④ 新增 docs/guides/秒表.md 并登记 docs/INDEX.md。
        // v0.06.001 + v0.07.001：新功能「指南针」与「尺子」（功能号 06=指南针、07=尺子，两功能本次一并实现，
        //   发布版本取最新功能号 0.07.001，向上覆盖 0.06 指南针能力）——
        //   ① 新增 my.bridge.com.compass：指南针页（方向传感器优先 TYPE_ROTATION_VECTOR 否则加速度计+磁力计，
        //     复用 LocationHelper 定位计算磁偏角校正真北，8 字校准弹窗与低精度自动提示，重力水平气泡十字准星，
        //     页面销毁注销传感器监听）；
        //   ② 新增 my.bridge.com.ruler：双模式尺子页——屏幕尺（L 形横竖刻度、cm/inch、1 元硬币 25mm 校准弹窗
        //     与比例持久化）；摄像头测距（CameraX 实时预览 + 参照物预设横排可滑动与自定义名称/尺寸持久化、
        //     两步标定/测量、可调端点大小与十字标刻线、水平参考线、可调水平吸附范围、相机权限按需申请）；
        //   ③ ToolsPage 将已实现工具统一排前（修复记事本夹在已实现项中间的问题），指南针/尺子移到已实现区末尾
        //     并使用新增 ic_compass/ic_ruler 矢量图标；MainScreen 挂载两个全屏覆盖层并隐藏底部工具栏；
        //   ④ 新增 docs/guides/指南针.md、docs/guides/尺子.md 并登记 docs/INDEX.md。
        // v0.08.001：新功能「斗地主」（功能号 08=斗地主，严格按定稿 HTML 原型原生实现）——
        //   ① 游戏中心第 2 格开放斗地主入口（经典叫地主/抢地主 ×2/加倍/出牌完整流程）；
        //   ② 新增 my.bridge.com.game.doudizhu 包：纯 Kotlin 牌型规则引擎（单张/对子/三张/三带一/
        //     三带二/顺子/连对/飞机/飞机带单/飞机带对/四带二/四带两对/炸弹/王炸、findType/canBeat/
        //     generateMoves 与原型逐条对齐）、AI 三档难度（简单/普通/困难：叫牌强度评估、代价排序、
        //     拆炸弹惩罚、农民配合、残局顶牌/炸弹阈值）、控制器状态机、战绩/难度/音乐/未完成对局
        //     存档（SharedPreferences + Gson，键名与原型 localStorage 一致）；
        //   ③ 强制横屏（进入 SENSOR_LANDSCAPE，退出恢复原方向；竖屏兜底旋转提示），原生 Compose
        //     牌桌：木纹顶栏统计、15 档常驻记牌条、中央大字报牌动画、底牌、双 AI 木牌座位与剩余牌数、
        //     与手牌同款清晰出牌区、动态间距手牌（点击选牌/横向拖动连选/选中上浮不遮邻牌）、
        //     AI 回合可预选、规则/战绩/记牌器/设置/结算弹窗；
        //   ④ 内置 129 条音频资源（res/raw）：基础动作/牌型语音 23 条 + 按牌点精确报牌 67 条
        //     （对三/对四/三个五带一等）+ 不要三变体/AI 剩余牌提醒 6 条 + B 站语音包切分角色台词
        //     28 条 + CC0 纸牌音效 2 条 + 原创“嘣”爆炸/飞机引擎 2 条 + B 站 BGM 1 条，
        //     SoundPool 播放短音效 + MediaPlayer 循环 BGM（音量 0.3，设置可开关持久化）。
        // v0.08.002：斗地主体验修正——
        //   ① 游戏中心斗地主图标由 emoji 改为专用图标 res/drawable-nodpi/ic_doudizhu.png
        //     （深绿金边牌背 + 奶油牌面 + 金色皇冠 + 红色“斗”字），GameHubItem 支持 iconRes；
        //   ② 强制横屏升级：点击游戏中心斗地主卡片即提前锁定固定横屏（SCREEN_ORIENTATION_LANDSCAPE，
        //     不依赖系统自动旋转开关），页面再兜底锁定、退出恢复原方向；移除“请将手机横屏使用”
        //     提示遮罩，横屏切换瞬间仅显示“正在进入牌桌…”过渡加载。
        // v0.09.001：新功能「门锁配置」（功能号 09=门锁配置，对接 espS3_220unlock 手机 APP 配置从服务器需求）——
        //   ① 新增 my.bridge.com.lockconfig 包：LockConfigSchema（与 PC 端 config_store.py 1:1 的 24 项
        //     字段默认值/范围/跨字段约束/蓝牙钥匙校验与中文错误文案、差量 settings 保存）、LockConfigStore
        //     （SharedPreferences JSON：设备→覆盖配置、Web 地址选择、最近刷新状态、服务意愿）、
        //     LockConfigServer（0.0.0.0:15167 本地 HTTP 从服务器：/api/config?device_id=、/health、/favicon.ico，
        //     状态码与 JSON 与 PC 主服务器一致）、LockConfigServerService（specialUse 前台服务，通知 ID 2104，
        //     START_STICKY 自愈 + 通知栏停止 + partial WakeLock）、LockConfigServerController（状态机）、
        //     LockConfigWebClient（OkHttp 手动刷新，10 秒超时，200 整份覆盖 / 404 与失败保留本地）；
        //   ② LockConfigPage 原生 Compose 后台：本地服务器状态卡（启停/端口/本机地址）、设备管理
        //     （添加/切换/重命名/删除本地设备）、Web 地址下拉（3 项固定，默认 039039.xyz:15167）、
        //     刷新按钮与最近刷新状态、四组 24 项配置表单（含蓝牙钥匙编辑器）、校验错误中文列表与保存到本地；
        //   ③ 工具页「🔐 门锁配置」宫格接入（已实现区末尾），MainScreen 挂载全屏覆盖层并隐藏底部工具栏；
        //   ④ 新增 docs/guides/门锁配置.md 并登记 docs/INDEX.md，崩溃台账 §3.1 登记新调用点。
        // v0.09.002：门锁配置刷新改为「刷新全部设备 + 自动发现新设备」——
        //   ① LockConfigWebClient 新增 fetchDeviceList（GET /api/admin/devices 解析 Web 已配置设备列表）；
        //   ② 页面刷新先拉 Web 设备列表（新增设备自动加入本地），再逐个请求 /api/config 整份覆盖本地；
        //      本地已有但 Web 未配置的设备保留原配置并计入「Web 未配置」；列表接口失败时回退为仅刷新本地设备；
        //   ③ 刷新按钮无设备时也可点击（用于首次发现 Web 设备），按钮与说明文案同步更新，刷新结果为汇总统计。
        // v0.09.003：对接新需求——手机中转拉取回报 + 本地板子拉取记录（对应需求文档第 5.1 节接口 3 与第 6.6 节）——
        //   ① 新增 LockConfigPullLog（SharedPreferences JSON 保存板子拉取记录：时间/设备 ID/板子来源 IP/
        //      状态码 200·404·400/是否找到/覆盖项数，每设备最多 100 条、总上限 500 条滚动截断，最新在前）；
        //   ② LockConfigServer 每次处理 GET /api/config 在返回响应后写入本地拉取记录（含 400 非法设备 ID），
        //      并异步 POST /api/report/pull 到当前选中 Web 主服务器（5 秒超时，失败只记日志，不阻塞板子响应）；
        //   ③ LockConfigWebClient 新增 reportPullAsync（独立 5 秒超时 OkHttp 异步 enqueue）；
        //   ④ 页面新增「板子拉取记录」卡：展示当前设备最近记录（时间/板子 IP/结果/覆盖项数）、刷新记录与
        //      清空本地记录（带确认），每秒自动刷新；服务状态卡新增「最近拉取：时间 / 板子 IP / 200 或 404」。
        // v0.10.001：新功能「配置从服务器」多方案适配（新增三轮车方案 espAutoUnlock，收编原门锁配置）——
        //   ① lockconfig 模块抽象 LockConfigProfile（DOOR 门锁 / TRICYCLE 三轮车）与 LockConfigSpec 字段模式：
        //      DoorConfigSchema 原样迁移 24 项门锁逻辑（升级零迁移），TricycleConfigSchema 按 espAutoUnlock
        //      config_store.py 1:1 移植 14 项小写字段（3 组、keys 最多 10 把、名称必填禁空格、UUID 精确 32 位、
        //      名称/MAC/UUID 去重、scan_mode 快中慢、night_start/end HH:MM、三条跨字段约束与逐字中文错误文案）；
        //   ② 存储/拉取记录按方案隔离（门锁沿用旧 prefs，三轮车独立 prefs）；三轮车首次进入预置
        //      jinpengsanlunche 为未保存状态（本地服务器返回 404），保存或刷新成功后才对外返回 200，
        //      并显示空 keys 清空风险黄色警告，避免误清空板端钥匙；
        //   ③ 本地服务/前台服务/控制器支持方案热切换（单端口单实例，ACTION_SWITCH 重启并按方案更新通知标题、
        //      /health 返回 espS3-remote-config 或 espAutoUnlock-remote-config、拉取记录与上报按方案隔离）；
        //   ④ 页面改为单入口（工具页「配置从服务器」）+ 顶部方案切换，表单按方案的字段描述通用渲染
        //      （新增枚举快/中/慢选项行、HH:MM 时间输入、两套钥匙占位提示与数量上限）。
        // v0.10.002：修复配置从服务器通知残留与方案状态区分问题——
        //   ① 前台服务移除通知：onCreate 不再无条件挂前台，改为 onStartCommand 按动作处理；
        //      ACTION_STOP 不补挂通知并直接 shutdown；shutdown/onDestroy/启动失败与 promote 失败路径统一执行
        //      stopForeground(STOP_FOREGROUND_REMOVE) + NotificationManager.cancel(2104) 彻底移除通知；
        //      runServer 刷新通知前校验代次与运行态，避免停止后通知被异步 resurrect；
        //   ② 方案状态区分：页面切换方案不再静默重启本地服务（本地服务保持原方案运行，activeProfile 仅记录页面方案）；
        //      服务状态卡明确显示当前对外服务方案、/health 服务名、端口被其他方案占用提示；
        //      运行本方案时按钮为「停止X本地服务」，占用时提供「切换为X并启动（先停止Y）」与「仅停止Y服务」，
        //      未运行时为「启动X本地服务」；「最近拉取」「板子拉取记录」「清空确认」均标明所属方案；
        //      Controller.start 检测运行方案与当前激活方案不一致时下发热切换 ACTION_SWITCH。
        // v0.10.003：继续修复配置从服务器停止后通知栏残留——
        //   ① 通知 ID 从 2104 改为 2106，修正与 JikongProximityService（2104）的通知 ID 冲突；
        //   ② 通知刷新改走 startForeground(2106, ...) 保持通知归属前台服务（失败退回 notify），
        //      避免部分 ROM 下 notify() 更新后 stopForeground 无法移除；
        //   ③ removeForegroundNotification 增加 NotificationManagerCompat.cancel、notifLock 互斥与
        //      notificationAllowed 标志，并在 400ms 后延迟兜底再 cancel 一次，防止在途刷新或 ROM 延迟把通知贴回。
        // v0.10.004：门锁方案对齐 espS3_220unlock 新版 Web 后台的蓝牙钥匙优化——
        //   ① 新增门锁蓝牙钥匙独立管理窗口（增删改查）：列表（名称/MAC/UUID/rssi_on/rssi_off/编辑/删除）
        //      + 表单（添加/编辑/清空表单/自动下一UUID）+ 应用到表单，最多 12 把，文案与 Web 后台对齐；
        //   ② 蓝牙输入格式化：MAC 支持任意穿插冒号/空白的 12 位十六进制，自动去冒号、转大写并每两位分组为
        //      AA:BB:CC:DD:EE:FF；UUID 自动去空白/去连字符/转小写并保留末尾单个 *；名称去首尾空白；
        //      提交候选前（draftToCandidateJson）与 Web collectSettings 的 normalizeKeysArray 一致自动规范化；
        //   ③ 自动下一UUID：扫描当前列表中以 627269646765000000000000000000 开头的 32 位 UUID，取最大后缀 +1，
        //      后缀 01~99 两位补零，超过 99 提示无法生成；三轮车方案保持原有内联钥匙编辑器不变。
        // v0.10.005：三轮车方案同步对齐蓝牙钥匙优化（三项目保持最新，espAutoUnlock 后续更新对接）——
        //   ① LockConfigSpec 新增 keyManagerRuleSummary 与 validateKeyInput（按方案校验并规范化单把钥匙），
        //      管理窗口改为通用 KeyManagerDialog（门锁/三轮车共用，占位提示/规则提示由方案提供）；
        //   ② 三轮车启用独立管理窗口（useKeyManagerDialog=true，最多 10 把，不显示自动下一 UUID）：
        //      名称必填且不能含空格、MAC 与 UUID 不能同时为空、UUID 32 位十六进制自动去连字符转小写、无 * 通配、
        //      名称/MAC/UUID 列表内不允许重复、可选 rssi 阈值校验；MAC 支持无冒号输入自动转大写分组；
        //   ③ 三轮车 draftToCandidateJson 提交前同样自动规范化 MAC/UUID/名称，与门锁及 Web normalizeKeysArray 对齐。
        // v0.10.006：对齐 espAutoUnlock 2026-12-30 出厂默认值调整（协议、字段名、校验规则均不变）——
        //   三轮车方案 factoryDefaults()：rssi_on -60→-80、rssi_off -75→-90、log_level 2→0；
        //   跨字段约束 rssi_on > rssi_off 仍成立（-80 > -90）；validateSettings/diffFromDefaults/displayDraft
        //   自动使用 factoryDefaults()，不改这三项时保存的覆盖项 JSON 不含这三项；门锁方案不受影响。
        // v0.10.007：多项目平台标识 platform 对接（espS3_220unlock/docs/12_多项目平台标识对接说明.md）——
        //   ① LockConfigProfile 新增 platform（DOOR=espS3_220unlock / TRICYCLE=espAutoUnlock）；
        //   ② LockConfigWebClient 新增 extractPlatform（优先 JSON platform，缺失用 X-Platform 头兜底）：
        //      fetchDeviceList 与 fetch 在解析业务数据前严格校验，404/400 等错误响应也先校验；
        //      不匹配或缺失返回 PlatformMismatch（DeviceListOutcome/RefreshOutcome 新增分支）；
        //   ③ LockConfigPageState.refresh 改为两阶段：先拉取并校验全部设备平台标识，任一不匹配立即中止整次刷新
        //      且不写入任何本地数据（含设备列表/配置），设置 platformMismatchMessage 弹窗；
        //      最近刷新结果记录「平台不匹配，本次刷新已取消（本地配置未修改）」；
        //   ④ LockConfigServer 所有 JSON 响应统一注入 platform 字段并写 X-Platform 响应头；
        //   ⑤ LockConfigPage 新增平台不匹配 AlertDialog（区分缺失标识与其它项目服务器文案）。
        // v0.11.001：新增第三方案 BLE_LOCK（esp32BleUnlockAdapter 蓝牙门锁，11 项小写字段、3 组）——
        //   ① LockConfigProfile 新增 BLE_LOCK（_blelock / 蓝牙门锁配置 / esp32BleUnlockAdapter-remote-config /
        //      platform=esp32BleUnlockAdapter / 预置未保存默认设备 ruhumen302）；
        //   ② 新增 LockConfigBleLockSchema：与项目 config_store.py 1:1（5 把默认钥匙、rssi_on=-80/rssi_off=-90、
        //      hit_frames=1/far_frames=3/far_hold_s=8/loss_timeout_s=15、scan_mode=快/scan_cycle_ms=2000、
        //      lock_delay_s=5/remote_auto_lock_s=30）；keys 最多 10 把且至少 1 把、名称必填禁空白≤32、
        //      MAC 支持冒号/短横线/空格自动规范化、UUID 8~32 位十六进制允许末尾单个 *、名称/MAC/UUID 去重、
        //      单钥匙生效阈值与全局阈值交叉校验 on > off 与逐字中文错误文案；
        //   ③ 钥匙管理窗口泛化支持 minKeys（蓝牙门锁删除至最后 1 把时拒绝并提示）、
        //      validateKeyInput 增加当前全局 rssi 阈值参数用于生效阈值交叉校验；自动下一 UUID 前缀启用；
        //   ④ Store pending 逻辑推广为 defaultDeviceId != null；平台不匹配文案新增 esp32BleUnlockAdapter（蓝牙门锁）。
        // v0.11.002：蓝牙门锁方案对齐 esp32BleUnlockAdapter 2026-12-30 需求更新——
        //   ① 字段由 11 项增至 13 项，新增 open_ms（电机开锁正转通电时长，默认 1000，200~3000）与
        //      close_ms（电机上锁反转通电时长，默认 1000，200~3000），顺序与 project config_store.EDITABLE_FIELDS 一致；
        //   ② 新增重要参数警告交互：LockConfigSpec.criticalFieldWarnings 声明关键字段警告文案（门锁/三轮车为空）；
        //      蓝牙门锁页面 open_ms/close_ms 默认锁定展示，点击弹「重要参数警告」AlertDialog，确认后才切换为可编辑输入框，
        //      取消则不改动草稿保持原值；警告说明过短不到位/过长堵转发热风险、默认 1000ms/范围 200~3000ms、保存后重新上电生效；
        //   ③ validateSettings/INT_RANGES/FIELD_LABELS/factoryDefaults/diffFromDefaults 同步新增两字段（中文错误文案对齐）。
        versionCode = 11000002
        versionName = "0.11.002"

        // 实时公交（v0.3.091）：高德 Key 默认内置，同时支持运行期在「实时公交 → 我的」覆盖。
        // Android 平台 Key 用于 3dmap 地图/搜索/定位 SDK（绑定包名 my.bridge.com + 调试签名 SHA-1）；
        // Web 服务 Key 用于 restapi.amap.com（逆地理/周边检索/输入提示/公交算路兜底）。
        manifestPlaceholders["AMAP_ANDROID_KEY"] = "c4bca683ad9d66efd74cc9b3ae2485eb"
        buildConfigField("String", "AMAP_ANDROID_KEY", "\"c4bca683ad9d66efd74cc9b3ae2485eb\"")
        buildConfigField("String", "AMAP_WEB_KEY", "\"173183ffcef8212ba55b26c0222826fa\"")

        // VNT 组网（v0.2.131，2.x）：服务端已升级到 VNT 2.0，客户端随升官方 v2.0.12。
        // 官方 v2.0.12 提供 3 套 ABI 的 libvnt_jni.so（arm64-v8a / armeabi-v7a / x86_64），
        // 全量纳入，避免「装上了但组网加载不到 native 库」的假成功。
        ndk {
            abiFilters += "arm64-v8a"
            abiFilters += "armeabi-v7a"
            abiFilters += "x86_64"
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        // AGP 已内置名为 "debug" 的 signingConfig，用 getByName 覆盖其 keystore，
        // 指向入库的固定 keystore，保证本机与 CI 签名一致（不能用 create 重复建）。
        getByName("debug") {
            if (keystoreFile.exists()) {
                storeFile = keystoreFile
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // SSH 服务器（v0.2.34）：MINA SSHD 大量使用 java.nio.file.*（API 26+ 才有），
        // core library desugaring（desugar_jdk_libs 2.x 含 NIO）使其在 minSdk 24 可用。
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // SSH 服务器：sshd jar 内带 META-INF/DEPENDENCIES 等引发打包冲突（社区实锤
    // 「3 files found with path 'META-INF/DEPENDENCIES'」），显式排除。
    packaging {
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/ASL2.0",
            )
        }
    }
}

dependencies {
    // ---- core 模块 ----
    implementation(project(":core:core-common"))
    implementation(project(":core:core-model"))
    implementation(project(":core:core-network"))
    implementation(project(":core:core-storage"))
    implementation(project(":core:core-ui"))
    implementation(project(":core:core-keepalive"))

    // ---- AndroidX / Compose ----
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)

    // ---- Hilt ----
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)

    // ---- 日志 ----
    implementation(libs.timber)

    // ---- 监控（NVR 集成 v0.2.140）：Media3 ExoPlayer 播放 fMP4 音视频流 / MP4 点播 ----
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.session)
    implementation(libs.media3.ui)
    // ---- 聚合监控（独立页）：千里眼/大华等 relay RTSP + 和家亲 HTTP TS 实时流播放 ----
    implementation(libs.media3.exoplayer.rtsp)
    implementation(libs.media3.datasource.okhttp)

    // ---- 后台周期任务（位置兜底上报 WorkManager）----
    implementation(libs.androidx.work.runtime)

    // ---- 上报配置持久化（ReportPrefs 直用 DataStore；此前只在 core-storage 内用）----
    implementation(libs.datastore.preferences)

    // ---- 网络（NetworkModule 装配 Retrofit/Gson） ----
    implementation(libs.okhttp)
    implementation(libs.retrofit)
    implementation(libs.retrofit.gson)
    implementation(libs.gson)

    // ---- 相册（Immich 集成）：Coil 加载缩略图/人物头像/大图预览，ImageLoader 用 OkHttp 拦截器带 token 头 ----
    implementation(libs.coil.compose)

    // ---- 快递扫码（CameraX 采集 + ML Kit bundled 识别）----
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.mlkit.barcode.scanning)
    implementation(libs.zxing.core)

    // ---- SSH 服务器（v0.2.34）：Apache MINA SSHD 2.20.x 纯 Java 内嵌 ----
    // 传输层用 sshd-mina（默认 NIO2 的 AsynchronousSocketChannel 是 API 26+，minSdk 24 不可用）；
    // BouncyCastle 供 ed25519/部分 KEX 使用（Android 9+ 系统 BC provider 被弃用，服务启动时重装）。
    implementation(libs.sshd.core)
    implementation(libs.sshd.sftp)
    implementation(libs.sshd.scp)
    implementation(libs.sshd.mina)
    implementation(libs.bouncycastle)
    implementation(libs.slf4j.android)
    // ---- 实时公交（v0.3.091）：高德地图 + 定位 + 搜索一体化 SDK（仅 arm 原生库，x86_64 走降级）----
    implementation(libs.amap.sdk)
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.espresso.core)
}
