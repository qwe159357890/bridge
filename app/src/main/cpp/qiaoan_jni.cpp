// 乔安智联 arm64 JNI 桥接库：封装 TUTK（IOTCAPIs/AVAPIs）与 JaRTC/OVT（librtcsdk）原生 SDK。
// 参考实现：docs/乔安/01-音视频流.md、client/qiaoan/puller.py、client/qiaoan/ovt_puller.py。
#include <jni.h>
#include <android/log.h>
#include <errno.h>
#include <fcntl.h>
#include <link.h>
#include <dlfcn.h>
#include <pthread.h>
#include <signal.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <ucontext.h>
#include <unistd.h>
#include <sys/mman.h>

#define TAG "QiaoanJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

// OVT 原生诊断文件（供 CrashReporter 在下次启动时读取并上传云端，定位原生崩溃最后步骤）
static char g_ovt_diag_path[512] = {0};
static uintptr_t g_rtc_base = 0;
static uintptr_t g_rtc_size = 0;

// 追加一行原生诊断到诊断文件（每次同步 flush，原生崩溃也不丢）
static void diag_append(const char* fmt, ...) {
    if (!g_ovt_diag_path[0]) return;
    FILE* f = fopen(g_ovt_diag_path, "a");
    if (!f) return;
    va_list ap;
    va_start(ap, fmt);
    vfprintf(f, fmt, ap);
    va_end(ap);
    fputc('\n', f);
    fflush(f);
    fclose(f);
}

// 致命信号处理器：把信号/故障地址/PC/LR/关键寄存器写入诊断文件后恢复默认处理并重新触发
static volatile sig_atomic_t g_crash_handling = 0;
static void ovt_crash_handler(int sig, siginfo_t* info, void* uctx) {
    if (g_crash_handling) {
        signal(sig, SIG_DFL);
        raise(sig);
        _exit(128 + sig);
    }
    g_crash_handling = 1;
    uintptr_t pc = 0, lr = 0, sp = 0, x0 = 0, x1 = 0, x19 = 0, x20 = 0, x21 = 0, x22 = 0;
    if (uctx != nullptr) {
        ucontext_t* uc = (ucontext_t*)uctx;
        pc = (uintptr_t)uc->uc_mcontext.pc;
        sp = (uintptr_t)uc->uc_mcontext.sp;
        lr = (uintptr_t)uc->uc_mcontext.regs[30];
        x0 = (uintptr_t)uc->uc_mcontext.regs[0];
        x1 = (uintptr_t)uc->uc_mcontext.regs[1];
        x19 = (uintptr_t)uc->uc_mcontext.regs[19];
        x20 = (uintptr_t)uc->uc_mcontext.regs[20];
        x21 = (uintptr_t)uc->uc_mcontext.regs[21];
        x22 = (uintptr_t)uc->uc_mcontext.regs[22];
    }
    uintptr_t addr = info ? (uintptr_t)info->si_addr : 0;
    uint64_t pc_off = (g_rtc_base && pc >= g_rtc_base) ? (uint64_t)(pc - g_rtc_base) : 0;
    uint64_t lr_off = (g_rtc_base && lr >= g_rtc_base) ? (uint64_t)(lr - g_rtc_base) : 0;
    char buf[512];
    int n = snprintf(buf, sizeof(buf),
                     "CRASH sig=%d addr=0x%llx pc=0x%llx pc_off=0x%llx lr=0x%llx lr_off=0x%llx "
                     "sp=0x%llx x0=0x%llx x1=0x%llx x19=0x%llx x20=0x%llx x21=0x%llx x22=0x%llx base=0x%llx\n",
                     sig, (unsigned long long)addr, (unsigned long long)pc,
                     (unsigned long long)pc_off, (unsigned long long)lr,
                     (unsigned long long)lr_off, (unsigned long long)sp,
                     (unsigned long long)x0, (unsigned long long)x1,
                     (unsigned long long)x19, (unsigned long long)x20,
                     (unsigned long long)x21, (unsigned long long)x22,
                     (unsigned long long)g_rtc_base);
    if (g_ovt_diag_path[0] && n > 0) {
        int fd = open(g_ovt_diag_path, O_WRONLY | O_APPEND | O_CREAT, 0644);
        if (fd >= 0) {
            ssize_t ignored = write(fd, buf, (size_t)n);
            (void)ignored;
            close(fd);
        }
    }
    struct sigaction dfl;
    memset(&dfl, 0, sizeof(dfl));
    dfl.sa_handler = SIG_DFL;
    sigaction(sig, &dfl, nullptr);
    raise(sig);
    _exit(128 + sig);
}

// 安装致命信号处理器（SIGSEGV/SIGBUS/SIGILL/SIGABRT/SIGFPE）
static void install_crash_handler() {
    struct sigaction sa;
    memset(&sa, 0, sizeof(sa));
    sa.sa_sigaction = ovt_crash_handler;
    sa.sa_flags = SA_SIGINFO;
    sigaction(SIGSEGV, &sa, nullptr);
    sigaction(SIGBUS, &sa, nullptr);
    sigaction(SIGILL, &sa, nullptr);
    sigaction(SIGABRT, &sa, nullptr);
    sigaction(SIGFPE, &sa, nullptr);
}

static char* jstr_dup(JNIEnv* env, jstring s) {
    if (s == nullptr) return strdup("");
    const char* p = env->GetStringUTFChars(s, nullptr);
    char* r = strdup(p ? p : "");
    if (p) env->ReleaseStringUTFChars(s, p);
    return r;
}

// ======================= 一、TUTK（老款双镜头） =======================
typedef int (*fn_set_license)(const char*);
typedef int (*fn_set_region)(const char*);
typedef int (*fn_iotc_init2)(unsigned short);
typedef int (*fn_int_void)(void);
typedef int (*fn_int_int)(int);
typedef int (*fn_get_sid)(void);
typedef int (*fn_connect_uid)(const char*, int, void*);
typedef int (*fn_session_check)(int, void*);
typedef int (*fn_session_close)(int);
typedef int (*fn_av_init)(int);
typedef int (*fn_av_start_ex)(void*, void*);
typedef int (*fn_av_send_ioctrl)(int, int, const void*, int);
typedef int (*fn_av_recv_frame2)(int, char*, int, int*, int*, char*, int, int*, int*);
typedef int (*fn_av_recv_audio)(int, char*, int, char*, int, int*);
typedef int (*fn_av_send_audio)(int, const char*, int, const char*, int);
typedef int (*fn_av_serv_reset_buf)(int, int, int);
typedef void (*fn_av_stop)(int);
typedef void (*fn_av_exit)(int, int);
typedef int (*fn_av_set_buf)(int, int);

static void* h_global = nullptr;
static void* h_iotc = nullptr;
static void* h_av = nullptr;
static bool g_tutk_loaded = false;
static bool g_tutk_inited = false;

static fn_set_license p_set_license = nullptr;
static fn_set_region p_set_region = nullptr;
static fn_iotc_init2 p_iotc_init2 = nullptr;
static fn_int_void p_iotc_get_sid = nullptr;
static fn_connect_uid p_iotc_connect = nullptr;
static fn_int_int p_iotc_connect_stop = nullptr;
static fn_session_check p_iotc_check = nullptr;
static fn_int_void p_iotc_wakeup_init = nullptr;
static fn_int_int p_iotc_auto_wakeup = nullptr;
static fn_session_close p_iotc_session_close = nullptr;
static fn_int_void p_iotc_deinit = nullptr;
static fn_av_init p_av_init = nullptr;
static fn_av_start_ex p_av_start_ex = nullptr;
static fn_av_send_ioctrl p_av_send_ioctrl = nullptr;
static fn_av_recv_frame2 p_av_recv_frame2 = nullptr;
static fn_av_recv_audio p_av_recv_audio = nullptr;
static fn_av_send_audio p_av_send_audio = nullptr;
static fn_av_serv_reset_buf p_av_serv_reset_buf = nullptr;
static fn_av_stop p_av_stop = nullptr;
static fn_av_exit p_av_exit = nullptr;
static fn_av_set_buf p_av_set_buf = nullptr;

struct InConfig64 {
    int32_t size;
    int32_t iotc_session_id;
    uint8_t iotc_channel_id;
    uint8_t pad[3];
    int32_t timeout_sec;
    const char* account;
    const char* password;
    int32_t resend;
    int32_t security_mode;
    int32_t auth_type;
    int32_t sync_recv_data;
    const char* dtls_cipher_suites;
    int32_t request_video;
    int32_t request_audio;
};
struct OutConfig32 {
    int32_t size;
    int32_t server_type;
    int32_t resend;
    int32_t two_way;
    int32_t sync_recv;
    int32_t security_mode;
    int32_t video;
    int32_t audio;
};
static_assert(sizeof(InConfig64) == 64, "InConfig64 must be 64 bytes");
static_assert(sizeof(OutConfig32) == 32, "OutConfig32 must be 32 bytes");

