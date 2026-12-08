package com.Braille;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ResultReceiver;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.SeekBar;
import android.widget.TextView;
import com.google.android.accessibility.talkback.appstore.PluginToolProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;

public final class AssistantTools implements PluginToolProvider {
    private volatile long generation;
    @Override public String catalog(Context context) {
        JSONArray tools = new JSONArray();
        tools.put(PluginToolProvider.tool("settings", "Đọc và đổi cài đặt bàn phím Braille", "label?:exact label from settings result; value?:boolean for switches or integer for sliders or string for text. Omit label to list all settings in all tabs. Uses existing controls and validation.", false));
        tools.put(PluginToolProvider.tool("action", "Thực hiện chức năng bàn phím Braille", "label:exact button label from settings result. Opens existing table, gesture, sound, vibration, voice, alphabet, emoji or calibration controls. Finish dialogs on screen.", false));
        tools.put(PluginToolProvider.tool("tables", "Đọc và chọn bảng Braille", "mode?:0..7 from result; enabled?:boolean. Omit mode to list tables and actual enabled state.", false));
        tools.put(PluginToolProvider.tool("table", "Chuyển bảng Braille", "operation:cycle|eight_dot|contractions|calibrate", false));
        return tools.toString();
    }
    @Override public void execute(Context context, String tool, String arguments, Consumer<String> completion) {
        try {
            if (tool.equals("tables")) {
                JSONObject args = new JSONObject(arguments);
                if (args.has("mode")) {
                    int mode = args.getInt("mode");
                    if (mode < 0 || mode >= TableMode.NAMES.length) throw new IllegalArgumentException("Không có bảng này");
                    if (mode == 0 && args.optBoolean("enabled", true)) {
                        TableMode.setEnabled(context, 1, false); TableMode.setEnabled(context, TableMode.GRADE3, false); TableMode.set(context, 0);
                    } else TableMode.setEnabled(context, mode, args.optBoolean("enabled", true));
                    BrailleKeyboardService.refreshFromAssistant();
                }
                JSONArray tables = new JSONArray();
                for(int mode = 0; mode < TableMode.NAMES.length; mode++) tables.put(new JSONObject().put("mode", mode).put("title", TableMode.NAMES[mode]).put("enabled", TableMode.isEnabled(context, mode)));
                completion.accept(PluginToolProvider.result("success", TableMode.describe(context), tables));
                return;
            }
            if (tool.equals("table")) {
                BrailleModuleActions actions = new BrailleModuleActions();
                String operation = new JSONObject(arguments).getString("operation");
                boolean success;
                switch(operation) {
                    case "cycle": success = actions.cycleBrailleTable(context); break;
                    case "eight_dot": success = actions.toggleBrailleEightDot(context); break;
                    case "contractions": success = actions.toggleBrailleContractions(context); break;
                    case "calibrate": success = actions.startBrailleOrderedCalibration(context); break;
                    default: throw new IllegalArgumentException("Thao tác Braille không hợp lệ");
                }
                completion.accept(PluginToolProvider.result(success ? "requires_ui" : "error", success ? "Đã gửi lệnh. Kiểm tra trạng thái bàn phím hoặc hoàn thành hiệu chuẩn" : "Bàn phím chưa sẵn sàng", null));
                return;
            }
            long token = ++generation;
            Intent intent = new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP)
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
        } catch (Exception error) { completion.accept(PluginToolProvider.result("error", error.getMessage(), null)); }
    }
    @Override public void cancel() { generation++; }
    private android.os.IBinder liveness(long token) {
        return new android.os.Binder() {
            @Override protected boolean onTransact(int code, android.os.Parcel data, android.os.Parcel reply, int flags) throws android.os.RemoteException {
                if (code != android.os.IBinder.FIRST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags);
                reply.writeNoException(); reply.writeInt(token == generation ? 1 : 0); return true;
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


    static void consume(MainActivity activity, Intent intent) {
        if (intent == null || !intent.hasExtra("assistant_tool")) return;
        String tool = intent.getStringExtra("assistant_tool");
        String arguments = intent.getStringExtra("assistant_arguments");
        ResultReceiver receiver = intent.getParcelableExtra("assistant_receiver");
        intent.removeExtra("assistant_tool");
        activity.getWindow().getDecorView().post(() -> {
            String result;
            try {
                if (!isActive(activity, intent)) return;
                JSONObject args = new JSONObject(arguments);
                List<View> controls = new ArrayList<>();
                collect(activity.getWindow().getDecorView(), controls);
                if (args.has("label")) {
                    String label = args.getString("label");
                    List<View> matches = new ArrayList<>();
                    for (View view : controls) if (label.equals(label(view))) matches.add(view);
                    if (matches.size() != 1) throw new IllegalArgumentException(matches.isEmpty() ? "Không tìm thấy tùy chọn này. Hãy đọc danh sách cài đặt trước" : "Có nhiều tùy chọn cùng tên. Hãy mở đúng nhóm trước");
                    View view = matches.get(0);
                    if (!view.isEnabled()) throw new IllegalArgumentException("Tùy chọn đang bị vô hiệu hóa");
                    if (tool.equals("action")) {
                        if (!view.performClick()) throw new IllegalArgumentException("Không thực hiện được tùy chọn");
                        result = PluginToolProvider.result("requires_ui", "Đã mở tùy chọn. Hoàn tất lựa chọn trên màn hình", null);
                        send(receiver, result); return;
                    }
                    if (args.has("value")) {
                        Object value = args.get("value");
                        if (view instanceof CompoundButton && value instanceof Boolean) ((CompoundButton)view).setChecked((Boolean)value);
                        else if (view instanceof SeekBar && value instanceof Number) {
                            SeekBar bar = (SeekBar)view; int number = ((Number)value).intValue();
                            if (((Number)value).doubleValue() != number) throw new IllegalArgumentException("Cần một số nguyên");
                            if (slider(bar) == null && (number < bar.getMin() || number > bar.getMax())) throw new IllegalArgumentException("Giá trị nằm ngoài giới hạn");
                            SliderSpec spec = slider(bar);
                            if (spec != null) {
                                if (number < spec.min || number > spec.max) throw new IllegalArgumentException("Giá trị nằm ngoài giới hạn");
                                spec.apply.accept(number); bar.setProgress(number - spec.min);
                            } else {
                                Bundle progress = new Bundle(); progress.putFloat(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, number);
                                if (!bar.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(), progress)) throw new IllegalArgumentException("Không cập nhật được giá trị");
                            }
                        } else if (view instanceof EditText && value instanceof String) ((EditText)view).setText((String)value);
                        else throw new IllegalArgumentException("Kiểu giá trị không phù hợp với tùy chọn");
                    }
                }
                JSONArray settings = new JSONArray();
                for (View view : controls) {
                    JSONObject item = new JSONObject().put("label", label(view));
                    if (view instanceof CompoundButton) item.put("type", "boolean").put("value", ((CompoundButton)view).isChecked());
                    else if (view instanceof SeekBar) {
                        SeekBar bar = (SeekBar)view; SliderSpec spec = slider(bar);
                        item.put("type", "integer").put("value", spec == null ? bar.getProgress() : spec.min + bar.getProgress()).put("min", spec == null ? bar.getMin() : spec.min).put("max", spec == null ? bar.getMax() : spec.max);
                        if (spec != null) item.put("unit", spec.unit);
                    }
                    else if (view instanceof EditText) item.put("type", "text").put("value", ((EditText)view).getText().toString());
                    else item.put("type", "action");
                    settings.put(item);
                }
                result = PluginToolProvider.result("success", "Đã đọc trạng thái các tùy chọn Braille", settings);
            } catch (Exception error) { result = PluginToolProvider.result("error", error.getMessage(), null); }
            send(receiver, result);
        });
    }
    private static void send(ResultReceiver receiver, String result) { if (receiver != null) { Bundle data = new Bundle(); data.putString("result", result); receiver.send(1, data); } }
    private static String label(View view) {
        if (view.getContentDescription() != null) return view.getContentDescription().toString();
        if (view instanceof TextView) { TextView text = (TextView)view; if (text instanceof EditText && text.getHint() != null) return text.getHint().toString(); return text.getText().toString(); }
        if (view.getParent() instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup)view.getParent();
            for (int i = parent.indexOfChild(view) - 1; i >= 0; i--) {
                View sibling = parent.getChildAt(i);
                if (sibling instanceof TextView && !((TextView)sibling).getText().toString().isEmpty()) return ((TextView)sibling).getText().toString();
            }
        }
        return "";
    }
    private static final int SLIDER_SPEC = 0x7f0b7f31;
    private static final class SliderSpec {
        final int min, max; final String unit; final Consumer<Integer> apply;
        SliderSpec(int min, int max, String unit, Consumer<Integer> apply) { this.min = min; this.max = max; this.unit = unit; this.apply = apply; }
    }
    private static SliderSpec slider(SeekBar bar) { Object value = bar.getTag(SLIDER_SPEC); return value instanceof SliderSpec ? (SliderSpec)value : null; }
    static void registerSlider(SeekBar bar, int min, int max, String unit, Consumer<Integer> apply) { bar.setTag(SLIDER_SPEC, new SliderSpec(min, max, unit, apply)); }
    private static void collect(View root, List<View> output) {
        if (root instanceof EditText && ((EditText)root).getTransformationMethod() instanceof android.text.method.PasswordTransformationMethod) return;
        if (root instanceof CompoundButton || root instanceof SeekBar || root instanceof EditText || root.isClickable() && root instanceof TextView) { if (!label(root).isEmpty()) output.add(root); }
        if (root instanceof ViewGroup) { ViewGroup group = (ViewGroup)root; for(int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), output); }
    }
}
