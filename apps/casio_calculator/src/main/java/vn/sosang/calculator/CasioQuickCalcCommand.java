package vn.sosang.calculator;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import com.google.android.accessibility.talkback.appstore.PluginCommandHost;

public final class CasioQuickCalcCommand implements PluginCommandHost {
    @Override
    public String execute(Context context, String focusedText, String clipboardText) {
        if (!ReaderAccess.enabled(context)) return ReaderAccess.MESSAGE;
        String candidate = evaluateCandidate(context, focusedText);
        if (candidate != null) {
            return candidate;
        }
        String fromClip = evaluateCandidate(context, clipboardText);
        if (fromClip != null) {
            return fromClip;
        }
        return "Không tìm thấy biểu thức toán hợp lệ.";
    }

    private String evaluateCandidate(Context context, String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        String cleaned = normalizeExpression(trimmed);
        if (cleaned.isEmpty()) {
            return null;
        }
        try {
            double value = Calculator.compile(cleaned, 0, 0.0).at(0.0);
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                return null;
            }
            String formatted = Calculator.format(value);
            ClipboardManager cm =
                (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("casio_result", formatted));
            }
            return cleaned + " bằng " + formatted + ". Đã sao chép kết quả.";
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private String normalizeExpression(String text) {
        String s = text.replace('×', '*')
            .replace('÷', '/')
            .replace('−', '-')
            .replace('–', '-')
            .replace("=", "")
            .trim();
        if (s.length() > 200) {
            return "";
        }
        return s;
    }
}
