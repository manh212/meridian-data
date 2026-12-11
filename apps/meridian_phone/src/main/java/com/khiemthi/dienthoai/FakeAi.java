package com.khiemthi.dienthoai;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Dùng AI tích hợp của Meridian CHỈ Ở BƯỚC THIẾT KẾ KỊCH BẢN (trước cuộc gọi),
 * không gọi AI lúc đang nghe máy để cuộc gọi giả phản hồi tức thì và chạy 100% ngoại tuyến.
 */
final class FakeAi {
    private FakeAi() {}

    static final class GeneratedScript {
        String callerName = "";
        String opening = "";
        String silencePrompt = "";
        String fallbackPrompt = "";
        final List<FakeScript.Pair> pairs = new ArrayList<>();
    }

    /**
     * Nhờ AI Meridian thiết kế một kịch bản hội thoại tiếng Việt tự nhiên từ mô tả ngắn của người dùng.
     * Chạy đồng bộ trên luồng nền; trả về null nếu mất mạng hoặc AI không trả lời.
     */
    static GeneratedScript generateScript(Context c, String userRequest) {
        if (c == null || userRequest == null || userRequest.trim().isEmpty()) return null;
        String prompt = "Hãy thiết kế một kịch bản cuộc gọi điện thoại giả lập bằng tiếng Việt thật tự nhiên, đời thường "
                + "(văn nói ngắn gọn, KHÔNG dùng văn viết, KHÔNG dùng biểu tượng cảm xúc, KHÔNG dùng từ 'Hả?' đơn điệu).\n"
                + "Tình huống người dùng yêu cầu: " + userRequest.trim() + "\n\n"
                + "Chỉ trả về DUY NHẤT một đối tượng JSON hợp lệ (không giải thích thêm) theo đúng cấu trúc:\n"
                + "{\n"
                + "  \"caller_name\": \"Tên người gọi tự nhiên\",\n"
                + "  \"opening\": \"Câu mở đầu người gọi nói ngay khi bắt máy (1-2 câu ngắn)\",\n"
                + "  \"silence_prompt\": \"Câu hỏi lại lịch sự khi đầu dây bên kia im lặng\",\n"
                + "  \"fallback_prompt\": \"Câu tiếp mạch tự nhiên khi nghe chưa rõ ý (lịch sự, hợp ngữ cảnh)\",\n"
                + "  \"pairs\": [\n"
                + "    {\"heard\": \"từ khóa 1, từ khóa 2, cách nói đồng nghĩa\", \"reply\": \"Câu trả lời tự nhiên (1-2 câu)\", \"hangUp\": false}\n"
                + "  ]\n"
                + "}\n"
                + "Yêu cầu bắt buộc:\n"
                + "- Tạo 5 đến 7 mục trong pairs, bao phủ đủ các tình huống: chào/alo, hỏi lý do/chi tiết, đồng ý/vâng/dạ/ok (hangUp=true), bận/từ chối/hẹn lại, và chào kết thúc (hangUp=true).\n"
                + "- Mỗi trường heard có ít nhất 3 đến 6 cách nói đồng nghĩa phổ biến cách nhau bằng dấu phẩy.";

        String raw = PhoneHost.askAiTextSync(c, prompt, 25_000L);
        if (raw == null || raw.trim().isEmpty()) return null;
        return parseJson(raw);
    }

    private static GeneratedScript parseJson(String raw) {
        try {
            String cleaned = raw.trim();
            int start = cleaned.indexOf('{');
            int end = cleaned.lastIndexOf('}');
            if (start < 0 || end <= start) return null;
            JSONObject obj = new JSONObject(cleaned.substring(start, end + 1));
            GeneratedScript out = new GeneratedScript();
            out.callerName = cleanSpoken(obj.optString("caller_name", ""));
            out.opening = cleanSpoken(obj.optString("opening", ""));
            out.silencePrompt = cleanSpoken(obj.optString("silence_prompt", ""));
            out.fallbackPrompt = cleanSpoken(obj.optString("fallback_prompt", ""));
            JSONArray arr = obj.optJSONArray("pairs");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject item = arr.optJSONObject(i);
                    if (item == null) continue;
                    String heard = item.optString("heard", "").trim();
                    String reply = cleanSpoken(item.optString("reply", ""));
                    boolean hangUp = item.optBoolean("hangUp", false);
                    if (!heard.isEmpty() && !reply.isEmpty()) {
                        out.pairs.add(new FakeScript.Pair(heard, reply, hangUp));
                    }
                }
            }
            if (out.pairs.isEmpty() && out.opening.isEmpty()) return null;
            return out;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Trả lời dự phòng ngắn gọn bằng AI khi người dùng hỏi/nói câu nằm ngoài kịch bản mẫu.
     * Chạy trên luồng nền với thời gian chờ ngắn; trả về null nếu mất mạng hoặc quá thời gian.
     */
    static String replyInCall(Context c, String callerName, String opening, String userSaid) {
        if (c == null || userSaid == null || userSaid.trim().isEmpty()) return null;
        String who = (callerName == null || callerName.trim().isEmpty()) ? "người gọi" : callerName.trim();
        String ctxLine = (opening == null || opening.trim().isEmpty()) ? "" : ("Ngữ cảnh cuộc gọi: " + opening.trim() + "\n");
        String prompt = "Bạn đang đóng vai \"" + who + "\" trong một cuộc gọi điện thoại tiếng Việt đời thường.\n"
                + ctxLine
                + "Đầu dây bên kia vừa nói: \"" + userSaid.trim() + "\"\n"
                + "Hãy trả lời thật tự nhiên bằng đúng 1 câu văn nói ngắn gọn (tối đa 22 từ), không dùng ký tự đặc biệt, không giải thích, không đóng mở ngoặc.";
        String raw = PhoneHost.askAiTextSync(c, prompt, 4_500L);
        String cleaned = cleanSpoken(raw);
        if (cleaned.isEmpty()) return null;
        if (cleaned.length() > 160) {
            int dot = cleaned.indexOf('.');
            if (dot > 15 && dot < 150) cleaned = cleaned.substring(0, dot + 1);
            else cleaned = cleaned.substring(0, 155).trim();
        }
        return cleaned;
    }

    private static String cleanSpoken(String s) {
        if (s == null) return "";
        return s.replaceAll("[*_#`>]+", " ").replaceAll("\\s+", " ").trim();
    }
}
