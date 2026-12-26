package io.github.dwvwvvwvwb.bandcmd;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Shizuku UserService：由 Shizuku 服务端以 shell(uid 2000) 或 root(uid 0) 身份启动，
 * 在独立进程里用 /system/bin/sh 执行手环发来的命令。
 * 返回值格式固定为 "EXIT:<code>\n<stdout+stderr>"。
 */
public class ShizukuShellService extends IShizukuShell.Stub {
    private static final int MAX_RAW = 64 * 1024;
    private static final int MAX_CMD = 4096;

    /** Shizuku 反射创建服务实例时使用。 */
    public ShizukuShellService() {
    }

    /** Shizuku API 13 起会优先调用带 Context 的构造函数。 */
    public ShizukuShellService(Context context) {
    }

    /** Shizuku 保留的销毁方法（transaction 16777115）。 */
    @Override
    public void destroy() {
        System.exit(0);
    }

    @Override
    public String exec(String cmd, int timeoutSec) {
        if (cmd == null || cmd.trim().isEmpty()) {
            return "EXIT:-2\nri: 后面缺少命令";
        }
        if (cmd.length() > MAX_CMD) {
            return "EXIT:-2\ncommand too long (max " + MAX_CMD + ")";
        }
        final int timeout = timeoutSec <= 0 ? 20 : Math.min(timeoutSec, 120);
        Process p = null;
        try {
            ProcessBuilder pb = new ProcessBuilder("/system/bin/sh", "-c", cmd);
            pb.redirectErrorStream(true);
            try {
                String path = pb.environment().get("PATH");
                if (path == null || path.isEmpty()) path = "/system/bin";
                if (!path.contains("/system/xbin")) {
                    path = path + ":/system/xbin:/vendor/bin:/product/bin";
                }
                pb.environment().put("PATH", path);
            } catch (Throwable ignored) {
            }

            p = pb.start();
            final Process proc = p;
            try {
                proc.getOutputStream().close();
            } catch (IOException ignored) {
            }

            final ByteArrayOutputStream buf = new ByteArrayOutputStream();
            Thread reader = new Thread(new Runnable() {
                @Override
                public void run() {
                    InputStream in = proc.getInputStream();
                    byte[] tmp = new byte[4096];
                    try {
                        int n;
                        while ((n = in.read(tmp)) > 0) {
                            if (buf.size() < MAX_RAW) {
                                int keep = Math.min(n, MAX_RAW - buf.size());
                                buf.write(tmp, 0, keep);
                            }
                        }
                    } catch (IOException ignored) {
                    } finally {
                        try {
                            in.close();
                        } catch (IOException ignored) {
                        }
                    }
                }
            }, "bandcmd-shizuku-reader");
            reader.setDaemon(true);
            reader.start();

            boolean done = p.waitFor(timeout, TimeUnit.SECONDS);
            if (!done) {
                p.destroy();
                if (!p.waitFor(1, TimeUnit.SECONDS)) {
                    p.destroyForcibly();
                }
                reader.join(800);
                String out = new String(buf.toByteArray(), StandardCharsets.UTF_8);
                return "EXIT:-1\n" + out + "\n[timeout after " + timeout + "s]";
            }
            reader.join(800);
            int code = p.exitValue();
            String out = new String(buf.toByteArray(), StandardCharsets.UTF_8);
            return "EXIT:" + code + "\n" + out;
        } catch (Throwable t) {
            if (p != null) {
                try {
                    p.destroyForcibly();
                } catch (Throwable ignored) {
                }
            }
            return "EXIT:-2\n" + t.getClass().getSimpleName() + ": " + t.getMessage();
        }
    }
}
