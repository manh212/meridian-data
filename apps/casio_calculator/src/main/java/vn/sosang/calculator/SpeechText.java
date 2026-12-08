package vn.sosang.calculator;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class SpeechText {
    private static final Pattern TOKEN = Pattern.compile(
        "[0-9]+(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?|sqrt|cbrt|Ans|asin|acos|atan|sin|cos|tan|logb|log|ln|ncr|npr|[×*÷/+−^!%(),π=°′″-]|[^\\s]+?");

    static String from(String value) {
        StringBuilder result = new StringBuilder();
        Matcher tokens = TOKEN.matcher(value);
        int end = 0;
        boolean previousMapped = false;
        while (tokens.find()) {
            String original = tokens.group();
            String spoken = symbol(original);
            boolean mapped = !original.equals(spoken);
            if (result.length() > 0 && (mapped || previousMapped || tokens.start() > end)) result.append(' ');
            result.append(spoken);
            previousMapped = mapped;
            end = tokens.end();
        }
        return result.toString();
    }

    private static String symbol(String token) {
        switch (token) {
            case "×": case "*": return "nhân";
            case "÷": case "/": return "chia";
            case "+": return "cộng";
            case "−": case "-": return "trừ";
            case "^": return "mũ";
            case "!": return "giai thừa";
            case "%": return "phần trăm";
            case "(": return "mở ngoặc";
            case ")": return "đóng ngoặc";
            case ",": return "phẩy";
            case "π": return "pi";
            case "=": return "bằng";
            case "°": return "độ";
            case "′": return "phút";
            case "″": return "giây";
            case "sqrt": return "căn bậc hai";
            case "cbrt": return "căn bậc ba";
            case "Ans": return "kết quả trước";
            case "cos": return "cosin";
            case "tan": return "tang";
            case "log": return "logarit cơ số mười";
            case "logb": return "logarit cơ số tùy chọn";
            case "ln": return "logarit tự nhiên";
            case "ncr": return "tổ hợp";
            case "npr": return "chỉnh hợp";
            default:
                if (token.matches("[0-9]+(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?")) {
                    String[] parts = token.split("[eE]");
                    String number = parts[0].replace(".", " phẩy ");
                    if (parts.length == 2) return number + " nhân mười mũ " + parts[1].replace("-", "âm ").replace("+","");
                    return number;
                }
                return token;
        }
    }
}
