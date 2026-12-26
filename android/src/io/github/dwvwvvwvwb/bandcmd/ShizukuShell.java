package io.github.dwvwvvwvwb.bandcmd;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.SystemClock;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import rikka.shizuku.Shizuku;

/**
 * Shizuku 桥：App 进程通过 Shizuku 的 UserService 拿到 shell(uid 2000)/root(uid 0) 身份，
 * 执行 ri: 前缀的命令。不依赖 Termux，也不需要手环端改动。
 *
 * 前缀 ri 来自 Shizuku 的终端工具 rish（"ri" + shell）；Shizuku 官方只提供 rish，
 * 第三方终端包里的 rido 只是 rish -c 的封装。
 */
public final class ShizukuShell {
    public static final int REQUEST_CODE = 48921;
    public static final String SHIZUKU_PKG = "moe.shizuku.privileged.api";
    private static final long BIND_TIMEOUT_MS = 8000L;

    public static volatile boolean binderAlive = false;
    public static volatile boolean permissionGranted = false;
    public static volatile int uid = -1;
    public static volatile String state = "未检测";

    private static boolean inited = false;
    private static Context appCtx;

    private static final Object lock = new Object();
    private static IShizukuShell service;
    private static boolean binding = false;
    private static String connectError = "";

    private static final ServiceConnection CONN = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            IShizukuShell svc = IShizukuShell.Stub.asInterface(binder);
            synchronized (lock) {
                service = svc;
                binding = false;
                connectError = "";
                lock.notifyAll();
            }
            BridgeLog.add(appCtx, "Shizuku 用户服务已连接");
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            synchronized (lock) {
                service = null;
                binding = false;
                lock.notifyAll();
            }
            BridgeLog.add(appCtx, "Shizuku 用户服务已断开");
        }
    };

    private ShizukuShell() {
    }

    public static synchronized void init(Context ctx) {
        if (inited || ctx == null) return;
        appCtx = ctx.getApplicationContext();
        inited = true;
        try {
            Shizuku.addBinderReceivedListenerSticky(new Shizuku.OnBinderReceivedListener() {
                @Override
                public void onBinderReceived() {
                    onBinder(true);
                }
            });
            Shizuku.addBinderDeadListener(new Shizuku.OnBinderDeadListener() {
                @Override
                public void onBinderDead() {
                    onBinder(false);
                }
            });
            Shizuku.addRequestPermissionResultListener(new Shizuku.OnRequestPermissionResultListener() {
                @Override
                public void onRequestPermissionResult(int requestCode, int grantResult) {
                    if (requestCode != REQUEST_CODE) return;
                    permissionGranted = grantResult == PackageManager.PERMISSION_GRANTED;
                    state = permissionGranted ? "已授权" : "用户拒绝授权";
                    BridgeLog.add(appCtx, "Shizuku 授权结果: " + state);
                    if (permissionGranted) {
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                bindLocked();
                            }
                        }, "bandcmd-shizuku-bind").start();
                    }
                }
            });
        } catch (Throwable t) {
            state = "初始化失败: " + t.getMessage();
            BridgeLog.add(appCtx, "Shizuku 初始化失败: " + t);
        }
    }

    private static void onBinder(boolean alive) {
        binderAlive = alive;
        if (!alive) {
            resetService();
            permissionGranted = false;
            uid = -1;
            state = "Shizuku 已停止";
            BridgeLog.add(appCtx, "Shizuku binder 断开");
            return;
        }
        try {
            uid = Shizuku.getUid();
            permissionGranted = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
            state = permissionGranted ? "已授权" : "未授权";
            BridgeLog.add(appCtx, "Shizuku binder 已连接，uid=" + uid + "，权限=" + state);
            if (permissionGranted) {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        bindLocked();
                    }
                }, "bandcmd-shizuku-bind").start();
            }
        } catch (Throwable t) {
            state = "状态读取失败: " + t.getMessage();
            BridgeLog.add(appCtx, "Shizuku 状态读取失败: " + t);
        }
    }

    private static void resetService() {
        synchronized (lock) {
            service = null;
            binding = false;
            connectError = "";
            lock.notifyAll();
        }
    }

    public static boolean isAlive() {
        try {
            return Shizuku.pingBinder() && Shizuku.getBinder() != null;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean hasPermission() {
        if (!isAlive()) return false;
        try {
            boolean granted = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
            permissionGranted = granted;
            return granted;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 在 Activity 中调用，弹出 Shizuku 授权框。 */
    public static boolean requestPermission() {
        if (!isAlive()) {
            state = "Shizuku 未运行";
            return false;
        }
        try {
            Shizuku.requestPermission(REQUEST_CODE);
            return true;
        } catch (Throwable t) {
            state = "申请授权失败: " + t.getMessage();
            BridgeLog.add(appCtx, "Shizuku 申请授权失败: " + t);
            return false;
        }
    }

    public static String statusText() {
        if (!isAlive()) {
            return "未运行（需安装并启动 Shizuku）";
        }
        boolean granted = hasPermission();
        String s = granted ? "已授权" : "未授权（点下方按钮授权）";
        if (uid >= 0) s += "，uid " + uid;
        synchronized (lock) {
            if (service != null) s += "，用户服务已连接";
            else if (binding) s += "，用户服务连接中";
        }
        return s;
    }

    /** 预绑定用户服务（后台线程调用）。 */
    private static void bindLocked() {
        if (!hasPermission()) return;
        synchronized (lock) {
            if (service != null || binding) return;
            binding = true;
            connectError = "";
            try {
                Shizuku.bindUserService(buildArgs(), CONN);
            } catch (Throwable t) {
                binding = false;
                connectError = t.getClass().getSimpleName() + ": " + t.getMessage();
                BridgeLog.add(appCtx, "Shizuku 绑定用户服务失败: " + connectError);
            }
        }
    }

    private static Shizuku.UserServiceArgs buildArgs() {
        return new Shizuku.UserServiceArgs(
                new ComponentName(appCtx.getPackageName(), ShizukuShellService.class.getName()))
                .daemon(false)
                .processNameSuffix("shizuku")
                .tag("bandcmd-shizuku-shell")
                .debuggable(false)
                .version(1);
    }

    private static IShizukuShell acquireService() {
        long deadline = SystemClock.uptimeMillis() + BIND_TIMEOUT_MS;
        synchronized (lock) {
            if (service != null && service.asBinder() != null && service.asBinder().pingBinder()) {
                return service;
            }
            service = null;
            if (!binding) {
                binding = true;
                connectError = "";
                try {
                    Shizuku.bindUserService(buildArgs(), CONN);
                } catch (Throwable t) {
                    binding = false;
                    connectError = t.getClass().getSimpleName() + ": " + t.getMessage();
                }
            }
            while (service == null && binding) {
                long remain = deadline - SystemClock.uptimeMillis();
                if (remain <= 0) break;
                try {
                    lock.wait(remain);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            if (service != null) {
                connectError = "";
            } else if (connectError.isEmpty()) {
                connectError = binding ? "连接超时（8s）" : "服务连接被断开";
                binding = false;
                lock.notifyAll();
            }
            return service;
        }
    }

    /** 执行 ri: 命令。可在任意后台线程调用。 */
    public static ExecutorManager.Result exec(String cmd, int timeoutSec) {
        ExecutorManager.Result r = new ExecutorManager.Result();
        String c = cmd == null ? "" : cmd.trim();
        if (c.isEmpty()) {
            r.ok = false;
            r.exit = -2;
            r.error = "ri: 后面缺少命令";
            return r;
        }
        if (!isAlive()) {
            r.ok = false;
            r.exit = -2;
            r.error = "Shizuku 未运行：请安装并启动 Shizuku（无线调试 / root / 电脑 adb），再在 BandCmd App 点「Shizuku 授权」";
            return r;
        }
        if (!hasPermission()) {
            r.ok = false;
            r.exit = -2;
            r.error = "Shizuku 未授权：在 BandCmd App 里点「Shizuku 授权」同意授权后再试";
            return r;
        }
        IShizukuShell svc = acquireService();
        if (svc == null) {
            r.ok = false;
            r.exit = -2;
            r.error = "Shizuku 用户服务未连接"
                    + (connectError.isEmpty() ? "" : "：" + connectError)
                    + "（确认 Shizuku 正在运行且保持后台）";
            return r;
        }
        try {
            String res = svc.exec(c, timeoutSec);
            if (res == null) res = "EXIT:-2\n";
            int nl = res.indexOf('\n');
            String head = nl < 0 ? res : res.substring(0, nl);
            String out = nl < 0 ? "" : res.substring(nl + 1);
            int code = -2;
            if (head.startsWith("EXIT:")) {
                try {
                    code = Integer.parseInt(head.substring(5).trim());
                } catch (Throwable ignored) {
                }
            }
            r.exit = code;
            r.ok = code == 0;
            r.out = ExecutorManager.truncate(out);
            if (!r.ok && r.out.isEmpty()) {
                r.error = "退出码 " + code;
            }
            return r;
        } catch (Throwable t) {
            resetService();
            r.ok = false;
            r.exit = -2;
            r.error = "Shizuku 调用失败: " + t.getClass().getSimpleName() + ": " + t.getMessage();
            return r;
        }
    }
}
