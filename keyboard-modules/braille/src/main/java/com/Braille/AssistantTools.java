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
        tools.put(PluginToolProvider.tool("table", "Chuyển bảng Braille", "operation:cycle|eight_dot|contractions|calibrate", false));
        return tools.toString();
    }
    @Override public void execute(Context context, String tool, String arguments, Consumer<String> completion) {
        try {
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
            context.startActivity(new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra("assistant_tool", tool).putExtra("assistant_arguments", arguments)
                .putExtra("assistant_token", java.util.UUID.randomUUID().toString())
                .putExtra("assistant_receiver", new ResultReceiver(new Handler(Looper.getMainLooper())) {
                    @Override protected void onReceiveResult(int code, Bundle data) {
                        if (token == generation && data != null) completion.accept(data.getString("result", "{}"));
                    }
                }));
        } catch (Exception error) { completion.accept(PluginToolProvider.result("error", error.getMessage(), null)); }
    }
    @Override public void cancel() { generation++; }

    static void consume(MainActivity activity, Intent intent) {
        if (intent == null || !intent.hasExtra("assistant_tool")) return;
        String tool = intent.getStringExtra("assistant_tool");
        String arguments = intent.getStringExtra("assistant_arguments");
        ResultReceiver receiver = intent.getParcelableExtra("assistant_receiver");
        intent.removeExtra("assistant_tool");
        activity.getWindow().getDecorView().post(() -> {
            String result;
            try {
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
                            if (number < bar.getMin() || number > bar.getMax()) throw new IllegalArgumentException("Giá trị nằm ngoài giới hạn");
                            bar.setProgress(number);
                        } else if (view instanceof EditText && value instanceof String) ((EditText)view).setText((String)value);
                        else throw new IllegalArgumentException("Kiểu giá trị không phù hợp với tùy chọn");
                    }
                }
                JSONArray settings = new JSONArray();
                for (View view : controls) {
                    JSONObject item = new JSONObject().put("label", label(view));
                    if (view instanceof CompoundButton) item.put("type", "boolean").put("value", ((CompoundButton)view).isChecked());
                    else if (view instanceof SeekBar) item.put("type", "integer").put("value", ((SeekBar)view).getProgress()).put("min", ((SeekBar)view).getMin()).put("max", ((SeekBar)view).getMax());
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
        return "";
    }
    private static void collect(View root, List<View> output) {
        if (root instanceof CompoundButton || root instanceof SeekBar || root instanceof EditText || root.isClickable() && root instanceof TextView) { if (!label(root).isEmpty()) output.add(root); }
        if (root instanceof ViewGroup) { ViewGroup group = (ViewGroup)root; for(int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), output); }
    }
}
