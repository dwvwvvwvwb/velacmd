package io.github.dwvwvvwvwb.velacmd;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.service.notification.StatusBarNotification;

import com.xiaomi.xms.wearable.Wearable;
import com.xiaomi.xms.wearable.auth.AuthApi;
import com.xiaomi.xms.wearable.auth.Permission;
import com.xiaomi.xms.wearable.message.MessageApi;
import com.xiaomi.xms.wearable.message.OnMessageReceivedListener;
import com.xiaomi.xms.wearable.node.Node;
import com.xiaomi.xms.wearable.node.NodeApi;
import com.xiaomi.xms.wearable.service.OnServiceConnectionListener;
import com.xiaomi.xms.wearable.service.ServiceApi;
import com.xiaomi.xms.wearable.tasks.OnFailureListener;
import com.xiaomi.xms.wearable.tasks.OnSuccessListener;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 常驻桥接服务：通过官方 xms-wearable SDK（经小米运动健康）与手环快应用通信。
 * 手环发来的 JSON 协议：status / bind / run / liblist / libsave / libdel。
 */
public class BridgeService extends Service {
    public static final String ACTION_START = "io.github.dwvwvvwvwb.velacmd.action.START";
    public static final String ACTION_STOP = "io.github.dwvwvvwvwb.velacmd.action.STOP";
    public static final String ACTION_REQUEST_PERM = "io.github.dwvwvvwvwb.velacmd.action.REQUEST_PERM";
    public static final String PREFS = "velacmd_prefs";
    public static final String KEY_ENABLED = "enabled";

    private static final String CHANNEL_ID = "velacmd_bridge";
    private static final int NOTIF_ID = 1001;
    private static final long REFRESH_MS = 4000L;

    // 供 Activity 轮询显示的状态（进程内静态）
    public static volatile boolean RUNNING = false;
    public static volatile String STATUS = "未启动";
    public static volatile String NODE = "";
    public static volatile String PERM = "未知";
    public static volatile int API_LEVEL = -1;
    public static volatile String LAST_EVENT = "";
    public static volatile String LISTENING = "否";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final ServiceConnection unusedConnection = null;

    private NodeApi nodeApi;
    private AuthApi authApi;
    private MessageApi messageApi;
    private ServiceApi serviceApi;

    private volatile String nodeId;
    private volatile boolean listening = false;
    private volatile String listenerNode;
    private volatile boolean requestingPerm = false;
    private volatile boolean loopStarted = false;
    private volatile boolean started = false;
    private boolean serviceListenerRegistered = false;
    private volatile boolean addingListener = false;

