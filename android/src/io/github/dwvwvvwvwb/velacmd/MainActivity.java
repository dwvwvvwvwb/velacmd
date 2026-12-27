package io.github.dwvwvvwvwb.velacmd;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private TextView statusView;
    private TextView logView;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refreshUi();
            handler.postDelayed(this, 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        statusView = (TextView) findViewById(R.id.status);
        logView = (TextView) findViewById(R.id.log);

        findViewById(R.id.btnStart).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startBridge();
                Toast.makeText(MainActivity.this, "正在启动桥接服务", Toast.LENGTH_SHORT).show();
            }
        });
        findViewById(R.id.btnStop).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(MainActivity.this, BridgeService.class);
                i.setAction(BridgeService.ACTION_STOP);
                startService(i);
            }
        });
        findViewById(R.id.btnPerm).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(MainActivity.this, BridgeService.class);
                i.setAction(BridgeService.ACTION_REQUEST_PERM);
                startService(i);
                Toast.makeText(MainActivity.this, "已向小米运动健康申请设备管理权限", Toast.LENGTH_SHORT).show();
            }
        });
        findViewById(R.id.btnBattery).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openBatterySettings();
            }
        });
        findViewById(R.id.btnStorage).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openStorageSettings();
            }
        });
        findViewById(R.id.btnShizuku).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onShizukuClick();
            }
        });
        ShizukuShell.init(this);

        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 10);
            }
        }
        // 打开 App 即启动桥接服务（后续开机/更新由 BootReceiver 按开关恢复）
        startBridge();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(tick);
    }

    private void startBridge() {
        try {
            Intent i = new Intent(this, BridgeService.class);
            i.setAction(BridgeService.ACTION_START);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
            else startService(i);
        } catch (Throwable t) {
            BridgeLog.add(this, "启动服务失败: " + t);
            Toast.makeText(this, "启动失败: " + t.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void openBatterySettings() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())) {
                Toast.makeText(this, "已在电池优化白名单中", Toast.LENGTH_SHORT).show();
                return;
            }
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Throwable t2) {
                Toast.makeText(this, "无法打开电池优化设置", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void openStorageSettings() {
        if (Build.VERSION.SDK_INT >= 30) {
            if (Environment.isExternalStorageManager()) {
                Toast.makeText(this, "已拥有所有文件访问权限", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                i.setData(Uri.parse("package:" + getPackageName()));
                startActivity(i);
            } catch (Throwable t) {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                } catch (Throwable t2) {
                    Toast.makeText(this, "无法打开所有文件访问权限设置", Toast.LENGTH_SHORT).show();
                }
            }
        } else if (Build.VERSION.SDK_INT >= 23) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 11);
        } else {
            Toast.makeText(this, "此系统无需额外授权", Toast.LENGTH_SHORT).show();
        }
    }

    private void onShizukuClick() {
        ShizukuShell.init(this);
        if (!ShizukuShell.isAlive()) {
            Toast.makeText(this, "Shizuku 未运行，先打开 Shizuku 启动服务", Toast.LENGTH_LONG).show();
            openShizukuApp();
            return;
        }
        if (ShizukuShell.hasPermission()) {
            Toast.makeText(this, "Shizuku 已授权，正在连接用户服务", Toast.LENGTH_SHORT).show();
            new Thread(new Runnable() {
                @Override
                public void run() {
                    ExecutorManager.Result r = ShizukuShell.exec("id", 10);
                    BridgeLog.add(MainActivity.this,
                            "Shizuku 自检: " + (r.ok ? r.out.trim() : r.error));
                }
            }, "velacmd-shizuku-check").start();
            return;
        }
        if (!ShizukuShell.requestPermission()) {
            openShizukuApp();
        } else {
            Toast.makeText(this, "请在 Shizuku 弹窗里允许 VelaCmd", Toast.LENGTH_LONG).show();
        }
    }

    private void openShizukuApp() {
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(ShizukuShell.SHIZUKU_PKG);
            if (i != null) {
                startActivity(i);
                return;
            }
        } catch (Throwable ignored) {
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://shizuku.rikka.app/zh-hans/download/")));
        } catch (Throwable t) {
            Toast.makeText(this, "未安装 Shizuku：https://shizuku.rikka.app", Toast.LENGTH_LONG).show();
        }
    }

    private String appVersion() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return pi.versionName + "(" + pi.versionCode + ")";
        } catch (Throwable t) {
            return "?";
        }
    }

    private void refreshUi() {
        String node = BridgeService.NODE;
        String api = BridgeService.API_LEVEL < 0 ? "未知" : String.valueOf(BridgeService.API_LEVEL);
        statusView.setText(
                "VelaCmd v" + appVersion() + "\n" +
                "服务状态：" + (BridgeService.RUNNING ? "运行中" : "已停止") + "\n" +
                "手环节点：" + (node.isEmpty() ? "未连接" : node) + "\n" +
                "设备管理权限：" + BridgeService.PERM + "\n" +
                "消息监听：" + BridgeService.LISTENING + "\n" +
                "Shizuku：" + ShizukuShell.statusText() + "\n" +
                "穿戴服务 API：" + api + "\n" +
                "最近事件：" + (BridgeService.LAST_EVENT.isEmpty() ? "（无）" : BridgeService.LAST_EVENT)
        );
        logView.setText(BridgeLog.dump());
    }
}
