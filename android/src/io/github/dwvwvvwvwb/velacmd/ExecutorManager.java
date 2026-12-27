package io.github.dwvwvvwvwb.velacmd;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Environment;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 手机端命令执行器，按命令前缀路由，不占用手环界面：
 *   普通命令        -> App 自带 /system/bin/sh（App 自己的 uid）
 *   ri:xxx          -> 通过 Shizuku UserService 以 shell(uid 2000)/root 身份执行（前缀取自 rish）
 *   md:xxx / macro:xxx -> 广播 Intent 给 MacroDroid / Tasker（action-only，无 data URI）
 *   tx:xxx          -> 交给 Termux 的 RUN_COMMAND 执行（完整 Linux 环境）
 *   su:xxx          -> 尝试用 root 执行
 */
public final class ExecutorManager {
    public static final String ACTION_COMMAND = "io.github.dwvwvvwvwb.velacmd.ACTION_COMMAND";
    private static final int TIMEOUT_SEC = 20;
    private static final int MAX_OUT = 2000;
    private static final int MAX_RAW = 64 * 1024;
    private static final String TERMUX_PKG = "com.termux";
    private static final String TERMUX_BASH = "/data/data/com.termux/files/usr/bin/bash";
    private static final String TERMUX_HOME = "/data/data/com.termux/files/home";
    private static final String TERMUX_RUN_ACTION = "com.termux.RUN_COMMAND";

    private ExecutorManager() {}

    public static final class Result {
        public boolean ok;
        public int exit;
        public String out = "";
        public String error = "";
    }

    public static Result execute(Context ctx, String rawCmd, String id) {
        String cmd = rawCmd == null ? "" : rawCmd.trim();
        Result r = new Result();
        if (cmd.isEmpty()) {
            r.ok = false;
            r.exit = -2;
            r.error = "empty command";
            return r;
        }
        if (cmd.length() > 512) {
            r.ok = false;
            r.exit = -2;
            r.error = "command too long (max 512)";
            return r;
        }
        try {
            if (cmd.startsWith("ri:") || cmd.startsWith("rish:") || cmd.startsWith("shizuku:")) {
                int colon = cmd.indexOf(':');
                return ShizukuShell.exec(cmd.substring(colon + 1), TIMEOUT_SEC);
            }
            if (cmd.startsWith("md:") || cmd.startsWith("macro:")) {
                String body = cmd.startsWith("md:") ? cmd.substring(3) : cmd.substring(6);
                return triggerMacro(ctx, body.trim(), id);
            }
            if (cmd.startsWith("tx:")) {
                return runTermux(ctx, cmd.substring(3).trim(), id);
            }
            if (cmd.startsWith("su:")) {
                return runRoot(ctx, cmd.substring(3).trim());
            }
            return runProcess(ctx, new ProcessBuilder("/system/bin/sh", "-c", cmd));
        } catch (Throwable t) {
            r.ok = false;
            r.exit = -2;
            r.error = t.getClass().getSimpleName() + ": " + t.getMessage();
            return r;
        }
    }

    // ── 内置 sh ────────────────────────────────────────────────────────