static bool load_tutk() {
    if (g_tutk_loaded) return true;
    h_global = dlopen("libTUTKGlobalAPIsT.so", RTLD_NOW | RTLD_GLOBAL);
    if (!h_global) h_global = dlopen("libTUTKGlobalAPIs.so", RTLD_NOW | RTLD_GLOBAL);
    h_iotc = dlopen("libIOTCAPIsT.so", RTLD_NOW | RTLD_GLOBAL);
    if (!h_iotc) h_iotc = dlopen("libIOTCAPIs.so", RTLD_NOW | RTLD_GLOBAL);
    h_av = dlopen("libAVAPIsT.so", RTLD_NOW | RTLD_GLOBAL);
    if (!h_av) h_av = dlopen("libAVAPIs.so", RTLD_NOW | RTLD_GLOBAL);
    if (!h_global || !h_iotc || !h_av) {
        LOGE("TUTK dlopen 失败: global=%p iotc=%p av=%p err=%s", h_global, h_iotc, h_av, dlerror());
        return false;
    }
    p_set_license = (fn_set_license)dlsym(h_global, "SetLicenseKey");
    p_set_region = (fn_set_region)dlsym(h_global, "TUTK_SDK_Set_Region");
    p_iotc_init2 = (fn_iotc_init2)dlsym(h_iotc, "IOTC_Initialize2");
    p_iotc_get_sid = (fn_get_sid)dlsym(h_iotc, "IOTC_Get_SessionID");
    p_iotc_connect = (fn_connect_uid)dlsym(h_iotc, "IOTC_Connect_ByUIDEx");
    p_iotc_connect_stop = (fn_int_int)dlsym(h_iotc, "IOTC_Connect_Stop_BySID");
    p_iotc_check = (fn_session_check)dlsym(h_iotc, "IOTC_Session_Check_Ex");
    p_iotc_wakeup_init = (fn_int_void)dlsym(h_iotc, "IOTC_WakeUp_Init");
    p_iotc_auto_wakeup = (fn_int_int)dlsym(h_iotc, "IOTC_WakeUp_Setup_Auto_WakeUp");
    p_iotc_session_close = (fn_session_close)dlsym(h_iotc, "IOTC_Session_Close");
    p_iotc_deinit = (fn_int_void)dlsym(h_iotc, "IOTC_DeInitialize");
    p_av_init = (fn_av_init)dlsym(h_av, "avInitialize");
    p_av_start_ex = (fn_av_start_ex)dlsym(h_av, "avClientStartEx");
    p_av_send_ioctrl = (fn_av_send_ioctrl)dlsym(h_av, "avSendIOCtrl");
    p_av_recv_frame2 = (fn_av_recv_frame2)dlsym(h_av, "avRecvFrameData2");
    p_av_recv_audio = (fn_av_recv_audio)dlsym(h_av, "avRecvAudioData");
    p_av_send_audio = (fn_av_send_audio)dlsym(h_av, "avSendAudioData");
    p_av_serv_reset_buf = (fn_av_serv_reset_buf)dlsym(h_av, "avServResetBuffer");
    p_av_stop = (fn_av_stop)dlsym(h_av, "avClientStop");
    p_av_exit = (fn_av_exit)dlsym(h_av, "avClientExit");
    p_av_set_buf = (fn_av_set_buf)dlsym(h_av, "avClientSetRecvBufMaxSize");
    if (!p_set_license || !p_iotc_init2 || !p_iotc_connect || !p_av_init || !p_av_start_ex ||
        !p_av_send_ioctrl || !p_av_recv_frame2 || !p_av_recv_audio) {
        LOGE("TUTK 关键符号缺失");
        return false;
    }
    if (!p_av_send_audio) {
        LOGW("TUTK 缺少 avSendAudioData，对讲上行不可用");
    }
    g_tutk_loaded = true;
    return true;
}

// 每个 AV 通道的收帧缓冲（避免每次 JNI 拷贝 16MB）
struct VideoBuf {
    int ai;
    uint8_t* buf;
    int cap;
};
// 注意：必须把 8 个槽位全部初始化为 -1；只写首元素时其余元素会被零初始化为 ai=0，
// 导致 ai!=0（如乔安双镜头枪机 ch1 的 ai=1）永远找不到空槽、收帧直接返回 -1006。
static VideoBuf g_vbufs[8] = {
    {-1, nullptr, 0}, {-1, nullptr, 0}, {-1, nullptr, 0}, {-1, nullptr, 0},
    {-1, nullptr, 0}, {-1, nullptr, 0}, {-1, nullptr, 0}, {-1, nullptr, 0},
};
static pthread_mutex_t g_vbuf_lock = PTHREAD_MUTEX_INITIALIZER;

static uint8_t* get_vbuf(int ai) {
    pthread_mutex_lock(&g_vbuf_lock);
    uint8_t* p = nullptr;
    for (int i = 0; i < 8; i++) {
        if (g_vbufs[i].ai == ai) { p = g_vbufs[i].buf; break; }
        if (g_vbufs[i].ai == -1) {
            g_vbufs[i].ai = ai;
            g_vbufs[i].cap = 4 * 1024 * 1024;
            g_vbufs[i].buf = (uint8_t*)malloc(g_vbufs[i].cap);
            p = g_vbufs[i].buf;
            break;
        }
    }
    pthread_mutex_unlock(&g_vbuf_lock);
    return p;
}

