package vn.sosang.calculator;

final class BasicInput {
    private BasicInput() {}

    static String parenthesis(CharSequence input, int cursor, boolean afterResult) {
        if (afterResult || cursor == 0) return "(";
        int open = 0;
        for (int i = 0; i < cursor; i++) {
            char symbol = input.charAt(i);
            if (symbol == '(') open++;
            else if (symbol == ')') open--;
        }
        char last = input.charAt(cursor - 1);
        return open > 0 && (Character.isDigit(last) || last == ')' || last == '%' || last == '.') ? ")" : "(";
    }
}
