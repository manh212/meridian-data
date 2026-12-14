package com.ngocnhi.meridian;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ResultReceiver;
import com.google.android.accessibility.talkback.appstore.PluginToolProvider;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;

public final class AssistantTools implements PluginToolProvider {
    static final String ACTION = "com.ngocnhi.meridian.ASSISTANT_TOOL";
    private volatile long generation;
    @Override public String catalog(Context context) {
        if (!ReaderAccess.enabled(context)) return "[]";
        JSONArray tools = new JSONArray();
        tools.put(PluginToolProvider.tool("state", "Đọc toàn bộ bố cục Launcher", "{} -> apps(key,label,package), home/dock pages(index,name,items), folders(id,name,items), widgets and settings. Read IDs before changing.", false));
        tools.put(PluginToolProvider.tool("page", "Thêm, đổi tên, chuyển trang Launcher", "area:home|dock; operation:add|rename|select; page?:1-based integer; name?:string", false));
        tools.put(PluginToolProvider.tool("folder", "Tạo, đổi tên thư mục và sắp xếp ứng dụng", "operation:create|rename|put|remove; name?:string; folder?:id from state; app?:key from state; page?:1-based home page", false));
        tools.put(PluginToolProvider.tool("place", "Thêm hoặc di chuyển mục Launcher", "key:string from state; area:home|dock; page:1-based integer; position?:1-based integer; move?:boolean", false));
        tools.put(PluginToolProvider.tool("widget", "Đọc, thêm và điều khiển tiện ích Launcher", "operation:catalog|read|add|action; key?:widget key; page?:1-based home page; action?:exact action title from read. Actions opening dialogs return requires_ui; finish them on screen.", false));
        tools.put(PluginToolProvider.tool("settings", "Đọc hoặc đổi cài đặt Launcher", "key?:grid_mode|grid_cols|grid_rows|layout_locked|announce_single_page|home_greeting|show_unread_count|auto_add_new|universal_search|perm_in_actions; value?:boolean|integer|string. Omit key to read settings.", false));
        tools.put(PluginToolProvider.tool("delete", "Xóa trang, thư mục hoặc mục Launcher", "kind:page|folder|item; area?:home|dock; page?:1-based; folder?:id; key?:item key. Removes layout entries only, never uninstalls apps.", true));
        tools.put(PluginToolProvider.tool("open_settings", "Mở quản lý Launcher và sao lưu", "section:settings|backup|pages|widgets|default_home. System choices and file selection need UI.", false));
        return tools.toString();
    }
    @Override public void execute(Context context, String tool, String arguments, Consumer<String> completion) {
        if (!ReaderAccess.enabled(context)) { completion.accept(PluginToolProvider.result("error", ReaderAccess.MESSAGE, null)); return; }
        long token = ++generation;
        Intent intent = new Intent(ACTION).setClassName(context.getPackageName(), "com.google.android.accessibility.talkback.appstore.MeridianLauncherActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra("assistant_tool", tool).putExtra("assistant_arguments", arguments)
            .putExtra("assistant_token", java.util.UUID.randomUUID().toString())
            .putExtra("assistant_receiver", new ResultReceiver(new Handler(Looper.getMainLooper())) {
                @Override protected void onReceiveResult(int code, Bundle data) {
                    if (token == generation && data != null) completion.accept(data.getString("result", "{}"));
                }
            });
        Bundle live = new Bundle();
        live.putBinder("assistant_liveness", liveness(token));
        intent.putExtras(live);
        intent.putExtra("assistant_auth", secret(context));
        context.startActivity(intent);
    }
    @Override public void cancel() { generation++; }
    private android.os.IBinder liveness(long token) {
        return new android.os.Binder() {
            private final java.util.concurrent.atomic.AtomicBoolean available = new java.util.concurrent.atomic.AtomicBoolean(true);
            @Override protected boolean onTransact(int code, android.os.Parcel data, android.os.Parcel reply, int flags) throws android.os.RemoteException {
                if (code != android.os.IBinder.FIRST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags);
                reply.writeNoException(); reply.writeInt(token == generation && available.compareAndSet(true, false) ? 1 : 0); return true;
            }
        };
    }
    private static String secret(Context context) {
        android.content.SharedPreferences prefs = context.getSharedPreferences("assistant_tool_auth", Context.MODE_PRIVATE);
        String secret = prefs.getString("secret", null);
        if (secret == null) {
            secret = java.util.UUID.randomUUID().toString() + java.util.UUID.randomUUID().toString();
            if (!prefs.edit().putString("secret", secret).commit()) throw new IllegalStateException("Không tạo được phiên điều khiển công cụ");
        }
        return secret;
    }
    static boolean isActive(Context context, Intent intent) {
        String expected = context.getSharedPreferences("assistant_tool_auth", Context.MODE_PRIVATE).getString("secret", null);
        String supplied = intent.getStringExtra("assistant_auth");
        if (expected == null || supplied == null || !java.security.MessageDigest.isEqual(expected.getBytes(java.nio.charset.StandardCharsets.UTF_8), supplied.getBytes(java.nio.charset.StandardCharsets.UTF_8))) return false;
        android.os.IBinder live = intent.getExtras() == null ? null : intent.getExtras().getBinder("assistant_liveness");
        if (live == null) return false;
        android.os.Parcel input = android.os.Parcel.obtain(), output = android.os.Parcel.obtain();
        try {
            if (!live.transact(android.os.IBinder.FIRST_CALL_TRANSACTION, input, output, 0)) return false;
            output.readException(); return output.readInt() == 1;
        } catch (android.os.RemoteException error) { return false; }
        finally { input.recycle(); output.recycle(); }
    }

}
