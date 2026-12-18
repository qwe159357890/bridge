package org.webrtc;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;

/**
 * WebRTC Java 桩类调用追踪工具（调试 OVT 初始化链路用）。
 *
 * 仅在原生崩溃前把关键调用追加写入 ovt_native_diag.txt，由 CrashReporter 下次启动读取上传。
 */
final class StubTrace {

    private StubTrace() {
    }

    /** 追加一行追踪日志到 ovt_native_diag.txt（失败静默忽略）。 */
    static void log(String msg) {
        try {
            Context c = ContextUtils.getApplicationContext();
            File dir = new File(c.getFilesDir(), "qiaoan_ovt");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, "ovt_native_diag.txt");
            FileOutputStream out = new FileOutputStream(f, true);
            try {
                out.write(("stub " + msg + "\n").getBytes("UTF-8"));
            } finally {
                out.close();
            }
        } catch (Throwable ignored) {
        }
    }
}