    private static Result runProcess(Context ctx, ProcessBuilder pb) {
        Result r = new Result();
        try {
            pb.directory(ctx.getFilesDir());
            pb.redirectErrorStream(true);
            try {
                pb.environment().put("HOME", ctx.getFilesDir().getAbsolutePath());
                pb.environment().put("TMPDIR", ctx.getCacheDir().getAbsolutePath());
                String path = pb.environment().get("PATH");
                if (path == null || path.isEmpty()) path = "/system/bin";
                if (!path.contains("/system/xbin")) path = path + ":/system/xbin:/vendor/bin:/product/bin";
                pb.environment().put("PATH", path);
            } catch (Throwable ignored) {}

            final Process p = pb.start();
            final ByteArrayOutputStream buf = new ByteArrayOutputStream();
            Thread reader = new Thread(new Runnable() {
                @Override
                public void run() {
                    InputStream in = p.getInputStream();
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
                        try { in.close(); } catch (IOException ignored) {}
                    }
                }
            }, "velacmd-reader");
            reader.setDaemon(true);
            reader.start();

            boolean done = p.waitFor(TIMEOUT_SEC, TimeUnit.SECONDS);
            if (!done) {
                p.destroy();
                if (!p.waitFor(1, TimeUnit.SECONDS)) p.destroyForcibly();
                reader.join(800);
                String out = new String(buf.toByteArray(), StandardCharsets.UTF_8);
                r.ok = false;
                r.exit = -1;
                r.out = truncate(append(out, "\n[timeout after " + TIMEOUT_SEC + "s]"));
                return r;
            }
            reader.join(800);
            r.exit = p.exitValue();
            r.ok = r.exit == 0;
            r.out = truncate(new String(buf.toByteArray(), StandardCharsets.UTF_8));
            if (!r.ok && r.out.isEmpty()) {
                r.error = "退出码 " + r.exit;
            }
            return r;
        } catch (IOException e) {
            r.ok = false;
            r.exit = -2;
            r.error = "exec error: " + e.getMessage();
            return r;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            r.ok = false;
            r.exit = -2;
            r.error = "interrupted";
            return r;
        }
    }

    private static Result runRoot(Context ctx, String cmd) {
        if (cmd.isEmpty()) {
            Result r = new Result();
            r.ok = false;
            r.exit = -2;
            r.error = "su: 后面缺少命令";
            return r;
        }
        if (!packageInstalled(ctx, "com.topjohnwu.magisk") &&
                !packageInstalled(ctx, "eu.chainfire.supersu") &&
                !new File("/system/bin/su").exists() &&
                !new File("/system/xbin/su").exists()) {
            Result r = new Result();
            r.ok = false;
            r.exit = -2;
            r.error = "未检测到 root（su）";
            return r;
        }
        return runProcess(ctx, new ProcessBuilder("su", "-c", cmd));
    }

    // ── MacroDroid / Tasker ─────────────────────────────────────────────

    private static Result triggerMacro(Context ctx, String cmd, String id) {
        Result r = new Result();
        if (cmd.isEmpty()) {
            r.ok = false;
            r.exit = -2;
            r.error = "md: 后面缺少触发内容";
            return r;
        }
        // MacroDroid 的「Intent Received」触发器注册的是只按 action 匹配的接收器；
        // 一旦 Intent 带 data URI，IntentFilter 因缺少 scheme 会匹配失败，所以这里不能 setData。
        Intent base = new Intent(ACTION_COMMAND);
        base.putExtra("cmd", cmd);
        base.putExtra("command", cmd);
        base.putExtra("id", id == null ? "" : id);
        base.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);

        List<String> targets = new ArrayList<String>();
        boolean md = packageInstalled(ctx, "com.arlosoft.macrodroid");
        boolean tasker = packageInstalled(ctx, "net.dinglisch.android.taskerm");
        if (md) targets.add("com.arlosoft.macrodroid");
        if (tasker) targets.add("net.dinglisch.android.taskerm");
        if (targets.isEmpty()) {
            r.ok = false;
            r.exit = -2;
            r.error = "未安装 MacroDroid 或 Tasker";
            return r;
        }
        try {
            // 每个目标只发一条包定向广播，避免同一条 md: 被重复触发两次。
            for (String pkg : targets) {
                Intent i = new Intent(base);
                i.setPackage(pkg);
                ctx.sendBroadcast(i);
            }
            r.ok = true;
            r.exit = 0;
            r.out = "已发送给 " + (md ? "MacroDroid " : "") + (tasker ? "Tasker" : "") + ": " + cmd;
            return r;
        } catch (Throwable t) {
            r.ok = false;
            r.exit = -2;
            r.error = "广播失败: " + t.getMessage();
            return r;
        }
    }

    // ── Termux RUN_COMMAND ──────────────────────────────────────────────

    private static Result runTermux(Context ctx, String cmd, String id) {
        Result r = new Result();
        if (cmd.isEmpty()) {
            r.ok = false;
            r.exit = -2;
            r.error = "tx: 后面缺少命令";
            return r;
        }
        if (!packageInstalled(ctx, TERMUX_PKG)) {
            r.ok = false;
            r.exit = -2;
            r.error = "未安装 Termux";
            return r;
        }
        if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
            r.ok = false;
            r.exit = -2;
            r.error = "tx: 模式需要在 VelaCmd App 里授予“所有文件访问权限”，并在 Termux 执行 termux-setup-storage";
            return r;
        }
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "VelaCmd");
        if (!dir.exists() && !dir.mkdirs()) {
            r.ok = false;
            r.exit = -2;
            r.error = "无法创建 " + dir.getAbsolutePath();
            return r;
        }
        String safeId = (id == null ? "x" : id).replaceAll("[^A-Za-z0-9_-]", "_");
        File outFile = new File(dir, "tx-" + safeId + ".out");
        File exitFile = new File(dir, "tx-" + safeId + ".exit");
        //noinspection ResultOfMethodCallIgnored
        outFile.delete();
        //noinspection ResultOfMethodCallIgnored
        exitFile.delete();

        String script = "(\n" + cmd + "\n) > '" + escapeSingle(outFile.getAbsolutePath())
                + "' 2>&1; echo $? > '" + escapeSingle(exitFile.getAbsolutePath()) + "'\n";
        try {
            Intent i = new Intent();
            i.setClassName(TERMUX_PKG, "com.termux.app.RunCommandService");
            i.setAction(TERMUX_RUN_ACTION);
            i.putExtra("com.termux.RUN_COMMAND_PATH", TERMUX_BASH);
            i.putExtra("com.termux.RUN_COMMAND_ARGUMENTS", new String[]{"-c", script});
            i.putExtra("com.termux.RUN_COMMAND_WORKDIR", TERMUX_HOME);
            i.putExtra("com.termux.RUN_COMMAND_BACKGROUND", true);
            i.putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0");
            ctx.startService(i);
        } catch (Throwable t) {
            r.ok = false;
            r.exit = -2;
            r.error = "调用 Termux 失败（检查 allow-external-apps=true；若提示权限拒绝，执行：pm grant io.github.dwvwvvwvwb.velacmd com.termux.permission.RUN_COMMAND）: " + t.getMessage();
            return r;
        }

        long deadline = System.currentTimeMillis() + TIMEOUT_SEC * 1000L;
        while (System.currentTimeMillis() < deadline) {
            if (exitFile.isFile() && exitFile.length() > 0) {
                try {
                    String exitText = readFile(exitFile, 32).trim();
                    int code = Integer.parseInt(exitText.replaceAll("[^0-9-]", ""));
                    String out = readFile(outFile, MAX_RAW);
                    r.exit = code;
                    r.ok = code == 0;
                    r.out = truncate(out);
                    if (!r.ok && r.out.isEmpty()) r.error = "退出码 " + code;
                    return r;
                } catch (Exception e) {
                    r.ok = false;
                    r.exit = -2;
                    r.error = "读取 Termux 结果失败: " + e.getMessage();
                    return r;
                } finally {
                    //noinspection ResultOfMethodCallIgnored
                    outFile.delete();
                    //noinspection ResultOfMethodCallIgnored
                    exitFile.delete();
                }
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        r.ok = false;
        r.exit = -1;
        r.out = "[timeout after " + TIMEOUT_SEC + "s]";
        r.error = "Termux 执行超时（确认 Termux 已授权存储、allow-external-apps=true）";
        return r;
    }

    private static String escapeSingle(String s) {
        return s.replace("'", "'\\''");
    }

    private static String readFile(File f, int maxBytes) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try {
            byte[] buf = new byte[maxBytes];
            int n = in.read(buf);
            return n <= 0 ? "" : new String(buf, 0, n, StandardCharsets.UTF_8);
        } finally {
            in.close();
        }
    }

    private static boolean packageInstalled(Context ctx, String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            pm.getPackageInfo(pkg, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static String truncate(String s) {
        if (s == null) return "";
        if (s.length() <= MAX_OUT) return s;
        return s.substring(0, MAX_OUT) + "\n...[truncated]";
    }

    private static String append(String s, String suffix) {
        return (s == null ? "" : s) + (suffix == null ? "" : suffix);
    }
}
