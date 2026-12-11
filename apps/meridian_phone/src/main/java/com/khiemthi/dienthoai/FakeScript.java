package com.khiemthi.dienthoai;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Hệ thống Kịch bản thông minh cho Trợ lý cuộc gọi giả:
 * - Chạy 100% ngoại tuyến lúc đang nghe máy (phản hồi tức thì, không trễ mạng).
 * - Có 10 kịch bản mẫu đời thường tiếng Việt tự nhiên, kèm câu mở đầu và nhánh trả lời phong phú.
 * - Xử lý tự nhiên khi nghe chưa rõ (xoay vòng câu tiếp mạch lịch sự, không lặp "Hả?" đơn điệu)
 *   và tự hiểu các ý đồng ý / cảm ơn / chào tạm biệt phổ thông.
 */
final class FakeScript {
    private FakeScript() {}

    static final int ONLY_LINES = 0, SCRIPT = 1;
    static final String[] MODE_NAMES = {"Chỉ nói", "Kịch bản thông minh"};

    /** Một cặp hỏi đáp trong kịch bản. */
    static final class Pair {
        String heard = "", reply = "";
        int line;
        boolean hangUp;
        Pair() {}
        Pair(String heard, String reply) { this.heard = heard; this.reply = reply; }
        Pair(String heard, String reply, boolean hangUp) { this(heard, reply); this.hangUp = hangUp; }
    }

    /** Một kịch bản mẫu đầy đủ. */
    static final class Template {
        final String title;
        final String callerName;
        final String opening;
        final String silencePrompt;
        final String fallbackPrompt;
        final List<Pair> pairs;

        Template(String title, String callerName, String opening, String silencePrompt, String fallbackPrompt, List<Pair> pairs) {
            this.title = title;
            this.callerName = callerName;
            this.opening = opening;
            this.silencePrompt = silencePrompt;
            this.fallbackPrompt = fallbackPrompt;
            this.pairs = pairs;
        }
    }

    /** Câu tiếp mạch tự nhiên khi chưa bắt trúng từ khóa (xoay vòng, không đơn điệu). */
    private static final String[] NATURAL_FALLBACKS = {
            "À, bên này sóng hơi chập chờn một chút, bạn nhắc lại giúp mình nhé.",
            "Mình nghe hơi rè, ý bạn là đồng ý luôn hay để lát nữa trao đổi thêm?",
            "Xin lỗi, đường truyền vừa hơi bị ngắt quãng, bạn nói lại câu vừa rồi được không?",
            "Ừm, mình nghe chưa rõ hẳn, nhưng thôi để cho tiện thì lát mình nhắn thêm chi tiết qua tin nhắn nhé."
    };

    /** Câu hỏi lại tự nhiên khi đầu dây bên kia im lặng. */
    private static final String[] NATURAL_SILENCES = {
            "Alo, bạn vẫn đang nghe máy chứ?",
            "Alo, bên bạn có nghe rõ mình nói không đấy?",
            "Chắc bên bạn sóng yếu hoặc đang bận rồi, vậy có gì lát nữa mình gọi lại sau nhé."
    };

    static String naturalFallback(String custom, int missCount) {
        if (missCount == 0 && custom != null && !custom.trim().isEmpty()) {
            return custom.trim();
        }
        int idx = Math.max(0, missCount) % NATURAL_FALLBACKS.length;
        return NATURAL_FALLBACKS[idx];
    }

    static String naturalSilence(String custom, int silenceCount) {
        if (silenceCount <= 1 && custom != null && !custom.trim().isEmpty()) {
            return custom.trim();
        }
        int idx = Math.min(Math.max(0, silenceCount - 1), NATURAL_SILENCES.length - 1);
        return NATURAL_SILENCES[idx];
    }

