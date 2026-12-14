package com.audiobook.blind;

import android.content.Context;
import android.os.Bundle;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import com.google.android.accessibility.talkback.appstore.PluginToolProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Cung cấp các công cụ của Đọc Báo cho Trợ lý Meridian và các ứng dụng khác trong hệ sinh thái
 * (dùng chung giọng đọc online AI Dancing / ZeroTTS / Giọng Trợ lý, xuất MP3, đọc tin nóng, phát bản tin).
 */
public final class DocBaoToolProvider implements PluginToolProvider {
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();

    public DocBaoToolProvider() {}

    @Override
    public String catalog(Context context) {
        JSONArray tools = new JSONArray();
        try {
            tools.put(PluginToolProvider.tool(
                    "list_online_voices",
                    "Đọc Báo: Liệt kê giọng đọc online đã cấu hình và có sẵn",
                    "{}",
                    false));
            tools.put(PluginToolProvider.tool(
                    "synthesize_online_voice",
                    "Đọc Báo: Mở yêu cầu tạo WAV hoặc MP3 theo giọng đã đặt trong Cài đặt",
                    "text:string; service?:string (aidancing|zerotts|meridian_assistant); voice_id?:string; format?:string (wav|mp3); title?:string",
                    true));
            tools.put(PluginToolProvider.tool(
                    "read_text_in_player",
                    "Đọc Báo: Mở và đọc văn bản dài bằng trình phát Đọc Báo (hỗ trợ giọng online và xuất MP3)",
                    "text:string; title?:string",
                    true));
            tools.put(PluginToolProvider.tool(
                    "read_hot_news",
                    "Đọc Báo: Đọc tóm tắt tin nóng mới nhất và số bản tin chưa nghe",
                    "{}",
                    true));
            tools.put(PluginToolProvider.tool(
                    "read_latest_bulletin",
                    "Đọc Báo: Phát bản tin tổng hợp mới nhất",
                    "{}",
                    true));
        } catch (Throwable ignored) { }
        return tools.toString();
    }

    @Override
    public void execute(Context context, String tool, String arguments, Consumer<String> completion) {
        if (!ReaderAccess.enabled(context)) {
            completion.accept(PluginToolProvider.result("error", ReaderAccess.MESSAGE, null));
            return;
        }
        WORKER.execute(() -> {
            if (!ReaderAccess.enabled(context)) {
                completion.accept(PluginToolProvider.result("error", ReaderAccess.MESSAGE, null));
                return;
            }
            try {
                Online.init(context);
                JSONObject args = arguments == null || arguments.trim().isEmpty()
                        ? new JSONObject()
                        : new JSONObject(arguments);
                switch (tool) {
                    case "list_online_voices":
                        completion.accept(handleListVoices(context));
                        break;
                    case "synthesize_online_voice":
                        completion.accept(handleSynthesize(context, args));
                        break;
                    case "read_text_in_player":
                        completion.accept(handleReadTextInPlayer(context, args));
                        break;
                    case "read_hot_news":
                        completion.accept(handleReadHotNews(context));
                        break;
                    case "read_latest_bulletin":
                        completion.accept(handleReadLatestBulletin(context));
                        break;
                    default:
                        completion.accept(PluginToolProvider.result("error", "Không hỗ trợ công cụ: " + tool, null));
                }
            } catch (Throwable t) {
                completion.accept(PluginToolProvider.result("error",
                        "Chưa thực hiện được tác vụ Đọc Báo. Hãy thử lại.", null));
            }
        });
    }

    private static String handleListVoices(Context context) throws Exception {
        Prefs prefs = new Prefs(context);
        JSONArray configured = new JSONArray();
        for (Prefs.Voice v : prefs.voices()) {
            configured.put(new JSONObject()
                    .put("service", v.service)
                    .put("id", v.id)
                    .put("name", v.name)
                    .put("on", v.on));
        }
        JSONObject data = new JSONObject()
                .put("online_enabled", prefs.online())
                .put("engine", prefs.engine())
                .put("assistant_available", Online.isAssistantAvailable(context))
                .put("configured_voices", configured);
        return PluginToolProvider.result("success",
                "Đọc Báo có " + configured.length() + " giọng online đã cấu hình.", data);
    }

