package io.github.dwvwvvwvwb.velacmd;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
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
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private TextView statusView;
    private TextView logView;
    private LinearLayout libList;
    private long lastLibStamp = -1L;
    private String lastLibRaw = "";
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
        libList = (LinearLayout) findViewById(R.id.libList);
        findViewById(R.id.btnAddLib).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showLibDialog(null);
            }
        });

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
        refreshLib(true);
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
        refreshLib(false);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void refreshLib(boolean force) {
        if (libList == null) return;
        long stamp = CommandStore.changedAt(this);
        String raw = CommandStore.raw(this);
        if (!force && stamp == lastLibStamp && raw.equals(lastLibRaw)) return;
        lastLibStamp = stamp;
        lastLibRaw = raw;
        libList.removeAllViews();
        JSONArray arr = CommandStore.load(this);
        if (arr.length() == 0) {
            TextView empty = new TextView(this);
            empty.setText("（还没有快捷命令）点上面「添加命令」，或在手环快捷页点「＋当前」收藏。");
            empty.setTextColor(0xFF7F8998);
            empty.setTextSize(12);
            libList.addView(empty);
            return;
        }
        for (int i = 0; i < arr.length(); i++) {
            final JSONObject item = arr.optJSONObject(i);
            if (item == null) continue;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBackgroundColor(0xFF1A1F29);
            row.setPadding(dp(10), dp(8), dp(6), dp(8));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(6);
            row.setLayoutParams(rlp);

            LinearLayout main = new LinearLayout(this);
            main.setOrientation(LinearLayout.VERTICAL);
            main.setLayoutParams(new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            main.setClickable(true);
            TextView name = new TextView(this);
            name.setText(item.optString("name"));
            name.setTextColor(0xFFF0F4FA);
            name.setTextSize(14);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            TextView cmd = new TextView(this);
            cmd.setText(item.optString("cmd"));
            cmd.setTextColor(0xFF9FB0C0);
            cmd.setTextSize(12);
            cmd.setTypeface(Typeface.MONOSPACE);
            cmd.setMaxLines(2);
            cmd.setEllipsize(android.text.TextUtils.TruncateAt.END);
            main.addView(name);
            main.addView(cmd);
            main.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showLibDialog(item);
                }
            });
            row.addView(main);

            Button del = new Button(this);
            del.setText("删");
            del.setTextSize(12);
            del.setMinWidth(0);
            del.setMinimumWidth(0);
            del.setPadding(0, 0, 0, 0);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(50), dp(40));
            del.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    confirmDeleteLib(item);
                }
            });
            row.addView(del, dlp);
            libList.addView(row);
        }
    }

    private void showLibDialog(final JSONObject existing) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(6), dp(18), 0);

        final EditText name = new EditText(this);
        name.setHint("名称（手环列表上显示，短一点）");
        name.setSingleLine(true);
        name.setTextSize(14);
        name.setText(existing == null ? "" : existing.optString("name"));

        final EditText cmd = new EditText(this);
        cmd.setHint("完整命令，如 ri:pm list packages -3");
        cmd.setTextSize(14);
        cmd.setTypeface(Typeface.MONOSPACE);
        cmd.setGravity(Gravity.TOP);
        cmd.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        cmd.setMaxLines(5);
        cmd.setVerticalScrollBarEnabled(true);
        cmd.setText(existing == null ? "" : existing.optString("cmd"));

        box.addView(name);
        box.addView(cmd);

        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(existing == null ? "添加快捷命令" : "编辑快捷命令")
                .setView(box)
                .setPositiveButton("保存", null)
                .setNegativeButton("取消", null)
                .create();
        dlg.show();
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String id = existing == null ? "" : existing.optString("id");
                JSONArray arr = CommandStore.saveItem(MainActivity.this, id,
                        name.getText().toString(), cmd.getText().toString());
                if (arr == null) {
                    Toast.makeText(MainActivity.this,
                            "保存失败：名称和命令不能为空；最多 20 条、名称 16 字、命令 512 字、整库约 6KB",
                            Toast.LENGTH_LONG).show();
                    return;
                }
                dlg.dismiss();
                refreshLib(true);
            }
        });
    }

    private void confirmDeleteLib(final JSONObject item) {
        new AlertDialog.Builder(this)
                .setTitle("删除快捷命令")
                .setMessage(item.optString("name") + "\n" + item.optString("cmd"))
                .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        CommandStore.delete(MainActivity.this, item.optString("id"));
                        refreshLib(true);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }
}