    // run 请求幂等去重：手环消息可能因监听重复注册/系统重投而同一 id 到达多次，
    // 同一 id 只执行一次（in-flight 忽略重复，已完成则重发缓存结果）。
    private final Object runLock = new Object();
    private final Map<String, ExecutorManager.Result> runDone =
            new LinkedHashMap<String, ExecutorManager.Result>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, ExecutorManager.Result> eldest) {
                    return size() > 64;
                }
            };
    private final Set<String> runInFlight = new HashSet<String>();

    private final Runnable refreshRunnable = new Runnable() {
        @Override
        public void run() {
            if (!started) return;
            refreshNode();
            main.postDelayed(this, REFRESH_MS);
        }
    };

    private final OnServiceConnectionListener connectionListener =
            new OnServiceConnectionListener() {
                @Override
                public void onServiceConnected() {
                    BridgeLog.add(BridgeService.this, "运动健康服务已连接");
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            // 服务重连后先摘掉旧监听再重新注册，避免监听叠加导致一条消息回调多次。
                            detachListener(new Runnable() {
                                @Override
                                public void run() {
                                    refreshNode();
                                }
                            });
                        }
                    });
                }

                @Override
                public void onServiceDisconnected() {
                    BridgeLog.add(BridgeService.this, "运动健康服务已断开");
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            detachListener(null);
                        }
                    });
                    setStatus("小米运动健康服务已断开，等待重连…");
                }
            };

    private final OnMessageReceivedListener inboundListener = new OnMessageReceivedListener() {
        @Override
        public void onMessageReceived(String from, final byte[] payload) {
            if (payload == null) return;
            final String text = new String(payload, StandardCharsets.UTF_8);
            handleIncoming(from, text);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        BridgeLog.add(this, "服务创建");
        ShizukuShell.init(this);
        ensureChannel();
        initSdk();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            setEnabled(false);
            shutdown();
            return START_NOT_STICKY;
        }
        setEnabled(true);
        started = true;
        RUNNING = true;
        ensureForeground();
        startLoop();
        if (ACTION_REQUEST_PERM.equals(action)) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    requestPermissionNow();
                }
            });
        } else {
            main.post(new Runnable() {
                @Override
                public void run() {
                    refreshNode();
                }
            });
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        RUNNING = false;
        started = false;
        shutdown();
        super.onDestroy();
    }

    private void shutdown() {
        main.removeCallbacks(refreshRunnable);
        loopStarted = false;
        removeListener();
        if (serviceListenerRegistered && serviceApi != null) {
            try {
                serviceApi.unregisterServiceConnectionListener(connectionListener);
            } catch (Throwable ignored) {}
            serviceListenerRegistered = false;
        }
        try {
            stopForeground(true);
        } catch (Throwable ignored) {}
        stopSelf();
        RUNNING = false;
        STATUS = "已停止";
        LISTENING = "否";
    }

    private void setEnabled(boolean on) {
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        p.edit().putBoolean(KEY_ENABLED, on).apply();
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "VelaCmd 桥接服务", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("保持与小米运动健康和手环的连接");
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
    }

    private void ensureForeground() {
        Notification n = buildNotification();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Throwable t) {
            BridgeLog.add(this, "startForeground 失败: " + t);
            STATUS = "前台服务启动失败: " + t.getClass().getSimpleName();
        }
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) piFlags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, piFlags);

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(this, CHANNEL_ID);
        } else {
            //noinspection deprecation
            b = new Notification.Builder(this);
        }
        b.setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("VelaCmd 桥接")
                .setContentText(STATUS)
                .setContentIntent(pi)
                .setOngoing(true)
                .setOnlyAlertOnce(true);
        if (Build.VERSION.SDK_INT >= 21) {
            b.setCategory(Notification.CATEGORY_SERVICE);
        }
        return b.build();
    }

    private void updateNotification() {
        if (!started) return;
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ID, buildNotification());
        } catch (Throwable ignored) {}
    }

    private void setStatus(String s) {
        if (s == null) s = "";
        if (s.equals(STATUS)) return;
        STATUS = s;
        BridgeLog.add(this, s);
        main.post(new Runnable() {
            @Override
            public void run() {
                updateNotification();
            }
        });
    }

    private void initSdk() {
        if (nodeApi != null) return;
        try {
            nodeApi = Wearable.getNodeApi(this);
            authApi = Wearable.getAuthApi(this);
            messageApi = Wearable.getMessageApi(this);
            serviceApi = Wearable.getServiceApi(this);
            serviceApi.getServiceApiLevel().addOnSuccessListener(new OnSuccessListener<Integer>() {
                @Override
                public void onSuccess(Integer level) {
                    API_LEVEL = level == null ? -1 : level;
                    BridgeLog.add(BridgeService.this, "穿戴服务 API level=" + API_LEVEL);
                }
            }).addOnFailureListener(new OnFailureListener() {
                @Override
                public void onFailure(Exception e) {
                    BridgeLog.add(BridgeService.this, "查询 API level 失败: " + e);
                }
            });
            if (!serviceListenerRegistered) {
                serviceApi.registerServiceConnectionListener(connectionListener);
                serviceListenerRegistered = true;
            }
        } catch (Throwable t) {
            BridgeLog.add(this, "初始化 SDK 失败: " + t);
            setStatus("初始化小米穿戴 SDK 失败: " + t.getClass().getSimpleName());
        }
    }

    private void startLoop() {
        if (loopStarted) return;
        loopStarted = true;
        initSdk();
        main.removeCallbacks(refreshRunnable);
        main.post(refreshRunnable);
    }

    private void refreshNode() {
        if (nodeApi == null) initSdk();
        if (nodeApi == null) return;
        try {
            nodeApi.getConnectedNodes()
                    .addOnSuccessListener(new OnSuccessListener<List<Node>>() {
                        @Override
                        public void onSuccess(List<Node> nodes) {
                            if (nodes == null || nodes.isEmpty()) {
                                nodeId = null;
                                NODE = "";
                                removeListener();
                                setStatus("等待手环连接（请确认小米运动健康已连上手环）");
                                return;
                            }
                            Node n = nodes.get(0);
                            String id = n == null ? null : n.id;
                            if (id == null || id.trim().isEmpty()) {
                                NODE = "";
                                setStatus("设备节点 id 为空");
                                return;
                            }
                            String name = n.name == null ? "" : n.name;
                            NODE = (name.isEmpty() ? "" : name + " / ") + id;
                            if (!id.equals(nodeId)) {
                                BridgeLog.add(BridgeService.this, "发现设备 " + NODE);
                                removeListener();
                                nodeId = id;
                            }
                            checkPermissionAndListen();
                        }
                    })
                    .addOnFailureListener(new OnFailureListener() {
                        @Override
                        public void onFailure(Exception e) {
                            setStatus("获取设备节点失败: " + shortErr(e));
                        }
                    });
        } catch (Throwable t) {
            setStatus("获取设备节点异常: " + shortErr(t));
        }
    }

    private void checkPermissionAndListen() {
        final String id = nodeId;
        if (id == null || authApi == null) return;
        try {
            authApi.checkPermission(id, Permission.DEVICE_MANAGER)
                    .addOnSuccessListener(new OnSuccessListener<Boolean>() {
                        @Override
                        public void onSuccess(Boolean granted) {
                            if (!id.equals(nodeId)) return;
                            boolean ok = granted != null && granted;
                            PERM = ok ? "已授予" : "未授予";
                            if (ok) {
                                ensureListener();
                            } else {
                                BridgeLog.add(BridgeService.this, "设备管理权限未授予，申请中…");
                                requestPermission();
                            }
                        }
                    })
                    .addOnFailureListener(new OnFailureListener() {
                        @Override
                        public void onFailure(Exception e) {
                            PERM = "检查失败";
                            BridgeLog.add(BridgeService.this, "检查权限失败: " + shortErr(e));
                            requestPermission();
                        }
                    });
        } catch (Throwable t) {
            PERM = "检查异常";
            BridgeLog.add(this, "检查权限异常: " + shortErr(t));
        }
    }

    private void requestPermissionNow() {
        if (nodeId == null) {
            refreshNode();
            return;
        }
        checkPermissionAndListen();
    }

    private void requestPermission() {
        final String id = nodeId;
        if (id == null || authApi == null || requestingPerm) return;
        requestingPerm = true;
        setStatus("正在向小米运动健康申请设备管理权限…");
        try {
            authApi.requestPermission(id, Permission.DEVICE_MANAGER)
                    .addOnSuccessListener(new OnSuccessListener<Permission[]>() {
                        @Override
                        public void onSuccess(Permission[] perms) {
                            requestingPerm = false;
                            boolean ok = perms != null && perms.length > 0;
                            PERM = ok ? "已授予" : "未授予";
                            BridgeLog.add(BridgeService.this, "申请权限结果: " + PERM);
                            if (ok) ensureListener();
                            else setStatus("设备管理权限被拒绝，请在小米运动健康中允许");
                        }
                    })
                    .addOnFailureListener(new OnFailureListener() {
                        @Override
                        public void onFailure(Exception e) {
                            requestingPerm = false;
                            PERM = "申请失败";
                            setStatus("申请权限失败: " + shortErr(e));
                        }
                    });
        } catch (Throwable t) {
            requestingPerm = false;
            PERM = "申请异常";
            setStatus("申请权限异常: " + shortErr(t));
        }
    }

    private void ensureListener() {
        final String id = nodeId;
        if (id == null || messageApi == null) return;
        if (listening && id.equals(listenerNode)) {
            LISTENING = "是";
            setStatus("已连接手环，等待命令");
            return;
        }
        // 同一时间只允许一次 addListener 在途，避免服务重连/权限轮询并发叠加注册。
        if (addingListener) return;
        addingListener = true;
        try {
            messageApi.addListener(id, inboundListener)
                    .addOnSuccessListener(new OnSuccessListener<Void>() {
                        @Override
                        public void onSuccess(Void v) {
                            addingListener = false;
                            if (!id.equals(nodeId)) {
                                try {
                                    messageApi.removeListener(id);
                                } catch (Throwable ignored) {}
                                return;
                            }
                            if (listening) return;
                            listening = true;
                            listenerNode = id;
                            LISTENING = "是";
                            setStatus("已连接手环，等待命令");
                        }
                    })
                    .addOnFailureListener(new OnFailureListener() {
                        @Override
                        public void onFailure(Exception e) {
                            addingListener = false;
                            listening = false;
                            LISTENING = "否";
                            BridgeLog.add(BridgeService.this, "注册消息监听失败: " + shortErr(e));
                            setStatus("注册消息监听失败: " + shortErr(e));
                        }
                    });
        } catch (Throwable t) {
            addingListener = false;
            listening = false;
            LISTENING = "否";
            BridgeLog.add(this, "注册消息监听异常: " + shortErr(t));
        }
    }

    // 无论旧监听是否成功摘下，都在其回调（或同步）后继续 after。
    private void detachListener(final Runnable after) {
        final String old = listenerNode;
        listening = false;
        listenerNode = null;
        addingListener = false;
        LISTENING = "否";
        Runnable next = new Runnable() {
            @Override
            public void run() {
                if (after != null) after.run();
            }
        };
        if (old == null || messageApi == null) {
            next.run();
            return;
        }
        try {
            messageApi.removeListener(old)
                    .addOnSuccessListener(new OnSuccessListener<Void>() {
                        @Override
                        public void onSuccess(Void v) {
                            next.run();
                        }
                    })
                    .addOnFailureListener(new OnFailureListener() {
                        @Override
                        public void onFailure(Exception e) {
                            BridgeLog.add(BridgeService.this, "移除监听失败: " + shortErr(e));
                            next.run();
                        }
                    });
        } catch (Throwable t) {
            BridgeLog.add(this, "移除监听异常: " + shortErr(t));
            next.run();
        }
    }

    private void removeListener() {
        String old = listenerNode;
        listening = false;
        listenerNode = null;
        addingListener = false;
        LISTENING = "否";
        if (old == null || messageApi == null) return;
        try {
            messageApi.removeListener(old).addOnFailureListener(new OnFailureListener() {
                @Override
                public void onFailure(Exception e) {
                    BridgeLog.add(BridgeService.this, "移除监听失败: " + shortErr(e));
                }
            });
        } catch (Throwable ignored) {}
    }

    // ── 手环消息协议 ──────────────────────────────────────────────────

    private void handleIncoming(final String from, String text) {
        JSONObject req;
        try {
            req = new JSONObject(text);
        } catch (Throwable t) {
            BridgeLog.add(this, "收到非 JSON 消息: " + text);
            return;
        }
        final String id = req.optString("id", "");
        final String type = req.optString("type", "");
        if ("run".equals(type)) {
            final String cmd = req.optString("cmd", "");
            final String rid = id == null ? "" : id;
            ExecutorManager.Result cached = null;
            boolean duplicateInFlight = false;
            if (!rid.isEmpty()) {
                synchronized (runLock) {
                    cached = runDone.get(rid);
                    if (cached == null) {
                        if (runInFlight.contains(rid)) duplicateInFlight = true;
                        else runInFlight.add(rid);
                    }
                }
            }
            if (cached != null) {
                BridgeLog.add(this, "重复 run id=" + rid + "，重发缓存结果（不再执行）");
                sendRunReply(from, rid, cached);
                return;
            }
            if (duplicateInFlight) {
                BridgeLog.add(this, "重复 run id=" + rid + " 正在执行，忽略重复投递");
                return;
            }
            BridgeLog.add(this, "收到 run id=" + rid + " cmd=" + cmd);
            LAST_EVENT = "最近命令: " + cmd + "（id=" + rid + "）";
            exec.execute(new Runnable() {
                @Override
                public void run() {
                    ExecutorManager.Result r = null;
                    try {
                        r = ExecutorManager.execute(BridgeService.this, cmd, rid);
                    } catch (Throwable t) {
                        r = new ExecutorManager.Result();
                        r.ok = false;
                        r.exit = -2;
                        r.error = "执行异常: " + t;
                    } finally {
                        if (!rid.isEmpty()) {
                            synchronized (runLock) {
                                runInFlight.remove(rid);
                                if (r != null) runDone.put(rid, r);
                            }
                        }
                    }
                    BridgeLog.add(BridgeService.this, "执行完成 id=" + rid + " exit=" + r.exit
                            + (r.error.isEmpty() ? "" : " error=" + r.error));
                    sendRunReply(from, rid, r);
                }
            });
            return;
        }
        if ("status".equals(type)) {
            BridgeLog.add(this, "收到 status id=" + id);
            sendJson(from, buildStatus(id));
            return;
        }
        if ("bind".equals(type)) {
            BridgeLog.add(this, "收到 bind id=" + id + "（独立 App 直接信任同签名手环）");
            sendJson(from, buildBind(id));
            return;
        }
        // 快捷命令库：持久化只在手机端；手环打开快捷页时拉全量，手环上的增删改也回落到这里。
        if ("liblist".equals(type)) {
            sendJson(from, buildLibReply(id, "liblist", true, CommandStore.load(this)));
            return;
        }
        if ("libsave".equals(type)) {
            String itemId = req.optString("itemId", "");
            String name = req.optString("name", "");
            String cmd = req.optString("cmd", "");
            JSONArray arr = CommandStore.saveItem(this, itemId, name, cmd);
            BridgeLog.add(this, "收到 libsave id=" + itemId + " name=" + name
                    + " -> " + (arr == null ? "拒绝（空值/超限）" : "已保存，共 " + arr.length() + " 条"));
            sendJson(from, buildLibReply(id, "libsave", arr != null,
                    arr != null ? arr : CommandStore.load(this)));
            return;
        }
        if ("libdel".equals(type)) {
            String itemId = req.optString("itemId", "");
            JSONArray arr = CommandStore.delete(this, itemId);
            BridgeLog.add(this, "收到 libdel itemId=" + itemId + " -> 剩余 " + arr.length() + " 条");
            sendJson(from, buildLibReply(id, "libdel", true, arr));
            return;
        }
        BridgeLog.add(this, "收到未知类型 " + type + " id=" + id);
    }

    private JSONObject buildLibReply(String id, String type, boolean ok, JSONArray items) {
        JSONObject r = new JSONObject();
        try {
            r.put("v", 1);
            r.put("type", type);
            r.put("id", id);
            r.put("ok", ok);
            r.put("items", items == null ? new JSONArray() : items);
        } catch (Throwable ignored) {}
        return r;
    }

    private JSONObject buildStatus(String id) {
        JSONObject r = new JSONObject();
        try {
            r.put("v", 1);
            r.put("type", "status");
            r.put("id", id);
            r.put("ok", true);
            r.put("trusted", true);
            r.put("app", "velacmd-android");
        } catch (Throwable ignored) {}
        return r;
    }

    private JSONObject buildBind(String id) {
        JSONObject r = new JSONObject();
        try {
            r.put("v", 1);
            r.put("type", "bind");
            r.put("id", id);
            r.put("ok", true);
            r.put("trusted", true);
        } catch (Throwable ignored) {}
        return r;
    }

    private void sendRunReply(String from, String id, ExecutorManager.Result res) {
        JSONObject r = new JSONObject();
        try {
            r.put("v", 1);
            r.put("type", "run");
            r.put("id", id);
            r.put("ok", res.ok);
            r.put("exit", res.exit);
            r.put("out", res.out == null ? "" : res.out);
            if (res.error != null && !res.error.isEmpty()) r.put("error", res.error);
        } catch (Throwable ignored) {}
        sendJson(from, r);
    }

    private void sendJson(final String from, final JSONObject obj) {
        final String target = (from != null && !from.isEmpty()) ? from : nodeId;
        if (target == null || target.isEmpty() || messageApi == null) {
            BridgeLog.add(this, "回传失败: 无设备节点");
            return;
        }
        final String id = obj.optString("id", "");
        final String type = obj.optString("type", "");
        final byte[] bytes = obj.toString().getBytes(StandardCharsets.UTF_8);
        // SDK 的 Task/AIDL 调用统一在主线程发起，避免 binder 线程/后台线程差异。
        main.post(new Runnable() {
            @Override
            public void run() {
                sendAttempt(target, bytes, id, type, 0);
            }
        });
    }

    private void sendAttempt(final String target, final byte[] bytes,
                             final String id, final String type, final int attempt) {
        try {
            messageApi.sendMessage(target, bytes)
                    .addOnSuccessListener(new OnSuccessListener<Void>() {
                        @Override
                        public void onSuccess(Void v) {
                            BridgeLog.add(BridgeService.this, "回传成功 " + type + " id=" + id);
                        }
                    })
                    .addOnFailureListener(new OnFailureListener() {
                        @Override
                        public void onFailure(Exception e) {
                            BridgeLog.add(BridgeService.this, "回传失败 " + type + " id=" + id
                                    + "（第" + (attempt + 1) + "次）: " + shortErr(e));
                            if (attempt < 1) {
                                main.postDelayed(new Runnable() {
                                    @Override
                                    public void run() {
                                        sendAttempt(target, bytes, id, type, attempt + 1);
                                    }
                                }, 500);
                            }
                        }
                    });
        } catch (Throwable t) {
            BridgeLog.add(this, "回传异常 " + type + " id=" + id + ": " + shortErr(t));
            if (attempt < 1) {
                main.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        sendAttempt(target, bytes, id, type, attempt + 1);
                    }
                }, 500);
            }
        }
    }

    private static String shortErr(Throwable t) {
        if (t == null) return "unknown";
        String m = t.getMessage();
        return m == null || m.isEmpty() ? t.getClass().getSimpleName()
                : t.getClass().getSimpleName() + ": " + m;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
