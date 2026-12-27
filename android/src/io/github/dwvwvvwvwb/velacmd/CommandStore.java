package io.github.dwvwvvwvwb.velacmd;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 快捷命令库：唯一持久化位置在手机 App（SharedPreferences）。
 * 手环端不落盘，每次进入快捷页通过 interconnect 拉取；手环上的增删改也回到这里落库。
 */
final class CommandStore {
    private static final String SP = "velacmd_lib";
    private static final String KEY = "items";
    private static final String KEY_CHANGED = "changed_at";

    static final int MAX_ITEMS = 20;
    static final int MAX_NAME = 16;
    static final int MAX_CMD = 512;
    // 整库 JSON 上限：避免 BLE 单次消息过大（手环端一次拿全量列表）。
    private static final int MAX_BYTES = 6000;

    private CommandStore() {}

    static synchronized String raw(Context c) {
        return c.getSharedPreferences(SP, Context.MODE_PRIVATE).getString(KEY, "[]");
    }

    static synchronized long changedAt(Context c) {
        return c.getSharedPreferences(SP, Context.MODE_PRIVATE).getLong(KEY_CHANGED, 0L);
    }

    static synchronized JSONArray load(Context c) {
        try {
            return new JSONArray(raw(c));
        } catch (Throwable t) {
            return new JSONArray();
        }
    }

    private static void save(Context c, JSONArray a) {
        c.getSharedPreferences(SP, Context.MODE_PRIVATE).edit()
                .putString(KEY, a.toString())
                .putLong(KEY_CHANGED, System.currentTimeMillis())
                .apply();
    }

    /**
     * 新增或更新一条。id 为空/未找到则新增；返回保存后的全量列表，失败返回 null。
     * 失败原因：名称或命令为空、超出单条长度、超出总条数或整库大小上限。
     */
    static synchronized JSONArray saveItem(Context c, String id, String name, String cmd) {
        name = clean(name, MAX_NAME);
        cmd = clean(cmd, MAX_CMD);
        if (name.isEmpty() || cmd.isEmpty()) return null;
        JSONArray a = load(c);
        boolean found = false;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            if (id != null && !id.isEmpty() && id.equals(o.optString("id"))) {
                try {
                    o.put("name", name);
                    o.put("cmd", cmd);
                } catch (Throwable ignored) {}
                found = true;
                break;
            }
        }
        if (!found) {
            if (a.length() >= MAX_ITEMS) return null;
            try {
                JSONObject o = new JSONObject();
                o.put("id", "c" + System.currentTimeMillis()
                        + Integer.toHexString((int) (Math.random() * 0xffff)));
                o.put("name", name);
                o.put("cmd", cmd);
                a.put(o);
            } catch (Throwable t) {
                return null;
            }
        }
        if (a.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_BYTES) {
            return null;
        }
        save(c, a);
        return a;
    }

    static synchronized JSONArray delete(Context c, String id) {
        JSONArray a = load(c);
        JSONArray b = new JSONArray();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            if (id != null && !id.isEmpty() && id.equals(o.optString("id"))) continue;
            b.put(o);
        }
        save(c, b);
        return b;
    }

    private static String clean(String s, int max) {
        if (s == null) return "";
        // 命令按单行处理：换行（手机输入法回车/粘贴折行）统一压成空格
        s = s.replace("\r\n", " ").replace("\n", " ").replace("\r", " ").trim();
        if (s.length() > max) s = s.substring(0, max);
        return s;
    }
}
