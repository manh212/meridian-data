package vn.sosang.calculator;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Calculator {
    private static final Pattern TOKEN = Pattern.compile(
        "(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:e[+-]?[0-9]+)?|[a-z_]+[0-9]*|[^\\s]");
    private static final Pattern NUMBER = Pattern.compile("(?:[0-9]|\\.)[0-9.e+-]*");

    interface Expression {
        double at(double x);
    }

    static Expression compile(String source, int angle, double ans) {
        return compile(source, angle, ans, java.util.Collections.emptyMap());
    }

    static Expression compile(String source, int angle, double ans, java.util.Map<String, Double> memory) {
        if (source.length() > 600) throw error("Biểu thức quá dài.");
        String normalized = source.toLowerCase(Locale.ROOT).replace('−','-').replace('×','*')
            .replace('÷','/').replace("π","pi").replace("²","^2").replace("³","^3");
        List<String> tokens = new ArrayList<>();
        Matcher matcher = TOKEN.matcher(normalized);
        while (matcher.find()) tokens.add(matcher.group());
        Parser parser = new Parser(tokens, angle, ans, memory);
        Expression expression = parser.sum();
        if (!parser.peek().isEmpty()) throw error("Ký hiệu không hợp lệ: " + parser.peek());
        return x -> finite(expression.at(x));
    }

    static IllegalArgumentException error(String message) {
        return new IllegalArgumentException(message);
    }

    static double finite(double number) {
        if (Double.isNaN(number) || Double.isInfinite(number)) {
            throw error("Phép tính ngoài miền xác định hoặc vượt phạm vi.");
        }
        return number;
    }

    static String format(double number) {
        finite(number);
        if (number == 0) return "0";
        BigDecimal rounded = BigDecimal.valueOf(number).round(new MathContext(13)).stripTrailingZeros();
        double magnitude = Math.abs(number);
        return magnitude >= 1e-6 && magnitude < 1e13 ? rounded.toPlainString() : rounded.toString();
    }

    static double factor(int angle) {
        if (angle == 0) return Math.PI / 180;
        if (angle == 2) return Math.PI / 200;
        return 1;
    }

    private static final class Parser {
        final List<String> tokens;
        final double angleFactor;
        final double ans;
        final java.util.Map<String, Double> memory;
        int index;

        Parser(List<String> tokens, int angle, double ans, java.util.Map<String, Double> memory) {
            this.tokens = tokens;
            this.angleFactor = factor(angle);
            this.ans = ans;
            this.memory = memory;
        }

        String peek() { return index < tokens.size() ? tokens.get(index) : ""; }

        boolean take(String token) {
            if (!peek().equals(token)) return false;
            index++;
            return true;
        }

        Expression sum() {
            Expression value = product();
            while (peek().equals("+") || peek().equals("-")) {
                boolean add = take("+");
                if (!add) index++;
                Expression left = value;
                Expression right = product();
                value = x -> finite(add ? left.at(x) + right.at(x) : left.at(x) - right.at(x));
            }
            return value;
        }

        Expression product() {
            Expression value = signed();
            while (!peek().isEmpty()) {
                String token = peek();
                boolean implicit = token.equals("(") || Character.isLetter(token.charAt(0));
                boolean division = token.equals("/");
                if (!implicit && !division && !token.equals("*")) break;
                if (!implicit) index++;
                Expression left = value;
                Expression right = signed();
                value = x -> finite(division ? left.at(x) / right.at(x) : left.at(x) * right.at(x));
            }
            return value;
        }

        Expression signed() {
            if (take("+")) return signed();
            if (take("-")) {
                Expression value = signed();
                return x -> -value.at(x);
            }
            Expression value = primary();
            while (peek().equals("!") || peek().equals("%")) {
                boolean factorial = take("!");
                if (!factorial) index++;
                Expression previous = value;
                value = x -> factorial ? factorial(previous.at(x)) : previous.at(x) / 100;
            }
            if (!take("^")) return value;
            Expression left = value;
            Expression right = signed();
            return x -> finite(Math.pow(left.at(x), right.at(x)));
        }

        Expression primary() {
            if (take("(")) {
                Expression value = sum();
                if (!take(")")) throw error("Thiếu dấu đóng ngoặc.");
                return value;
            }
            String token = peek();
            if (token.isEmpty()) throw error("Thiếu số hoặc biểu thức.");
            index++;
            if (NUMBER.matcher(token).matches() && !token.equals(".")) {
                double value = finite(Double.parseDouble(token));
                return x -> value;
            }
            switch (token) {
                case "pi": return x -> Math.PI;
                case "e": return x -> Math.E;
                case "ans": return x -> ans;
                case "x": return x -> finite(x);
                default: break;
            }
            if (memory.containsKey(token)) return x -> memory.get(token);
            if (!take("(")) throw error("Cần mở ngoặc sau tên hàm " + token + ".");
            if (token.equals("rand") && take(")")) return x -> Math.random();
            Expression first = sum();
            Expression second = take(",") ? sum() : null;
            if (!take(")")) throw error("Thiếu dấu đóng ngoặc.");
            return x -> finite(function(token, first.at(x), second == null ? null : second.at(x), angleFactor));
        }
    }

    private static double function(String name, double a, Double b, double angle) {
        if (name.equals("ncr") || name.equals("npr") || name.equals("mod") || name.equals("logb") || name.equals("root")
            || name.equals("gcd") || name.equals("lcm") || name.equals("ranint")) {
            if (b == null) throw error("Hàm này cần hai đối số.");
            switch (name) {
                case "ncr": return combinatorial(a, b, true);
                case "npr": return combinatorial(a, b, false);
                case "mod": return a % b;
                case "gcd": return gcd(integer(a), integer(b));
                case "lcm":
                    long first = integer(a), second = integer(b);
                    return first == 0 || second == 0 ? 0 : Math.abs((double) (first / gcd(first, second)) * second);
                case "ranint":
                    long low = integer(a), high = integer(b);
                    if (high < low) throw error("Giới hạn trên phải lớn hơn hoặc bằng giới hạn dưới.");
                    return java.util.concurrent.ThreadLocalRandom.current().nextLong(low, high + 1);
                case "root":
                    if (b == 0) throw error("Chỉ số căn phải khác 0.");
                    if (a < 0 && Math.abs(b % 2) == 1) return -Math.pow(-a,1/b);
                    return Math.pow(a,1/b);
                default: return Math.log(a) / Math.log(b);
            }
        }
        if (b != null) throw error("Hàm này cần một đối số.");
        switch (name) {
            case "sin": return Math.sin(a * angle);
            case "cos": return Math.cos(a * angle);
            case "tan":
                if (Math.abs(Math.cos(a * angle)) < 1e-14) throw error("Tang không xác định.");
                return Math.tan(a * angle);
            case "asin": return Math.asin(a) / angle;
            case "acos": return Math.acos(a) / angle;
            case "atan": return Math.atan(a) / angle;
            case "sinh": return Math.sinh(a);
            case "cosh": return Math.cosh(a);
            case "tanh": return Math.tanh(a);
            case "log": return Math.log10(a);
            case "ln": return Math.log(a);
            case "sqrt": return Math.sqrt(a);
            case "cbrt": return Math.cbrt(a);
            case "exp": return Math.exp(a);
            case "abs": return Math.abs(a);
            case "fact": return factorial(a);
            case "int": return a < 0 ? Math.ceil(a) : Math.floor(a);
            case "intg":
            case "floor": return Math.floor(a);
            case "ceil": return Math.ceil(a);
            default: throw error("Không nhận ra hàm " + name + ".");
        }
    }

    private static long integer(double x) {
        if (Math.abs(x) > 9007199254740991L || x != Math.rint(x)) throw error("Cần số nguyên trong phạm vi chính xác.");
        return (long) x;
    }

    private static long gcd(long a, long b) {
        a = Math.abs(a);
        b = Math.abs(b);
        while (b != 0) {
            long remainder = a % b;
            a = b;
            b = remainder;
        }
        return a;
    }

    private static double factorial(double value) {
        if (value != Math.rint(value) || value < 0 || value > 170) throw error("Giai thừa cần số nguyên từ 0 đến 170.");
        double product = 1;
        for (int i = 2; i <= value; i++) product *= i;
        return product;
    }

    private static double combinatorial(double n, double r, boolean choose) {
        if (n != Math.rint(n) || r != Math.rint(r) || r < 0 || n < r || n > 10000) {
            throw error("Cần hai số nguyên thỏa mãn 0 ≤ r ≤ n ≤ 10000.");
        }
        if (choose) r = Math.min(r, n-r);
        double product = 1;
        for (int i = 1; i <= r; i++) product = finite(product * ((n - i + 1) / (choose ? i : 1)));
        return choose ? Math.rint(product) : product;
    }
}