extern "C" JNIEXPORT jint JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_tutkInit(JNIEnv* env, jobject, jstring license) {
    if (!load_tutk()) return -1001;
    if (g_tutk_inited) return 0;
    char* lic = jstr_dup(env, license);
    int r = p_set_license(lic);
    free(lic);
    if (r != 0) {
        LOGE("SetLicenseKey 失败 ret=%d", r);
        return r;
    }
    if (p_set_region) p_set_region("1");
    unsigned short port = (unsigned short)(10000 + (int)(time(nullptr) % 10000));
    int r1 = p_iotc_init2(port);
    int r2 = p_av_init(4096);
    if (p_iotc_wakeup_init) p_iotc_wakeup_init();
    if (p_iotc_auto_wakeup) p_iotc_auto_wakeup(1);
    LOGI("TUTK 初始化完成 iotc=%d av=%d port=%u", r1, r2, port);
    if (r1 < 0 || r2 < 0) return r1 < 0 ? r1 : r2;
    g_tutk_inited = true;
    return 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_tutkConnect(JNIEnv* env, jobject, jstring uid) {
    if (!g_tutk_loaded) return -1002;
    char* u = jstr_dup(env, uid);
    uint8_t info[160];
    memset(info, 0, sizeof(info));
    *(int32_t*)info = 160;
    memcpy(info + 8, "00000000", 8);
    memcpy(info + 16, "cn\0\0", 4);
    *(int32_t*)(info + 148) = 10;
    int sid = p_iotc_get_sid();
    int ret = p_iotc_connect(u, sid, info);
    if (ret < 0 && p_iotc_connect_stop) p_iotc_connect_stop(sid);
    LOGI("IOTC_Connect_ByUIDEx uid=%s sid=%d ret=%d", u, sid, ret);
    free(u);
    return ret;
}

extern "C" JNIEXPORT jint JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_tutkOpenChannel(
        JNIEnv* env, jobject, jint sid, jint ch, jstring user, jstring pwd) {
    if (!g_tutk_loaded) return -1003;
    InConfig64 ic;
    memset(&ic, 0, sizeof(ic));
    ic.size = (int32_t)sizeof(InConfig64);
    ic.iotc_session_id = sid;
    ic.iotc_channel_id = (uint8_t)ch;
    ic.timeout_sec = 30;
    ic.account = jstr_dup(env, user);
    ic.password = jstr_dup(env, pwd);
    ic.resend = 1;
    ic.security_mode = 2;
    ic.auth_type = 0;
    ic.sync_recv_data = 0;
    ic.dtls_cipher_suites = nullptr;
    ic.request_video = 1;
    ic.request_audio = 1;
    OutConfig32 oc;
    memset(&oc, 0, sizeof(oc));
    oc.size = (int32_t)sizeof(OutConfig32);
    int ai = p_av_start_ex(&ic, &oc);
    free((void*)ic.account);
    free((void*)ic.password);
    if (ai >= 0 && p_av_set_buf) p_av_set_buf(ai, 0x2800);
    LOGI("avClientStartEx ch=%d -> ai=%d video=%d audio=%d", ch, ai, oc.video, oc.audio);
    return ai;
}

extern "C" JNIEXPORT jint JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_tutkSendIoctrl(
        JNIEnv* env, jobject, jint ai, jint code, jbyteArray payload) {
    if (!g_tutk_loaded) return -1004;
    if (payload == nullptr) return p_av_send_ioctrl(ai, code, nullptr, 0);
    jsize len = env->GetArrayLength(payload);
    if (len <= 0) return p_av_send_ioctrl(ai, code, nullptr, 0);
    jbyte* p = env->GetByteArrayElements(payload, nullptr);
    int r = p_av_send_ioctrl(ai, code, p, len);
    env->ReleaseByteArrayElements(payload, p, JNI_ABORT);
    return r;
}

extern "C" JNIEXPORT jint JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_tutkSendAudio(
        JNIEnv* env, jobject, jint ai, jbyteArray data, jint frameNo, jlong tsMs) {
    if (!g_tutk_loaded) return -1010;
    if (!p_av_send_audio) return -1011;
    jsize len = env->GetArrayLength(data);
    if (len <= 0) return -1012;
    // frameInfo 16B：frameNo LE16 + 位域(frame_info=0x02 即 8kHz/16bit/单声道) + 7B 零 + tsMs LE32
    uint8_t fi[16];
    memset(fi, 0, sizeof(fi));
    fi[0] = (uint8_t)(frameNo & 0xFF);
    fi[1] = (uint8_t)((frameNo >> 8) & 0xFF);
    fi[2] = 0x02;
    uint32_t ts = (uint32_t)(tsMs & 0xFFFFFFFFLL);
    fi[12] = (uint8_t)(ts & 0xFF);
    fi[13] = (uint8_t)((ts >> 8) & 0xFF);
    fi[14] = (uint8_t)((ts >> 16) & 0xFF);
    fi[15] = (uint8_t)((ts >> 24) & 0xFF);
    jbyte* p = env->GetByteArrayElements(data, nullptr);
    int r = p_av_send_audio(ai, (const char*)p, len, (const char*)fi, 16);
    env->ReleaseByteArrayElements(data, p, JNI_ABORT);
    if (r == -20006 && p_av_serv_reset_buf) {
        p_av_serv_reset_buf(ai, 1, 30);
    }
    return r;
}

extern "C" JNIEXPORT jint JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_tutkRecvFrame(
        JNIEnv* env, jobject, jint ai, jbyteArray out) {
    if (!g_tutk_loaded) return -1005;
    uint8_t* buf = get_vbuf(ai);
    if (!buf) return -1006;
    int bufSize = 4 * 1024 * 1024;
    int frameNo = 0, frameInfo = 0, vw = 0, vh = 0;
    char ts[24];
    memset(ts, 0, sizeof(ts));
    int n = p_av_recv_frame2(ai, (char*)buf, bufSize, &frameNo, &frameInfo, ts, 24, &vw, &vh);
    if (n > 0) {
        jsize outLen = env->GetArrayLength(out);
        if (n > outLen) {
            LOGW("TUTK 帧超过 Kotlin 缓冲 n=%d out=%d", n, outLen);
            return -1007;
        }
        env->SetByteArrayRegion(out, 0, n, (const jbyte*)buf);
    }
    return n;
}

extern "C" JNIEXPORT jint JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_tutkRecvAudio(
        JNIEnv* env, jobject, jint ai, jbyteArray out) {
    if (!g_tutk_loaded) return -1008;
    char abuf[4096];
    int frameNo = 0;
    char frameInfo[24];
    memset(frameInfo, 0, sizeof(frameInfo));
    // 对齐官方 Java wrapper 参数顺序：(avIndex, abuf, abufSize, frameInfo[24], 24, &frameNo)，
    // 防止 24B frameInfo 写入栈上 &frameNo 时越界覆盖紧邻的 abuf 头部
    int n = p_av_recv_audio(ai, abuf, (int)sizeof(abuf), frameInfo, 24, &frameNo);
    if (n > 0) {
        jsize outLen = env->GetArrayLength(out);
        if (n > outLen) return -1009;
        env->SetByteArrayRegion(out, 0, n, (const jbyte*)abuf);
    }
    return n;
}

extern "C" JNIEXPORT void JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_tutkStopChannel(
        JNIEnv*, jobject, jint ai, jint sid, jint ch) {
    if (!g_tutk_loaded) return;
    if (ai >= 0 && p_av_stop) p_av_stop(ai);
    if (ai >= 0 && p_av_exit) p_av_exit(sid, ch);
    pthread_mutex_lock(&g_vbuf_lock);
    for (int i = 0; i < 8; i++) {
        if (g_vbufs[i].ai == ai) {
            free(g_vbufs[i].buf);
            g_vbufs[i].ai = -1;
            g_vbufs[i].buf = nullptr;
            g_vbufs[i].cap = 0;
            break;
        }
    }
    pthread_mutex_unlock(&g_vbuf_lock);
}

extern "C" JNIEXPORT jint JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_tutkCloseSession(JNIEnv*, jobject, jint sid) {
    if (!g_tutk_loaded || !p_iotc_session_close) return -1;
    return p_iotc_session_close(sid);
}

extern "C" JNIEXPORT void JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_tutkDeinit(JNIEnv*, jobject) {
    if (!g_tutk_loaded) return;
    if (p_iotc_auto_wakeup) p_iotc_auto_wakeup(0);
}

// ======================= 二、JaRTC / OVT（新款单镜头） =======================
// Android arm64 的 RtcForappInitiate 为 5 参：官方 JaRTC.rtcInitiate 反汇编确认
// RtcForappInitiate(JavaVM* vm, jobject context, RtcInitArgs* args, RtcEventCb* cbs, void* ctx)
typedef int (*fn_ovt_initiate)(void*, jobject, void*, void*, void*);
typedef int (*fn_ovt_void)(void);
typedef int (*fn_ovt_ptr)(void*);
typedef int (*fn_ovt_handle)(int);
typedef int (*fn_ovt_receive)(int, int, int);
typedef int (*fn_ovt_send)(int, const char*, int);
typedef int (*fn_ovt_int)(int);
typedef int (*fn_ovt_speaker)(int, int);
typedef int (*fn_ovt_str)(const char*);

static void* h_rtc = nullptr;
static void* h_jar = nullptr;
static bool g_ovt_loaded = false;
static fn_ovt_initiate p_ovt_initiate = nullptr;
static fn_ovt_void p_ovt_terminate = nullptr;
static fn_ovt_ptr p_ovt_start_p2p = nullptr;
static fn_ovt_int p_ovt_stop_p2p = nullptr;
static fn_ovt_receive p_ovt_receive = nullptr;
static fn_ovt_send p_ovt_send = nullptr;
static fn_ovt_int p_ovt_log_level = nullptr;
static fn_ovt_speaker p_ovt_speaker = nullptr;
static fn_ovt_speaker p_ovt_mic = nullptr;
static fn_ovt_ptr p_wakeup_init = nullptr;
static fn_ovt_void p_wakeup_cleanup = nullptr;

// Android arm64 RtcVideoFrame 布局（由 libja-rtc onReceiveFrame 反汇编确认）
struct RtcVideoFrame64 {
    int32_t width;
    int32_t height;
    uint8_t* y;
    int32_t y_stride;
    int32_t f14;
    uint8_t* u;
    int32_t u_stride;
    int32_t f24;
    uint8_t* v;
    int32_t v_stride;
    int32_t f34;
    uint64_t extra;
};

static pthread_mutex_t g_frame_lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t g_frame_cond = PTHREAD_COND_INITIALIZER;
static uint8_t* g_frame_data = nullptr;
static size_t g_frame_cap = 0;
static int g_frame_w = 0;
static int g_frame_h = 0;
static uint64_t g_frame_seq = 0;
static uint64_t g_frame_read_seq = 0;
static volatile int g_ovt_closed = 0;

typedef int (*generic_cb_t)(void*, void*, void*, void*, void*, void*, void*, void*);

static int noop_cb(void*, void*, void*, void*, void*, void*, void*, void*) {
    return 0;
}

static int closed_cb(void*, void*, void*, void*, void*, void*, void*, void*) {
    g_ovt_closed = 1;
    LOGI("OVT 会话关闭回调(槽14)");
    return 0;
}

static int frame_cb(void*, void*, void* info, void*, void*, void*, void*, void*) {
    if (info == nullptr) return 0;
    RtcVideoFrame64* f = (RtcVideoFrame64*)info;
    int w = f->width;
    int h = f->height;
    if (w <= 0 || h <= 0 || w > 4096 || h > 4096 || !f->y || !f->u || !f->v) return 0;
    size_t ysz = (size_t)w * (size_t)h;
    size_t uvsz = (size_t)(w / 2) * (size_t)(h / 2);
    size_t total = ysz + 2 * uvsz;
    pthread_mutex_lock(&g_frame_lock);
    if (g_frame_cap < total) {
        uint8_t* nb = (uint8_t*)realloc(g_frame_data, total);
        if (nb) {
            g_frame_data = nb;
            g_frame_cap = total;
        } else {
            pthread_mutex_unlock(&g_frame_lock);
            return 0;
        }
    }
    if (g_frame_data && f->y && f->u && f->v) {
        for (int r = 0; r < h; r++) {
            memcpy(g_frame_data + (size_t)r * w, f->y + (size_t)r * f->y_stride, w);
        }
        uint8_t* dstU = g_frame_data + ysz;
        for (int r = 0; r < h / 2; r++) {
            memcpy(dstU + (size_t)r * (w / 2), f->u + (size_t)r * f->u_stride, w / 2);
        }
        uint8_t* dstV = dstU + uvsz;
        for (int r = 0; r < h / 2; r++) {
            memcpy(dstV + (size_t)r * (w / 2), f->v + (size_t)r * f->v_stride, w / 2);
        }
        g_frame_w = w;
        g_frame_h = h;
        g_frame_seq++;
        pthread_cond_broadcast(&g_frame_cond);
    }
    pthread_mutex_unlock(&g_frame_lock);
    return 0;
}

// ======================= 三、OVT 音频抓包（SRTP 解密出口 hook） =======================
// 参考 client/qiaoan/ovt_puller.py：Android arm64 版 librtcsdk.so 中，
// 0xed1720 处 `bl 0xed4e1c` 调用 SrtpSession::UnprotectRtp(this, data, len, &outlen)，
// 该函数内部走 libsrtp 原地解密并回写 *outlen。把该 call 改成 `bl 跳板`，
// 跳板绝对跳转到 hook_unprotect：先调原函数，成功后把 PT=100 的 RTP 明文包入队。
#define RTC_UNPROTECT_CALL_OFF 0xed1720ULL
#define RTC_UNPROTECT_CALL_ORIG 0x94000DBFu   // 原始指令：bl 0xed4e1c
#define RTC_UNPROTECT_FUNC_OFF 0xed4e1cULL

#define AR_SLOTS 256
#define AR_PKT_MAX 1200

static int (*g_orig_unprotect)(void*, uint8_t*, int, int*) = nullptr;
static bool g_audio_hook_installed = false;
static bool g_audio_hook_ready = false;

static pthread_mutex_t g_ar_lock = PTHREAD_MUTEX_INITIALIZER;
static uint8_t g_ar_data[AR_SLOTS][AR_PKT_MAX];
static int g_ar_len[AR_SLOTS];
static int g_ar_head = 0;
static int g_ar_tail = 0;
static int g_ar_count = 0;
static uint64_t g_ar_calls = 0;
static uint64_t g_ar_pt100 = 0;
static uint64_t g_ar_enqueued = 0;
static uint64_t g_ar_dropped = 0;
static uint32_t g_ar_other_pt = 0;
static uint64_t g_ar_adts_other = 0;
static uint8_t g_ar_pt_seen[128];

// 清空 OVT 音频 RTP 队列与统计
static void clear_audio_rtp() {
    pthread_mutex_lock(&g_ar_lock);
    g_ar_head = 0;
    g_ar_tail = 0;
    g_ar_count = 0;
    g_ar_calls = 0;
    g_ar_pt100 = 0;
    g_ar_enqueued = 0;
    g_ar_dropped = 0;
    g_ar_other_pt = 0;
    g_ar_adts_other = 0;
    memset(g_ar_pt_seen, 0, sizeof(g_ar_pt_seen));
    pthread_mutex_unlock(&g_ar_lock);
}

// 把一包解密后的音频 RTP 写入环形队列（满时丢弃最旧一包）
static void enqueue_audio_rtp(const uint8_t* data, int len) {
    pthread_mutex_lock(&g_ar_lock);
    if (g_ar_count == AR_SLOTS) {
        g_ar_head = (g_ar_head + 1) % AR_SLOTS;
        g_ar_count--;
        g_ar_dropped++;
    }
    memcpy(g_ar_data[g_ar_tail], data, (size_t)len);
    g_ar_len[g_ar_tail] = len;
    g_ar_tail = (g_ar_tail + 1) % AR_SLOTS;
    g_ar_count++;
    g_ar_enqueued++;
    pthread_mutex_unlock(&g_ar_lock);
}

// UnprotectRtp 包装：先执行原函数，成功后按 RTP PT=100 抓取解密明文
static int hook_unprotect(void* srtp_session, uint8_t* data, int len, int* outlen) {
    int ret = g_orig_unprotect(srtp_session, data, len, outlen);
    if (ret != 0 && data != nullptr && outlen != nullptr) {
        __atomic_fetch_add(&g_ar_calls, 1, __ATOMIC_RELAXED);
        int n = *outlen;
        if (n >= 12 && n <= AR_PKT_MAX) {
            int pt = data[1] & 0x7F;
            // 每种首次出现的 RTP PT 记录一条诊断，便于确认音频 PT 是否仍为 100
            if (!g_ar_pt_seen[pt]) {
                g_ar_pt_seen[pt] = 1;
                char hex[3 * 20 + 1];
                int hl = n < 20 ? n : 20;
                static const char* kHex = "0123456789abcdef";
                for (int i = 0; i < hl; i++) {
                    hex[i * 3] = kHex[(data[i] >> 4) & 0xF];
                    hex[i * 3 + 1] = kHex[data[i] & 0xF];
                    hex[i * 3 + 2] = ' ';
                }
                hex[hl * 3] = 0;
                diag_append("OVT RTP 新 PT=%d len=%d head=%s", pt, n, hex);
            }
            if (pt != 100 && g_ar_other_pt == 0) {
                g_ar_other_pt = (uint32_t)(pt + 1);
            }
            if (pt == 100) {
                __atomic_fetch_add(&g_ar_pt100, 1, __ATOMIC_RELAXED);
                enqueue_audio_rtp(data, n);
            } else if (n > 19) {
                // 兜底：Android 端若音频 PT 不是 100，只要载荷含合法 ADTS 帧也按音频入队
                int lim = n - 7;
                if (lim > 64) lim = 64;
                int adts = 0;
                for (int i = 12; i <= lim; i++) {
                    if ((data[i] & 0xFF) == 0xFF && ((data[i + 1] & 0xF6) == 0xF0)) {
                        int flen = ((data[i + 3] & 0x03) << 11) |
                                   ((data[i + 4] & 0xFF) << 3) |
                                   ((data[i + 5] & 0xE0) >> 5);
                        if (flen >= 7 && i + flen <= n) {
                            adts = 1;
                            break;
                        }
                    }
                }
                if (adts) {
                    __atomic_fetch_add(&g_ar_adts_other, 1, __ATOMIC_RELAXED);
                    enqueue_audio_rtp(data, n);
                }
            }
        }
    }
    return ret;
}

// 查找已加载模块基址（librtcsdk.so）
struct ModInfo {
    const char* name;
    uintptr_t base;
    size_t size;
};

// dl_iterate_phdr 回调：匹配模块名并记录基址/尺寸
static int find_mod_cb(struct dl_phdr_info* info, size_t, void* data) {
    ModInfo* mi = (ModInfo*)data;
    if (info->dlpi_name && strstr(info->dlpi_name, mi->name)) {
        mi->base = (uintptr_t)info->dlpi_addr;
        uintptr_t end = 0;
        for (int i = 0; i < info->dlpi_phnum; i++) {
            if (info->dlpi_phdr[i].p_type == PT_LOAD) {
                uintptr_t e = (uintptr_t)info->dlpi_phdr[i].p_vaddr + info->dlpi_phdr[i].p_memsz;
                if (e > end) end = e;
            }
        }
        mi->size = (size_t)end;
        return 1;
    }
    return 0;
}

// 在目标地址 ±120MB 内分配一页可执行跳板（满足 BL 的 ±128MB 范围）
static void* alloc_exec_near(uintptr_t target) {
    const uintptr_t limit = 0x7800000ULL;
    uintptr_t page = target & ~(uintptr_t)0xFFF;
    for (int mode = 0; mode < 2; mode++) {
        bool no_replace = (mode == 0);
        bool supported = true;
        for (uintptr_t delta = 0x10000; delta < limit && supported; delta += 0x10000) {
            for (int dir = 0; dir < 2; dir++) {
                uintptr_t addr = dir == 0 ? page + delta : page - delta;
                if (addr < 0x10000) continue;
                int flags = MAP_PRIVATE | MAP_ANONYMOUS;
                if (no_replace) flags |= 0x100000; // MAP_FIXED_NOREPLACE
                void* p = mmap((void*)addr, 4096, PROT_READ | PROT_WRITE, flags, -1, 0);
                if (p == MAP_FAILED) {
                    if (no_replace && errno == EINVAL) {
                        supported = false;
                        break;
                    }
                    continue;
                }
                uintptr_t a = (uintptr_t)p;
                uintptr_t diff = a > target ? a - target : target - a;
                if (diff < 0x7E00000ULL) return p;
                munmap(p, 4096);
            }
        }
    }
    void* p = mmap(nullptr, 4096, PROT_READ | PROT_WRITE,
                   MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    if (p != MAP_FAILED) {
        uintptr_t a = (uintptr_t)p;
        uintptr_t diff = a > target ? a - target : target - a;
        if (diff < 0x7E00000ULL) return p;
        munmap(p, 4096);
    }
    return nullptr;
}

// 安装 OVT 音频 hook（仅安装一次；失败时记录原因，视频不受影响）
static bool install_audio_hook() {
    if (g_audio_hook_installed) return g_audio_hook_ready;
    ModInfo mi;
    mi.name = "librtcsdk.so";
    mi.base = 0;
    mi.size = 0;
    dl_iterate_phdr(find_mod_cb, &mi);
    if (mi.base == 0) {
        LOGE("OVT 音频 hook：未找到 librtcsdk.so 基址");
        diag_append("audiohook base=0 FAIL");
        g_audio_hook_installed = true;
        return false;
    }
    uintptr_t target = mi.base + RTC_UNPROTECT_CALL_OFF;
    uintptr_t orig_fn = mi.base + RTC_UNPROTECT_FUNC_OFF;
    uint32_t cur = 0;
    memcpy(&cur, (void*)target, 4);
    if (cur != RTC_UNPROTECT_CALL_ORIG) {
        LOGE("OVT 音频 hook：调用点指令不匹配 base=%p cur=0x%08x expect=0x%08x",
             (void*)mi.base, cur, RTC_UNPROTECT_CALL_ORIG);
        diag_append("audiohook base=%p cur=0x%08x FAIL_MISMATCH", (void*)mi.base, cur);
        g_audio_hook_installed = true;
        return false;
    }
    void* island = alloc_exec_near(target);
    if (!island) {
        LOGE("OVT 音频 hook：±128MB 内分配跳板失败 base=%p errno=%d", (void*)mi.base, errno);
        diag_append("audiohook base=%p FAIL_MMAP errno=%d", (void*)mi.base, errno);
        g_audio_hook_installed = true;
        return false;
    }
    int64_t rel = (int64_t)((uintptr_t)island - target);
    if (rel < -(1LL << 27) || rel >= (1LL << 27)) {
        LOGE("OVT 音频 hook：跳板距离超限 rel=%lld", (long long)rel);
        diag_append("audiohook FAIL_REL rel=%lld", (long long)rel);
        munmap(island, 4096);
        g_audio_hook_installed = true;
        return false;
    }
    g_orig_unprotect = (int (*)(void*, uint8_t*, int, int*))orig_fn;
    uint32_t* code = (uint32_t*)island;
    code[0] = 0x58000050u; // ldr x16, #8
    code[1] = 0xD61F0200u; // br x16
    uint64_t fn = (uint64_t)(uintptr_t)&hook_unprotect;
    memcpy(&code[2], &fn, 8);
    __builtin___clear_cache((char*)island, (char*)island + 16);
    if (mprotect(island, 4096, PROT_READ | PROT_EXEC) != 0) {
        LOGE("OVT 音频 hook：跳板 mprotect RX 失败 errno=%d", errno);
        diag_append("audiohook FAIL_ISLAND_PROT errno=%d", errno);
        munmap(island, 4096);
        g_audio_hook_installed = true;
        return false;
    }

    uintptr_t page = target & ~(uintptr_t)0xFFF;
    int prot_ret = mprotect((void*)page, 4096, PROT_READ | PROT_WRITE | PROT_EXEC);
    if (prot_ret != 0) {
        prot_ret = mprotect((void*)page, 4096, PROT_READ | PROT_WRITE);
    }
    if (prot_ret != 0) {
        LOGE("OVT 音频 hook：mprotect 写权限失败 errno=%d", errno);
        diag_append("audiohook base=%p FAIL_MPROTECT errno=%d", (void*)mi.base, errno);
        munmap(island, 4096);
        g_audio_hook_installed = true;
        return false;
    }
    uint32_t bl = 0x94000000u | (((uint32_t)(rel >> 2)) & 0x03FFFFFFu);
    memcpy((void*)target, &bl, 4);
    __builtin___clear_cache((char*)target, (char*)target + 4);
    mprotect((void*)page, 4096, PROT_READ | PROT_EXEC);
    g_audio_hook_installed = true;
    g_audio_hook_ready = true;
    LOGI("OVT 音频 hook 已安装 base=%p call=%p island=%p", (void*)mi.base, (void*)target, island);
    diag_append("audiohook OK base=%p call=%p island=%p", (void*)mi.base, (void*)target, island);
    return true;
}

static void* g_cbs[21];

static void* find_ovt_sym(const char* name) {
    void* p = h_rtc ? dlsym(h_rtc, name) : nullptr;
    if (!p && h_jar) p = dlsym(h_jar, name);
    return p;
}

static bool load_ovt() {
    if (g_ovt_loaded) return true;
    h_rtc = dlopen("librtcsdk.so", RTLD_NOW | RTLD_GLOBAL);
    h_jar = dlopen("libja-rtc.so", RTLD_NOW | RTLD_GLOBAL);
    if (!h_rtc && !h_jar) {
        LOGE("JaRTC dlopen 失败: %s", dlerror());
        return false;
    }
    p_ovt_initiate = (fn_ovt_initiate)find_ovt_sym("RtcForappInitiate");
    p_ovt_terminate = (fn_ovt_void)find_ovt_sym("RtcForappTerminate");
    p_ovt_start_p2p = (fn_ovt_ptr)find_ovt_sym("RtcForappStartP2P");
    p_ovt_stop_p2p = (fn_ovt_int)find_ovt_sym("RtcForappStopP2P");
    p_ovt_receive = (fn_ovt_receive)find_ovt_sym("RtcForappSetShouldReceive");
    p_ovt_send = (fn_ovt_send)find_ovt_sym("RtcForappSendUserData");
    p_ovt_log_level = (fn_ovt_int)find_ovt_sym("RtcForappSetLogLevel");
    p_ovt_speaker = (fn_ovt_speaker)find_ovt_sym("RtcForappEnableSpeaker");
    p_ovt_mic = (fn_ovt_speaker)find_ovt_sym("RtcForappEnableMicrophone");
    p_wakeup_init = (fn_ovt_ptr)find_ovt_sym("QaWakeupGlobalInit");
    p_wakeup_cleanup = (fn_ovt_void)find_ovt_sym("QaWakeupGlobalCleanup");
    if (!p_ovt_initiate || !p_ovt_start_p2p || !p_ovt_send || !p_wakeup_init) {
        LOGE("JaRTC 关键符号缺失 init=%p start=%p send=%p wake=%p",
             (void*)p_ovt_initiate, (void*)p_ovt_start_p2p, (void*)p_ovt_send, (void*)p_wakeup_init);
        return false;
    }
    g_ovt_loaded = true;
    return true;
}

// ======= OVT 视频编/解码工厂替换：绕过缺失的 org/webrtc/DefaultVideo*Factory Java 类 =======
// PeerClientFactory::Initiate 里调用 WrapperCreateEncoderFactory/DecoderFactory（0x6408d0/0x640a20），
// 它们会通过已缓存 ClassLoader 加载 org/webrtc/DefaultVideoEncoderFactory 等 Java 类；本 App 未打包
// WebRTC Java 层会失败。改为在函数入口写 16 字节绝对跳转桩 -> 跳板(mov x0,x8; br) -> C 实现，
// 直接调用 librtcsdk 自带软件原生工厂构造器并写回隐藏返回指针 x8。
typedef void* (*fn_make_soft_factory)(void*, void*);
static fn_make_soft_factory g_make_soft_enc = nullptr;
static fn_make_soft_factory g_make_soft_dec = nullptr;
static bool g_factory_hooks_installed = false;
static bool g_factory_hooks_ready = false;

// 编码工厂替换：写回原生 BuiltinVideoEncoderFactory（实现 webrtc::VideoEncoderFactory）
static void ovt_hook_create_encoder(uintptr_t sret) {
    diag_append("hook_enc enter sret=%p", (void*)sret);
    void* f = g_make_soft_enc ? g_make_soft_enc(nullptr, nullptr) : nullptr;
    if (sret) *(void**)sret = f;
    diag_append("hook_enc made=%p", f);
    LOGI("OVT 工厂钩子：WrapperCreateEncoderFactory -> 原生编码工厂=%p", f);
}

// 解码工厂替换：写回原生 InternalDecoderFactory（实现 webrtc::VideoDecoderFactory）
static void ovt_hook_create_decoder(uintptr_t sret) {
    diag_append("hook_dec enter sret=%p", (void*)sret);
    void* f = g_make_soft_dec ? g_make_soft_dec(nullptr, nullptr) : nullptr;
    if (sret) *(void**)sret = f;
    diag_append("hook_dec made=%p", f);
    LOGI("OVT 工厂钩子：WrapperCreateDecoderFactory -> 原生解码工厂=%p", f);
}

// 在目标函数入口写入 16 字节绝对跳转（ldr x16,#8; br x16; .quad island），island 负责 mov x0,x8 后跳 C 实现
static bool patch_factory_entry(uintptr_t fn_addr, uint32_t expect0, uintptr_t impl_fn, const char* label) {
    uint32_t cur = 0;
    memcpy(&cur, (void*)fn_addr, 4);
    if (cur != expect0) {
        LOGE("OVT 工厂钩子：%s 入口指令不匹配 cur=0x%08x expect=0x%08x", label, cur, expect0);
        diag_append("factoryhook %s FAIL_MISMATCH cur=0x%08x", label, cur);
        return false;
    }
    void* island = mmap(nullptr, 4096, PROT_READ | PROT_WRITE,
                        MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    if (island == MAP_FAILED) {
        LOGE("OVT 工厂钩子：%s 分配跳板失败 errno=%d", label, errno);
        diag_append("factoryhook %s FAIL_MMAP errno=%d", label, errno);
        return false;
    }
    uint32_t* code = (uint32_t*)island;
    code[0] = 0xAA0803E0u; // mov x0, x8（隐藏返回结构指针）
    code[1] = 0x58000070u; // ldr x16, [pc, #12] -> island+16
    code[2] = 0xD61F0200u; // br x16
    code[3] = 0xD503201Fu; // nop
    uint64_t addr = (uint64_t)impl_fn;
    memcpy(&code[4], &addr, 8);
    __builtin___clear_cache((char*)island, (char*)island + 24);
    if (mprotect(island, 4096, PROT_READ | PROT_EXEC) != 0) {
        LOGE("OVT 工厂钩子：%s 跳板 mprotect RX 失败 errno=%d", label, errno);
        diag_append("factoryhook %s FAIL_ISLAND_PROT errno=%d", label, errno);
        munmap(island, 4096);
        return false;
    }

    uintptr_t page = fn_addr & ~(uintptr_t)0xFFF;
    int prot_ret = mprotect((void*)page, 4096, PROT_READ | PROT_WRITE | PROT_EXEC);
    if (prot_ret != 0) {
        prot_ret = mprotect((void*)page, 4096, PROT_READ | PROT_WRITE);
    }
    if (prot_ret != 0) {
        LOGE("OVT 工厂钩子：%s mprotect 失败 errno=%d", label, errno);
        diag_append("factoryhook %s FAIL_PAGE_PROT errno=%d", label, errno);
        munmap(island, 4096);
        return false;
    }
    uint32_t stub[2] = {0x58000050u, 0xD61F0200u}; // ldr x16,#8; br x16
    memcpy((void*)fn_addr, stub, 8);
    uint64_t isl = (uint64_t)(uintptr_t)island;
    memcpy((void*)(fn_addr + 8), &isl, 8);
    __builtin___clear_cache((char*)fn_addr, (char*)fn_addr + 16);
    mprotect((void*)page, 4096, PROT_READ | PROT_EXEC);
    LOGI("OVT 工厂钩子安装 %s entry=%p island=%p impl=%p", label, (void*)fn_addr, island, (void*)impl_fn);
    diag_append("factoryhook %s OK entry=%p island=%p", label, (void*)fn_addr, island);
    return true;
}

// 安装视频编码/解码工厂替换钩子（仅一次）
static bool install_factory_hooks() {
    if (g_factory_hooks_installed) return g_factory_hooks_ready;
    g_factory_hooks_installed = true;
    ModInfo mi;
    mi.name = "librtcsdk.so";
    mi.base = 0;
    mi.size = 0;
    dl_iterate_phdr(find_mod_cb, &mi);
    g_rtc_base = mi.base;
    g_rtc_size = mi.size;
    if (mi.base == 0) {
        LOGE("OVT 工厂钩子：未找到 librtcsdk.so 基址");
        diag_append("factoryhook FAIL_NOBASE");
        return false;
    }
    g_make_soft_enc = (fn_make_soft_factory)find_ovt_sym(
        "Java_org_webrtc_SoftwareVideoEncoderFactory_nativeCreateFactory");
    g_make_soft_dec = (fn_make_soft_factory)find_ovt_sym(
        "Java_org_webrtc_SoftwareVideoDecoderFactory_nativeCreateFactory");
    if (!g_make_soft_enc || !g_make_soft_dec) {
        LOGE("OVT 工厂钩子：软件工厂创建函数缺失 enc=%p dec=%p",
             (void*)g_make_soft_enc, (void*)g_make_soft_dec);
        diag_append("factoryhook FAIL_NOSYM enc=%p dec=%p", (void*)g_make_soft_enc, (void*)g_make_soft_dec);
        return false;
    }
    bool a = patch_factory_entry(mi.base + 0x6408d0ULL, 0xd10143ffu,
                                 (uintptr_t)&ovt_hook_create_encoder, "WrapperCreateEncoderFactory");
    bool b = patch_factory_entry(mi.base + 0x640a20ULL, 0xd10143ffu,
                                 (uintptr_t)&ovt_hook_create_decoder, "WrapperCreateDecoderFactory");
    g_factory_hooks_ready = a && b;
    diag_append("factoryhook summary base=%p enc=%p dec=%p a=%d b=%d",
                (void*)mi.base, (void*)g_make_soft_enc, (void*)g_make_soft_dec, (int)a, (int)b);
    return g_factory_hooks_ready;
}

// ======= OVT 类加载追踪钩子：记录 librtcsdk FindClassFromClassLoader 请求的每个 Java 类名 =======
// 崩溃于 class_loader.cc 的 !env->ExceptionCheck()（ClassLoader.loadClass 抛 ClassNotFoundException），
// 在 0x105e4e0 入口写 16B 绝对跳转桩 -> 跳板记录类名后执行 4 条被覆盖的原指令并回到 0x105e4f0。
__attribute__((visibility("hidden"))) extern "C" uintptr_t g_qiaoan_find_class_orig = 0;
__attribute__((visibility("hidden"))) extern "C" uintptr_t g_qiaoan_find_class_resume = 0;

// 记录一次类名查找
__attribute__((visibility("hidden"))) extern "C" void hook_log_class_name(const char* name) {
    if (name != nullptr) diag_append("findclass %s", name);
}

// 类名追踪跳板（裸汇编，保存参数 x0~x8/x30 -> 记录类名 -> 执行被覆盖的原 4 条指令 -> 跳回原函数 +16）
__attribute__((naked)) extern "C" void hook_find_class_tramp(void) {
    __asm__ volatile(
        "sub sp, sp, #0x50\n"
        "stp x0, x1, [sp, #0x00]\n"
        "stp x2, x3, [sp, #0x10]\n"
        "stp x4, x5, [sp, #0x20]\n"
        "stp x6, x7, [sp, #0x30]\n"
        "str x8, [sp, #0x40]\n"
        "str x30, [sp, #0x48]\n"
        "mov x0, x1\n"
        "bl hook_log_class_name\n"
        "ldr x30, [sp, #0x48]\n"
        "ldr x8, [sp, #0x40]\n"
        "ldp x6, x7, [sp, #0x30]\n"
        "ldp x4, x5, [sp, #0x20]\n"
        "ldp x2, x3, [sp, #0x10]\n"
        "ldp x0, x1, [sp, #0x00]\n"
        "add sp, sp, #0x50\n"
        ".inst 0xd503233f\n" // paciasp（原指令1）
        "sub sp, sp, #0x80\n" // 原指令2
        "stp x29, x30, [sp, #0x30]\n" // 原指令3
        "str x25, [sp, #0x40]\n" // 原指令4
        "adrp x16, g_qiaoan_find_class_resume\n"
        "ldr x16, [x16, :lo12:g_qiaoan_find_class_resume]\n"
        "br x16\n"
    );
}

// 安装类名追踪钩子（仅一次）
static bool install_class_trace_hook(uintptr_t base) {
    static bool installed = false;
    if (installed) return true;
    installed = true;
    uintptr_t fn = base + 0x105e4e0ULL;
    uint32_t cur = 0;
    memcpy(&cur, (void*)fn, 4);
    if (cur != 0xd503233fu) {
        diag_append("classhook FAIL_INSN cur=0x%08x", cur);
        return false;
    }
    g_qiaoan_find_class_orig = fn;
    g_qiaoan_find_class_resume = base + 0x105e4f0ULL;
    uintptr_t page = fn & ~(uintptr_t)0xFFF;
    int ret = mprotect((void*)page, 4096, PROT_READ | PROT_WRITE | PROT_EXEC);
    if (ret != 0) ret = mprotect((void*)page, 4096, PROT_READ | PROT_WRITE);
    if (ret != 0) {
        diag_append("classhook FAIL_MPROTECT errno=%d", errno);
        return false;
    }
    uint32_t stub[2] = {0x58000050u, 0xD61F0200u};
    memcpy((void*)fn, stub, 8);
    uint64_t impl = (uint64_t)(uintptr_t)&hook_find_class_tramp;
    memcpy((void*)(fn + 8), &impl, 8);
    __builtin___clear_cache((char*)fn, (char*)fn + 16);
    mprotect((void*)page, 4096, PROT_READ | PROT_EXEC);
    diag_append("classhook OK entry=%p tramp=%p", (void*)fn, (void*)&hook_find_class_tramp);
    return true;
}

// ======= OVT RTC 致命失败诊断钩子：记录 sub_b63220 的文件/行号/断言/消息 =======
__attribute__((visibility("hidden"))) extern "C" uintptr_t g_qiaoan_fatal_resume = 0;

// 判断指针是否落在 librtcsdk 映射区间内，避免读取任意外部/野指针导致二次崩溃
static bool in_rtc_range(uintptr_t p) {
    return g_rtc_base != 0 && p >= g_rtc_base && p < g_rtc_base + g_rtc_size;
}

// 安全格式化为带引号的字符串或纯十六进制地址
static void fmt_safe_ptr(uintptr_t p, char* out, size_t cap) {
    if (!in_rtc_range(p)) {
        snprintf(out, cap, "0x%llx", (unsigned long long)p);
        return;
    }
    out[0] = '"';
    size_t i = 0;
    const char* s = (const char*)p;
    while (i + 2 < cap && i < 96 && s[i] != 0) {
        char c = s[i];
        out[i + 1] = (c == '\n' || c == '\r') ? ' ' : c;
        i++;
    }
    out[i + 1] = '"';
    out[i + 2] = 0;
}

// 记录一次 RTC 致命断言（x0=file, w1=line, x2=条件, 其余为格式化参数）
__attribute__((visibility("hidden"))) extern "C" void hook_log_fatal(
        uintptr_t a0, uintptr_t a1, uintptr_t a2, uintptr_t a3,
        uintptr_t a4, uintptr_t a5, uintptr_t a6, uintptr_t a7) {
    char f0[128], c2[160], s3[128], s4[128], s5[160], s6[128], s7[128];
    fmt_safe_ptr(a0, f0, sizeof(f0));
    fmt_safe_ptr(a2, c2, sizeof(c2));
    fmt_safe_ptr(a3, s3, sizeof(s3));
    fmt_safe_ptr(a4, s4, sizeof(s4));
    fmt_safe_ptr(a5, s5, sizeof(s5));
    fmt_safe_ptr(a6, s6, sizeof(s6));
    fmt_safe_ptr(a7, s7, sizeof(s7));
    diag_append("RTCFATAL file=%s line=%llu cond=%s a3=%s a4=%s a5=%s a6=%s a7=%s",
                f0, (unsigned long long)(a1 & 0xFFFFFFFFULL), c2, s3, s4, s5, s6, s7);
}

// 致命失败函数入口跳板：保存参数寄存器 -> 记录断言信息 -> 执行被覆盖的 4 条原指令 -> 跳回 +16
__attribute__((naked)) extern "C" void hook_fatal_tramp(void) {
    __asm__ volatile(
        "sub sp, sp, #0x50\n"
        "stp x0, x1, [sp, #0x00]\n"
        "stp x2, x3, [sp, #0x10]\n"
        "stp x4, x5, [sp, #0x20]\n"
        "stp x6, x7, [sp, #0x30]\n"
        "str x8, [sp, #0x40]\n"
        "str x30, [sp, #0x48]\n"
        "ldp x0, x1, [sp, #0x00]\n"
        "ldr x2, [sp, #0x10]\n"
        "ldr x3, [sp, #0x18]\n"
        "ldr x4, [sp, #0x20]\n"
        "ldr x5, [sp, #0x28]\n"
        "ldr x6, [sp, #0x30]\n"
        "ldr x7, [sp, #0x38]\n"
        "bl hook_log_fatal\n"
        "ldr x30, [sp, #0x48]\n"
        "ldr x8, [sp, #0x40]\n"
        "ldp x6, x7, [sp, #0x30]\n"
        "ldp x4, x5, [sp, #0x20]\n"
        "ldp x2, x3, [sp, #0x10]\n"
        "ldp x0, x1, [sp, #0x00]\n"
        "add sp, sp, #0x50\n"
        ".inst 0xd503233f\n" // paciasp（原指令1）
        "sub sp, sp, #0x150\n" // 原指令2
        "stp x29, x30, [sp, #0x110]\n" // 原指令3
        "str x28, [sp, #0x120]\n" // 原指令4
        "adrp x16, g_qiaoan_fatal_resume\n"
        "ldr x16, [x16, :lo12:g_qiaoan_fatal_resume]\n"
        "br x16\n"
    );
}

// 安装 RTC 致命失败诊断钩子（仅一次）
static void install_fatal_trace_hook(uintptr_t base) {
    static bool installed = false;
    if (installed) return;
    installed = true;
    uintptr_t fn = base + 0xb63220ULL;
    uint32_t cur = 0;
    memcpy(&cur, (void*)fn, 4);
    if (cur != 0xd503233fu) {
        diag_append("fatalhook FAIL_INSN cur=0x%08x", cur);
        return;
    }
    g_qiaoan_fatal_resume = base + 0xb63230ULL;
    uintptr_t page = fn & ~(uintptr_t)0xFFF;
    int ret = mprotect((void*)page, 4096, PROT_READ | PROT_WRITE | PROT_EXEC);
    if (ret != 0) ret = mprotect((void*)page, 4096, PROT_READ | PROT_WRITE);
    if (ret != 0) {
        diag_append("fatalhook FAIL_MPROTECT errno=%d", errno);
        return;
    }
    uint32_t stub[2] = {0x58000050u, 0xD61F0200u};
    memcpy((void*)fn, stub, 8);
    uint64_t impl = (uint64_t)(uintptr_t)&hook_fatal_tramp;
    memcpy((void*)(fn + 8), &impl, 8);
    __builtin___clear_cache((char*)fn, (char*)fn + 16);
    mprotect((void*)page, 4096, PROT_READ | PROT_EXEC);
    diag_append("fatalhook OK entry=%p tramp=%p", (void*)fn, (void*)&hook_fatal_tramp);
}

static void set_str_buf(uint8_t* buf, int cap, int off, const char* text) {
    if (off < 0 || off >= cap) return;
    int maxLen = cap - off - 1;
    if (maxLen <= 0) return;
    int n = (int)strlen(text);
    if (n > maxLen) n = maxLen;
    memcpy(buf + off, text, n);
    buf[off + n] = 0;
}

static void set_dword(uint8_t* buf, int off, uint32_t v) {
    memcpy(buf + off, &v, 4);
}

static uint8_t g_ovt_cfg_buf[0x534];
static bool g_ovt_cfg_ready = false;

extern "C" JNIEXPORT jint JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_ovtPrepare(
        JNIEnv* env, jobject, jstring certDir, jstring logDir) {
    if (!load_ovt()) return -2001;
    clear_audio_rtp();
    char* cert = jstr_dup(env, certDir);
    char* logd = jstr_dup(env, logDir);
    size_t certLen = strlen(cert);
    size_t logLen = strlen(logd);
    char* certSlash = (char*)malloc(certLen + 2);
    char* logSlash = (char*)malloc(logLen + 2);
    snprintf(certSlash, certLen + 2, "%s%s", cert, (certLen > 0 && cert[certLen - 1] == '/') ? "" : "/");
    snprintf(logSlash, logLen + 2, "%s%s", logd, (logLen > 0 && logd[logLen - 1] == '/') ? "" : "/");
    // 推导原生诊断文件路径：<qiaoan_ovt>/ovt_native_diag.txt（与 CrashReporter 约定）
    {
        snprintf(g_ovt_diag_path, sizeof(g_ovt_diag_path), "%s", logSlash);
        size_t n = strlen(g_ovt_diag_path);
        while (n > 0 && g_ovt_diag_path[n - 1] == '/') g_ovt_diag_path[--n] = 0;
        char* slash = strrchr(g_ovt_diag_path, '/');
        if (slash) {
            *slash = 0;
        }
        size_t used = strlen(g_ovt_diag_path);
        snprintf(g_ovt_diag_path + used, sizeof(g_ovt_diag_path) - used, "/ovt_native_diag.txt");
        remove(g_ovt_diag_path);
        diag_append("prepare begin cert=%s log=%s", certSlash, logSlash);
    }
    uint8_t* cfg = g_ovt_cfg_buf;
    memset(cfg, 0, 0x534);
    set_str_buf(cfg, 0x534, 0x000, certSlash);
    set_str_buf(cfg, 0x534, 0x101, logSlash);
    set_dword(cfg, 0x204, 0);
    set_str_buf(cfg, 0x534, 0x215, "stqa.jooaniot.com");
    set_dword(cfg, 0x318, 443);
    set_str_buf(cfg, 0x534, 0x31C, "stqa.jooancloud.com");
    set_dword(cfg, 0x420, 443);
    set_str_buf(cfg, 0x534, 0x424, "stqa.qalink.cn");
    set_dword(cfg, 0x528, 443);
    // Android 版 RtcInitArgs 附加字段默认值（对齐官方 Java RtcInitArgs 默认）
    cfg[0x208] = 1;                // log_enable_console=true
    cfg[0x209] = 1;                // enable_ulpfec=true
    set_dword(cfg, 0x20c, 80);     // fec_rate=80
    set_dword(cfg, 0x210, 4);      // max_fec_frames=4
    cfg[0x214] = 0;                // enable_video_recv_dump=false
    cfg[0x52c] = 0;                // disable_lan_detect=false（对齐官方 Java RtcInitArgs 默认）
    set_dword(cfg, 0x530, 0);      // stat_report_interval_secs=0
    for (int i = 0; i < 21; i++) g_cbs[i] = (void*)noop_cb;
    g_cbs[8] = (void*)frame_cb;
    g_cbs[14] = (void*)closed_cb;
    g_ovt_closed = 0;
    g_ovt_cfg_ready = true;
    LOGI("OVT 配置准备完成 cert=%s log=%s", certSlash, logSlash);
    diag_append("prepare ok diag=%s", g_ovt_diag_path);
    free(cert); free(logd); free(certSlash); free(logSlash);
    return 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_ovtInitiate(
        JNIEnv* env, jobject, jobject context) {
    if (!g_ovt_loaded || !g_ovt_cfg_ready) return -2013;
    if (context == nullptr) {
        LOGE("OVT 初始化失败：缺少 Android Context");
        return -2011;
    }
    JavaVM* vm = nullptr;
    if (env->GetJavaVM(&vm) != JNI_OK || vm == nullptr) {
        LOGE("OVT 初始化失败：获取 JavaVM 失败");
        return -2012;
    }
    bool hooked = install_factory_hooks();
    if (hooked) {
        install_class_trace_hook(g_rtc_base);
        install_fatal_trace_hook(g_rtc_base);
    }
    install_crash_handler();
    LOGI("OVT 工厂钩子安装=%d，开始调用 RtcForappInitiate", (int)hooked);
    diag_append("initiate begin vm=%p ctx=%p hooked=%d crash_handler=1", (void*)vm, (void*)context, (int)hooked);
    int r1 = p_ovt_initiate(vm, context, g_ovt_cfg_buf, (void*)g_cbs, nullptr);
    LOGI("OVT RtcForappInitiate 返回=%d", r1);
    diag_append("initiate ret=%d", r1);
    return r1;
}

extern "C" JNIEXPORT jint JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_ovtSetLogLevel(JNIEnv*, jobject, jint level) {
    if (!g_ovt_loaded || !p_ovt_log_level) return 0;
    int r = p_ovt_log_level(level);
    diag_append("setloglevel %d ret=%d", (int)level, r);
    return r;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_ovtInstallAudioHook(JNIEnv*, jobject) {
    if (!g_ovt_loaded) return JNI_FALSE;
    bool ok = install_audio_hook();
    diag_append("audiohook ret=%d", (int)ok);
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jint JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_ovtStartP2P(
        JNIEnv* env, jobject, jstring uid, jstring pwd) {
    if (!g_ovt_loaded) return -2003;
    char* u = jstr_dup(env, uid);
    char* p = jstr_dup(env, pwd);
    uint8_t* args = (uint8_t*)calloc(0x4A0, 1);
    if (!args) { free(u); free(p); return -2004; }
    args[0x00] = 0;
    set_str_buf(args, 0x4A0, 0x01, u);
    set_str_buf(args, 0x4A0, 0x42, p);
    set_str_buf(args, 0x4A0, 0x83, "jooan");
    set_str_buf(args, 0x4A0, 0x184, "p2p.jooancloud.com");
    set_dword(args, 0x288, 443);
    set_str_buf(args, 0x4A0, 0x28C, "p2p.jooancloud.com");
    set_dword(args, 0x390, 443);
    uint16_t w = 0x0101;
    memcpy(args + 0x394, &w, 2);
    set_dword(args, 0x398, 1);
    args[0x39C] = 1;
    args[0x49E] = 0;
    int handle = p_ovt_start_p2p(args);
    LOGI("OVT StartP2P uid=%s -> handle=%d", u, handle);
    free(args); free(u); free(p);
    return handle;
}

extern "C" JNIEXPORT jint JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_ovtSetShouldReceive(JNIEnv*, jobject, jint handle) {
    if (!g_ovt_loaded || !p_ovt_receive) return -2005;
    return p_ovt_receive(handle, -1, 1);
}

extern "C" JNIEXPORT jint JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_ovtEnableSpeaker(JNIEnv*, jobject, jint handle, jboolean on) {
    if (!g_ovt_loaded || !p_ovt_speaker) return -2006;
    return p_ovt_speaker(handle, on ? 1 : 0);
}

extern "C" JNIEXPORT jint JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_ovtEnableMic(JNIEnv*, jobject, jint handle, jboolean on) {
    if (!g_ovt_loaded || !p_ovt_mic) return -2007;
    return p_ovt_mic(handle, on ? 1 : 0);
}

extern "C" JNIEXPORT jint JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_ovtSendUserData(
        JNIEnv* env, jobject, jint handle, jbyteArray data) {
    if (!g_ovt_loaded || !p_ovt_send) return -2008;
    jsize len = env->GetArrayLength(data);
    if (len <= 0) return p_ovt_send(handle, "", 0);
    jbyte* p = env->GetByteArrayElements(data, nullptr);
    int r = p_ovt_send(handle, (const char*)p, len);
    env->ReleaseByteArrayElements(data, p, JNI_ABORT);
    return r;
}

extern "C" JNIEXPORT jint JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_ovtRecvFrame(
        JNIEnv* env, jobject, jbyteArray out, jintArray meta) {
    if (!g_ovt_loaded) return -2009;
    pthread_mutex_lock(&g_frame_lock);
    if (g_frame_seq == g_frame_read_seq) {
        struct timespec ts;
        clock_gettime(CLOCK_REALTIME, &ts);
        ts.tv_sec += 0;
        ts.tv_nsec += 500000000L;
        if (ts.tv_nsec >= 1000000000L) {
            ts.tv_nsec -= 1000000000L;
            ts.tv_sec += 1;
        }
        pthread_cond_timedwait(&g_frame_cond, &g_frame_lock, &ts);
    }
    if (g_frame_seq == g_frame_read_seq || !g_frame_data) {
        pthread_mutex_unlock(&g_frame_lock);
        return -1;
    }
    int w = g_frame_w;
    int h = g_frame_h;
    size_t total = (size_t)w * (size_t)h * 3 / 2;
    jsize outLen = env->GetArrayLength(out);
    if ((size_t)outLen < total) {
        pthread_mutex_unlock(&g_frame_lock);
        return -2;
    }
    env->SetByteArrayRegion(out, 0, (jsize)total, (const jbyte*)g_frame_data);
    jint m[2] = {w, h};
    env->SetIntArrayRegion(meta, 0, 2, m);
    g_frame_read_seq = g_frame_seq;
    pthread_mutex_unlock(&g_frame_lock);
    return (jint)total;
}

extern "C" JNIEXPORT jint JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_ovtReadAudioRtp(
        JNIEnv* env, jobject, jbyteArray out) {
    if (!g_ovt_loaded) return 0;
    pthread_mutex_lock(&g_ar_lock);
    if (g_ar_count == 0 || out == nullptr) {
        pthread_mutex_unlock(&g_ar_lock);
        return 0;
    }
    int n = g_ar_len[g_ar_head];
    jsize cap = env->GetArrayLength(out);
    if (n <= 0 || n > cap) {
        g_ar_head = (g_ar_head + 1) % AR_SLOTS;
        g_ar_count--;
        g_ar_dropped++;
        pthread_mutex_unlock(&g_ar_lock);
        return -1;
    }
    env->SetByteArrayRegion(out, 0, n, (const jbyte*)g_ar_data[g_ar_head]);
    g_ar_head = (g_ar_head + 1) % AR_SLOTS;
    g_ar_count--;
    pthread_mutex_unlock(&g_ar_lock);
    return n;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_ovtAudioHookReady(JNIEnv*, jobject) {
    return g_audio_hook_ready ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_ovtAudioHookCounters(
        JNIEnv* env, jobject, jlongArray out) {
    jlong c[6];
    c[0] = (jlong)__atomic_load_n(&g_ar_calls, __ATOMIC_RELAXED);
    c[1] = (jlong)__atomic_load_n(&g_ar_pt100, __ATOMIC_RELAXED);
    c[2] = (jlong)__atomic_load_n(&g_ar_enqueued, __ATOMIC_RELAXED);
    c[3] = (jlong)__atomic_load_n(&g_ar_dropped, __ATOMIC_RELAXED);
    c[4] = (jlong)g_ar_other_pt;
    c[5] = (jlong)__atomic_load_n(&g_ar_adts_other, __ATOMIC_RELAXED);
    env->SetLongArrayRegion(out, 0, 6, c);
}

extern "C" JNIEXPORT jint JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_ovtStopP2P(JNIEnv*, jobject, jint handle) {
    if (!g_ovt_loaded || !p_ovt_stop_p2p) return -2010;
    return p_ovt_stop_p2p(handle);
}

extern "C" JNIEXPORT void JNICALL
Java_my_bridge_com_aggmonitor_QiaoanNative_ovtTerminate(JNIEnv*, jobject) {
    if (!g_ovt_loaded) return;
    if (p_ovt_terminate) p_ovt_terminate();
    if (p_wakeup_cleanup) p_wakeup_cleanup();
    pthread_mutex_lock(&g_frame_lock);
    g_frame_seq = 0;
    g_frame_read_seq = 0;
    g_frame_w = 0;
    g_frame_h = 0;
    pthread_mutex_unlock(&g_frame_lock);
    clear_audio_rtp();
    LOGI("OVT Terminate + Cleanup 完成");
}