    private static String handleSynthesize(Context context, JSONObject args) throws Exception {
        String format = args.optString("format", "wav").trim().toLowerCase(Locale.ROOT);
        if (!"wav".equals(format) && !"mp3".equals(format))
            return PluginToolProvider.result("error", "Chỉ hỗ trợ WAV và MP3.", null);
        return openDocument(context, args, format);
    }

    private static String handleReadTextInPlayer(Context context, JSONObject args) throws Exception {
        return openDocument(context, args, "");
    }

    private static String openDocument(Context context, JSONObject args, String format) throws Exception {
        String text = args.optString("text", "").trim();
        if (text.isEmpty()) return PluginToolProvider.result("error", "Thiếu văn bản cần đọc.", null);
        if (text.length() > DocumentRequest.LIMIT)
            return PluginToolProvider.result("error", DocumentRequest.TOO_LONG, null);
        Bundle extras = new Bundle();
        extras.putString(DocBaoHost.EXTRA_SCREEN, DocBaoActivity.class.getName());
        extras.putString(DocBaoHost.EXTRA_CUSTOM_TITLE, DocumentRequest.title(args.optString("title", "")));
        extras.putString(DocBaoHost.EXTRA_CUSTOM_TEXT, text);
        if (!format.isEmpty()) {
            String service = args.optString("service", "").trim();
            String id = args.optString("voice_id", "").trim();
            if ((!service.isEmpty() || !id.isEmpty()) && DocumentRequest.selected(new Prefs(context), service, id) == null)
                return PluginToolProvider.result("error", "Giọng chưa được bật. Hãy chọn giọng trong Đọc Báo rồi thử lại.", null);
            extras.putString(DocumentRequest.FORMAT, format);
            extras.putString(DocumentRequest.SERVICE, service);
            extras.putString(DocumentRequest.VOICE, id);
        }
        if (!PluginHostBridge.launchProxyActivity(context, DocBaoHost.PLUGIN_ID,
                DocBaoRouterActivity.class.getName(), extras, false))
            return PluginToolProvider.result("error", "Chưa mở được Đọc Báo.", null);
        return format.isEmpty()
                ? PluginToolProvider.result("success", "Đã chuyển văn bản đến Đọc Báo.", null)
                : PluginToolProvider.result("pending", "Bấm Tạo tệp trong Đọc Báo để lưu âm thanh.", null);
    }

    private static String handleReadHotNews(Context context) throws Exception {
        List<Hot.Entry> hot = Hot.entries(context);
        List<Daily.Bulletin> unheard = Daily.unheard(context);
        JSONArray items = new JSONArray();
        StringBuilder sb = new StringBuilder();
        int start = Math.max(0, hot.size() - 5);
        for (int i = hot.size() - 1; i >= start; i--) {
            Hot.Entry e = hot.get(i);
            if (e == null || e.story == null) continue;
            items.put(new JSONObject()
                    .put("title", e.story.title)
                    .put("source", e.story.source)
                    .put("url", e.story.url));
            if (sb.length() > 0) sb.append(" ");
            sb.append(e.story.title).append(" (").append(e.story.source).append(").");
        }
        if (unheard.size() > 0) {
            if (sb.length() > 0) sb.append(" ");
            sb.append("Có ").append(unheard.size()).append(" bản tin chưa nghe.");
        }
        String msg = sb.length() == 0 ? "Hiện chưa có tin nóng mới." : sb.toString();
        JSONObject data = new JSONObject()
                .put("unheard_count", unheard.size())
                .put("hot_items", items);
        return PluginToolProvider.result("success", msg, data);
    }

    private static String handleReadLatestBulletin(Context context) throws Exception {
        List<Daily.Bulletin> all = Daily.list(context);
        if (all.isEmpty()) {
            return PluginToolProvider.result("error", "Chưa có bản tin tổng hợp nào.", null);
        }
        Daily.Bulletin latest = all.get(0);
        NewsService.Program prog = Daily.program(context, latest);
        NewsService.start(context, prog);
        JSONObject data = new JSONObject().put("title", latest.title);
        return PluginToolProvider.result("success", "Đang phát bản tin: " + latest.title, data);
    }
}
