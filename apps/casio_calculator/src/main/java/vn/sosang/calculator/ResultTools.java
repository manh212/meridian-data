package vn.sosang.calculator;

final class ResultTools {
    static double solve(Calculator.Expression function, double initial) {
        double x = initial;
        double tolerance = 1e-12;
        for (int step = 0; step < 100; step++) {
            double y = function.at(x);
            if (y == 0) return x;
            double h = 1e-5 * Math.max(1, Math.abs(x));
            double derivative = Calculator.finite((function.at(x + h) - function.at(x - h)) / (2 * h));
            if (derivative == 0) break;
            double next = Calculator.finite(x - y / derivative);
            if (Math.abs(next - x) <= tolerance * Math.max(1, Math.abs(next))) {
                if (Math.abs(function.at(next)) <= 1e-9) return next;
                break;
            }
            x = next;
        }
        throw Calculator.error("Không tìm được nghiệm từ giá trị bắt đầu này.");
    }

    static String factors(double value) {
        if (value < 1 || value > 9_999_999_999L || value != Math.rint(value)) {
            throw Calculator.error("FACT cần số nguyên dương có tối đa 10 chữ số.");
        }
        long n = (long) value;
        StringBuilder result = new StringBuilder();
        for (long factor = 2; factor * factor <= n; factor += factor == 2 ? 1 : 2) {
            int power = 0;
            while (n % factor == 0) {
                n /= factor;
                power++;
            }
            if (power == 0) continue;
            if (result.length() > 0) result.append(" × ");
            result.append(factor);
            if (power > 1) result.append("^").append(power);
        }
        if (n > 1 || result.length() == 0) {
            if (result.length() > 0) result.append(" × ");
            result.append(n);
        }
        return result.toString();
    }

    static String fraction(double value) {
        double target = Math.abs(value);
        if (target > 1e12) throw Calculator.error("Giá trị quá lớn để đổi sang phân số.");
        if (target == Math.floor(target)) return Calculator.format(value);
        long h0 = 0, k0 = 1, h1 = 1, k1 = 0;
        double remaining = target;
        for (int i = 0; i < 40 && remaining <= 1e12; i++) {
            long term = (long) remaining;
            if (term > (1_000_000 - k0) / Math.max(1, k1) && k1 != 0) break;
            long h = term*h1 + h0, k = term*k1 + k0;
            if (k > 1_000_000) break;
            h0 = h1; h1 = h;
            k0 = k1; k1 = k;
            if (Math.abs((double)h/k - target) <= 1e-13 * Math.max(1, target)) break;
            remaining = 1/(remaining - term);
        }
        String prefix = (double)h1/k1 == target ? "" : "Xấp xỉ ";
        return prefix + (value < 0 && h1 != 0 ? "-" : "") + h1 + "/" + k1;
    }

    static String engineering(double value) {
        if (value == 0) return "0";
        int exponent = 3 * (int) Math.floor(Math.log10(Math.abs(value)) / 3);
        java.math.BigDecimal coefficient = java.math.BigDecimal.valueOf(value)
            .scaleByPowerOfTen(-exponent).round(new java.math.MathContext(12));
        if (coefficient.abs().compareTo(java.math.BigDecimal.valueOf(1000)) >= 0) {
            coefficient = coefficient.scaleByPowerOfTen(-3);
            exponent += 3;
        }
        return coefficient.stripTrailingZeros().toPlainString() + "E" + exponent;
    }

    static String degrees(double value) {
        double absolute = Math.abs(value);
        if (absolute > 1e10) throw Calculator.error("Góc quá lớn để đổi sang độ, phút, giây.");
        long seconds = Math.round(absolute * 3600 * 1_000);
        long degrees = seconds / 3_600_000;
        long minutes = seconds / 60_000 % 60;
        double remainder = seconds % 60_000 / 1_000.0;
        return (value < 0 ? "−" : "") + degrees + "° " + minutes + "′ " + Calculator.format(remainder) + "″";
    }
}