    /** Chuyển chữ thường, bỏ dấu câu, tùy chọn bỏ dấu tiếng Việt. */
    static String normalize(String s, boolean marks) {
        if (s == null) return "";
        String t = s.toLowerCase(new Locale("vi"));
        if (!marks) {
            t = t.replace('đ', 'd');
            t = Normalizer.normalize(t, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        } else {
            t = Normalizer.normalize(t, Normalizer.Form.NFC);
        }
        t = t.replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        return t;
    }

    /** Tách danh sách cụm từ khóa đồng nghĩa. */
    static List<String> phrases(String heard) {
        List<String> out = new ArrayList<>();
        if (heard == null) return out;
        for (String p : heard.split("[,;/\\n|]+| hoặc ")) {
            if (!normalize(p, true).isEmpty()) out.add(p.trim());
        }
        return out;
    }

    /** Tính điểm khớp giữa một cụm từ khóa và câu người dùng nói. */
    static int score(String phrase, String said) {
        int best = 0;
        boolean plain = normalize(said, true).equals(normalize(said, false));
        for (int pass = 0; pass < (plain ? 2 : 1); pass++) {
            boolean marks = pass == 0;
            String p = normalize(phrase, marks), s = normalize(said, marks);
            if (p.isEmpty() || s.isEmpty()) continue;
            int len = p.replace(" ", "").length();
            if ((" " + s + " ").contains(" " + p + " ")) best = Math.max(best, len * (marks ? 40 : 30));
            else {
                Set<String> words = new HashSet<>(Arrays.asList(s.split(" ")));
                boolean all = true;
                for (String w : p.split(" ")) if (!words.contains(w)) { all = false; break; }
                if (all) best = Math.max(best, len * (marks ? 20 : 10));
            }
        }
        return best;
    }

    static int match(List<Pair> pairs, List<String> heard) {
        return match(pairs, heard, -1);
    }

    /**
     * Tìm cặp câu khớp nhất. Nếu có nhiều cặp cùng khớp, giảm nhẹ điểm cặp vừa mới dùng ngay trước đó
     * để cuộc trò chuyện không bị lặp lại một câu cứng nhắc.
     */
    static int match(List<Pair> pairs, List<String> heard, int lastIndex) {
        int best = -1, bestScore = 0;
        for (String said : heard) {
            for (int i = 0; i < pairs.size(); i++) {
                for (String p : phrases(pairs.get(i).heard)) {
                    int sc = score(p, said);
                    if (sc > 0 && i == lastIndex) sc = Math.max(1, sc / 2);
                    if (sc > bestScore) { bestScore = sc; best = i; }
                }
            }
            if (best >= 0) return best;
        }
        return best;
    }

    /**
     * Phản hồi thông minh cho các câu đồng ý, cảm ơn, bận hoặc tạm biệt phổ thông
     * khi kịch bản riêng không liệt kê rõ từ khóa đó.
     */
    static Pair universalReply(List<String> heard) {
        if (heard == null || heard.isEmpty()) return null;
        List<Pair> common = Arrays.asList(
                new Pair("tạm biệt, bye, chào nhé, chào anh, chào chị, chào mẹ, cúp máy nhé, thôi nhé",
                        "Ừ, vậy nhé, có gì cứ nhắn mình. Chào bạn nhé.", true),
                new Pair("cảm ơn, cám ơn, cảm ơn nhiều",
                        "Không có gì đâu, có việc gì cứ gọi mình nhé. Vậy mình cúp máy đây.", true),
                new Pair("đồng ý, nhất trí, ok luôn, được rồi, vâng ạ, dạ vâng, tôi biết rồi, em biết rồi, mình biết rồi",
                        "Tốt quá, nhất trí vậy nhé. Vậy mình không làm phiền thêm nữa, chào bạn.", true),
                new Pair("đợi chút, chờ chút, đợi tí, chờ một lát, mấy phút nữa",
                        "Ừ, không sao đâu, bạn cứ thong thả rồi báo mình nhé."),
                new Pair("đang bận, bận rồi, chút nữa gọi lại, lát gọi lại",
                        "À thế à, vậy bạn cứ làm việc đi, lát rảnh gọi lại cho mình cũng được nhé.", true)
        );
        int idx = match(common, heard, -1);
        return idx >= 0 ? common.get(idx) : null;
    }

    // ---------- 10 kịch bản mẫu đời thường tiếng Việt ----------

    static final String[] TEMPLATE_NAMES = {
            "1. Sếp gọi gấp về công ty (Thoát cuộc hẹn)",
            "2. Mẹ gọi nhắc về ăn cơm tối",
            "3. Shipper gọi báo giao hàng trước cổng",
            "4. Người nhà báo có việc gấp cần về ngay",
            "5. Bạn thân rủ đi cà phê cuối tuần",
            "6. Nhắc uống thuốc (có hỏi xác nhận)",
            "7. Phòng khám gọi xác nhận lịch tái khám",
            "8. Đồng nghiệp hỏi gấp tài liệu / báo cáo",
            "9. Thợ sửa điều hòa / điện nước báo sắp qua",
            "10. Người quen báo đã tới điểm hẹn đón"
    };

    static Template templateFull(int i) {
        switch (i) {
            case 0:
                return new Template(
                        TEMPLATE_NAMES[0],
                        "Sếp Minh",
                        "Alo, em đang ở đâu đấy? Anh có việc gấp ở công ty cần em hỗ trợ ngay.",
                        "Alo, em có nghe rõ anh nói không đấy?",
                        "Ừ, anh nghe hơi rè, nhưng tóm lại khách đối tác đến sớm hơn lịch, em thu xếp về công ty ngay giúp anh nhé.",
                        Arrays.asList(
                                new Pair("alo, a lô, dạ em nghe, vâng em nghe, nghe đây", "Em đang ở ngoài hay ở nhà đấy? Bên đối tác vừa tới sớm hơn dự kiến."),
                                new Pair("chuyện gì, việc gì, có gì, sao thế, gấp không", "Khách bên đối tác tới sớm để chốt hợp đồng, chỉ có em nắm rõ số liệu thôi. Em qua ngay được không?"),
                                new Pair("đang ở ngoài, quán, cà phê, đi ăn, đang họp, ở nhà", "Ừ, em xin phép về trước đi nhé, khoảng mười lăm hai mươi phút nữa có mặt ở văn phòng giúp anh."),
                                new Pair("đồng ý, được, vâng, dạ, ok, em về ngay, em qua ngay, biết rồi", "Tốt quá, cảm ơn em nhé. Em đi cẩn thận, tới nơi gọi anh luôn.", true),
                                new Pair("bận, không được, chưa về được, hơi khó", "Anh biết em đang bận nhưng ca này gấp thật, em cố gắng sắp xếp qua sớm nhất có thể giúp anh nhé."),
                                new Pair("mấy giờ, bao lâu, ở đâu", "Ngay bây giờ luôn em ạ, họp ở phòng tầng ba nhé. Em qua ngay đi.")
                        ));
            case 1:
                return new Template(
                        TEMPLATE_NAMES[1],
                        "Mẹ",
                        "Alo con à, con đang ở đâu đấy? Tối nay có về nhà ăn cơm không?",
                        "Alo con ơi, sao im thế, vẫn nghe mẹ nói chứ?",
                        "Ừ thôi nghe hơi nhỏ, nhưng mẹ nấu xong hết rồi, con thu xếp về sớm ăn cho nóng nhé.",
                        Arrays.asList(
                                new Pair("alo, a lô, dạ mẹ, con đây, con nghe", "Mấy giờ con về thế? Cả nhà đang đợi con về ăn cơm đây."),
                                new Pair("nấu gì, món gì, ăn gì, có món gì", "Hôm nay mẹ nấu canh chua cá lóc với thịt kho tiêu, toàn món con thích đấy."),
                                new Pair("đang về, sắp về, về ngay, đang trên đường, chút nữa về", "Ừ, đi đường nhớ cẩn thận nhé, về tới nơi rửa tay rồi vào ăn luôn.", true),
                                new Pair("ăn ngoài, bận, không về, về muộn, làm thêm, họp", "Thế à, làm gì thì làm cũng phải ăn uống đầy đủ nhé, đừng bỏ bữa đấy. Mẹ để phần thức ăn trong tủ lạnh cho."),
                                new Pair("vâng, dạ, đồng ý, biết rồi, cảm ơn mẹ, ok", "Ừ, thế nhé con, mẹ cúp máy dọn cơm đây.", true)
                        ));
            case 2:
                return new Template(
                        TEMPLATE_NAMES[2],
                        "Shipper Giao Hàng",
                        "Alo anh ơi, em bên giao hàng đây ạ. Em có đơn hàng tới địa chỉ nhà mình, anh có nhà không ạ?",
                        "Alo anh ơi, anh còn trên máy không ạ?",
                        "Dạ sóng hơi yếu một chút, em đang đứng ngay đầu cổng nhà mình rồi, anh ra nhận giúp em nhé.",
                        Arrays.asList(
                                new Pair("alo, a lô, nghe đây, ừ, ai đấy", "Dạ em giao đơn hàng đặt online ạ. Em đang đứng ngay trước cổng, anh ra lấy giúp em nhé."),
                                new Pair("đơn gì, hàng gì, bao nhiêu tiền, có thu tiền không, cod", "Dạ đơn này đã thanh toán trước rồi ạ, không thu thêm tiền đâu, anh chỉ cần ra nhận thôi ạ."),
                                new Pair("ra ngay, đợi chút, chờ tí, xuống ngay, năm phút", "Dạ vâng, em đứng chờ anh ngay ngoài cổng nhé, anh cứ thong thả ra ạ.", true),
                                new Pair("gửi bảo vệ, để trước cửa, gửi hàng xóm, không có nhà, đi vắng", "Dạ được ạ, thế em gửi lại chỗ bảo vệ rồi chụp ảnh gửi qua tin nhắn cho anh nhé."),
                                new Pair("ok, đồng ý, cảm ơn, vâng, được rồi, cám ơn", "Dạ em cảm ơn anh nhiều ạ, em chào anh.", true)
                        ));
            case 3:
                return new Template(
                        TEMPLATE_NAMES[3],
                        "Anh Hai",
                        "Alo, em đang ở đâu thế? Về nhà gấp một chút đi, ở nhà đang có chút việc cần em xử lý ngay.",
                        "Alo, em nghe rõ anh nói không?",
                        "Ừ, nói ngắn gọn là nhà đang có việc gấp cần em có mặt, em xin phép về ngay nhé.",
                        Arrays.asList(
                                new Pair("chuyện gì, việc gì, có sao không, ai làm sao, sao thế", "Không nguy hiểm đâu nhưng cần giấy tờ và chìa khóa em đang giữ, mọi người đang đợi ở nhà rồi."),
                                new Pair("đang bận, đang ở ngoài, đang họp, quán, xa lắm", "Em thông cảm xin phép về trước đi, khoảng mười lăm phút nữa về tới nơi giúp anh là được."),
                                new Pair("về ngay, được, đồng ý, ok, vâng, dạ, biết rồi", "Ừ nhanh lên nhé, về gần tới cổng thì gọi anh ra mở cửa.", true),
                                new Pair("không về được, lâu lắm, chút nữa", "Cố gắng thu xếp sớm nhất giúp anh nhé, có gì nhắn anh biết giờ em về.", true)
                        ));
            case 4:
                return new Template(
                        TEMPLATE_NAMES[4],
                        "Minh Bạn Thân",
                        "Alo, lâu quá không thấy tăm hơi đâu thế! Dạo này công việc với sức khỏe ổn không?",
                        "Alo, vẫn nghe tao nói đấy chứ?",
                        "À sóng hơi chập chờn, ý tao là cuối tuần này rảnh thì anh em mình ra quán cũ ngồi cà phê tí nhé.",
                        Arrays.asList(
                                new Pair("khỏe, ổn, bình thường, vẫn thế, tốt", "Thế thì ngon rồi. Cuối tuần này mày có rảnh không, ra quán cũ làm ly cà phê nói chuyện chơi."),
                                new Pair("mệt, bận lắm, hơi căng, nhiều việc", "Thế lại càng phải ra ngoài hít thở tí cho đỡ căng thẳng. Sáng chủ nhật đi cà phê một lúc nhé."),
                                new Pair("mấy giờ, ở đâu, quán nào, khi nào", "Khoảng chín giờ sáng chủ nhật, ngay quán quen đầu phố cũ nhé."),
                                new Pair("đồng ý, ok, đi luôn, nhất trí, được đấy, chốt", "Tuyệt vời, chốt kèo sáng chủ nhật nhé. Thôi tao làm việc tiếp đây, hẹn cuối tuần!", true),
                                new Pair("bận, không đi được, để dịp khác, tuần sau", "Tiếc thế, thôi không sao, hôm nào mày rảnh cứ nhắn tao trước là được. Chào mày nhé.", true)
                        ));
            case 5:
                return new Template(
                        TEMPLATE_NAMES[5],
                        "Nhắc Uống Thuốc",
                        "Xin chào, đã đến giờ uống thuốc của bạn rồi. Bạn đã uống thuốc chưa?",
                        "Alo, bạn vẫn đang nghe máy chứ? Bạn đã uống thuốc chưa?",
                        "Mình nghe chưa rõ lắm, bạn nói giúp mình là đã uống rồi hay chưa uống nhé.",
                        Arrays.asList(
                                new Pair("uống rồi, xong rồi, vừa uống, đã uống, rồi", "Rất tốt, bạn nhớ uống thêm một cốc nước ấm và nghỉ ngơi nhé. Chúc bạn nhiều sức khỏe!", true),
                                new Pair("chưa, quên, chưa uống, sắp uống, đợi chút, tí nữa", "Vậy bạn đi lấy nước uống thuốc ngay bây giờ nhé, đừng để quên quá giờ. Chốc nữa nhớ kiểm tra lại đấy."),
                                new Pair("đồng ý, vâng, dạ, ok, cảm ơn, biết rồi", "Tốt quá, vậy bạn uống thuốc ngay nhé. Mình chào bạn.", true),
                                new Pair("thuốc gì, mấy viên, uống thế nào", "Bạn kiểm tra đúng liều thuốc theo đơn bác sĩ cho khung giờ hiện tại và uống sau ăn nếu cần nhé.")
                        ));
            case 6:
                return new Template(
                        TEMPLATE_NAMES[6],
                        "Phòng Khám Đa Khoa",
                        "Xin chào anh chị, em gọi từ phòng khám để xác nhận lịch hẹn tái khám vào ngày mai ạ.",
                        "Alo, anh chị còn trên máy không ạ?",
                        "Dạ đường truyền hơi nhỏ, em xin xác nhận lại là anh chị vẫn đến khám đúng giờ hẹn ngày mai phải không ạ?",
                        Arrays.asList(
                                new Pair("mấy giờ, khi nào, ở đâu, phòng nào", "Dạ lịch hẹn của anh chị vào lúc chín giờ sáng mai tại phòng khám tầng hai ạ. Anh chị nhớ mang theo sổ khám cũ nhé."),
                                new Pair("đồng ý, xác nhận, đúng rồi, vâng, dạ, ok, tôi đến", "Dạ vâng, em đã xác nhận lịch hẹn cho anh chị rồi ạ. Hẹn gặp anh chị sáng mai, em chào anh chị.", true),
                                new Pair("đổi lịch, dời lịch, bận, hủy, không đi được", "Dạ không sao ạ, anh chị muốn chuyển sang buổi chiều hay sang tuần sau để em ghi nhận lại ạ?"),
                                new Pair("buổi chiều, tuần sau, thứ hai, hôm khác", "Dạ em đã ghi chú yêu cầu đổi lịch của anh chị, lễ tân sẽ nhắn tin xác nhận khung giờ mới ạ. Em cảm ơn.", true)
                        ));
            case 7:
                return new Template(
                        TEMPLATE_NAMES[7],
                        "Lan Đồng Nghiệp",
                        "Alo, cậu có đang ngồi máy tính không? Cho mình hỏi nhanh file báo cáo tuần này gửi vào nhóm nào thế?",
                        "Alo, cậu nghe thấy mình nói không?",
                        "Ừ nghe hơi rè một chút, thôi nếu cậu đang bận ngoài đường thì lát về nhắn mình tên thư mục cũng được nhé.",
                        Arrays.asList(
                                new Pair("alo, ừ, nghe đây, chuyện gì, file nào", "File báo cáo tổng hợp tháng ấy, sếp vừa hỏi mà mình tìm trong thư mục chung chưa thấy."),
                                new Pair("đang ở ngoài, không có máy, đang đi đường, bận", "À cậu đang ở ngoài à, thế thôi để mình tự rà lại trong mail cũ, có gì lát cậu về xem giúp sau nhé."),
                                new Pair("gửi rồi, trong mail, trên drive, thư mục chung, zalo", "À rồi, để mình vào đó tải về ngay. Cảm ơn cậu nhiều nhé!", true),
                                new Pair("đồng ý, ok, lát gửi, về gửi, được", "Cảm ơn cậu trước nhé, cứ thong thả rồi gửi mình. Chào cậu!", true)
                        ));
            case 8:
                return new Template(
                        TEMPLATE_NAMES[8],
                        "Anh Hùng Thợ Sửa",
                        "Alo anh ơi, em là thợ sửa điều hòa đây ạ. Khoảng hai mươi phút nữa em qua nhà mình kiểm tra máy có tiện không anh?",
                        "Alo anh ơi, anh có nghe rõ em nói không ạ?",
                        "Dạ sóng hơi kém, tầm hai mươi phút nữa em tới nhà mình, nếu anh bận thì báo em lùi giờ nhé.",
                        Arrays.asList(
                                new Pair("tiện, được, ok, đồng ý, qua đi, có nhà, vâng", "Dạ vâng, thế khoảng hai mươi phút nữa em có mặt, tới đầu ngõ em gọi anh nhé. Em chào anh.", true),
                                new Pair("bận, không có nhà, chiều đi, mai đi, lùi giờ, muộn hơn", "Dạ thế để chiều nay hoặc khung giờ nào anh ở nhà thì nhắn em, em sắp xếp qua đúng giờ ạ."),
                                new Pair("mấy giờ, bao lâu, sửa gì, hết bao nhiêu", "Dạ em qua kiểm tra vệ sinh và đo lại ga trước rồi mới báo giá rõ ràng cho anh, làm nhanh khoảng nửa tiếng thôi ạ."),
                                new Pair("chiều, tối, mai, cảm ơn", "Dạ vâng, em ghi lịch lại rồi ạ. Em cảm ơn anh, chào anh.", true)
                        ));
            default:
                return new Template(
                        TEMPLATE_NAMES[9],
                        "Tuấn Đón Xe",
                        "Alo, mình tới điểm hẹn rồi nhé, đang đỗ xe ngay bên ngoài. Bạn chuẩn bị xong chưa?",
                        "Alo, bạn nghe rõ không, mình tới nơi rồi đấy?",
                        "Ừ sóng hơi ồn, mình đang đợi ngay bên ngoài cửa chính nhé, bạn cứ ra từ từ thôi.",
                        Arrays.asList(
                                new Pair("ra ngay, xong rồi, đang xuống, ra liền, thấy rồi", "Ok, mình bật đèn xi nhan đứng ngay lề phải nhé, cứ thong thả ra đi.", true),
                                new Pair("đợi chút, chờ tí, năm phút, mười phút, chưa xong", "Không sao đâu, mình đứng chờ được mà, cứ chuẩn bị kỹ đồ đạc rồi ra nhé."),
                                new Pair("đỗ ở đâu, chỗ nào, xe gì, màu gì", "Mình đỗ ngay gần cổng chính bên tay phải, chỗ bóng cây mát ấy. Bạn ra nhìn là thấy ngay."),
                                new Pair("ok, đồng ý, vâng, dạ, cảm ơn", "Ừ, mình đợi nhé. Tí gặp!", true)
                        ));
        }
    }

    static List<Pair> template(int i) {
        return new ArrayList<>(templateFull(i).pairs);
    }
}
