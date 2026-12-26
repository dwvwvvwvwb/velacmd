package io.github.dwvwvvwvwb.bandcmd;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

/** 开机或覆盖安装后，如果用户之前启用了桥接服务，则自动拉起。 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) return;
        SharedPreferences p = context.getSharedPreferences(BridgeService.PREFS, Context.MODE_PRIVATE);
        if (!p.getBoolean(BridgeService.KEY_ENABLED, false)) return;
        try {
            Intent i = new Intent(context, BridgeService.class);
            i.setAction(BridgeService.ACTION_START);
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i);
            else context.startService(i);
        } catch (Throwable t) {
            BridgeLog.add(context, "开机自启失败: " + t);
        }
    }
}
