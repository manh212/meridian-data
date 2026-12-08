package vn.sosang.calculator;

public final class CasioAssistantCoverageTest {
    public static void main(String[] args) {
        if (Advanced.TITLES.length != 17 || Advanced.EXAMPLES.length != Advanced.TITLES.length) throw new AssertionError("Missing advanced mode");
        for (int mode = 0; mode < Advanced.TITLES.length; mode++) {
            String result = Advanced.compute(mode, Advanced.EXAMPLES[mode], 0, 0);
            if (result == null || result.trim().isEmpty()) throw new AssertionError(Advanced.TITLES[mode]);
        }
        String[][] basics = {
            {"1+1", "2"}, {"7-3", "4"}, {"6*4", "24"}, {"12/4", "3"},
            {"10-3+2", "9"}, {"10+3-2", "11"}, {"1+1-2", "0"},
            {"20/5*2", "8"}, {"2+3*4", "14"}, {"(2+3)*4", "20"},
            {"10-2*3+8/4", "6"}, {"18/3-2+4*5", "24"},
            {"-2+3-4", "-3"}, {"2-(-3)+1", "6"}, {"-(5-8)+2", "5"},
            {"1.5+2.2-0.7", "3"}, {"0.1+0.2", "0.3"}, {"3.5*2-1.25", "5.75"},
            {"10/4+1", "3.5"}, {"100*15%+5", "20"},
            {"sqrt(16)+2*3-1", "9"}, {"sin(30)*2+3-1", "3"}
        };
        for (String[] example : basics) expect(example[1], Calculator.format(Calculator.compile(example[0], 0, 0).at(0)));
        for (int a = -5; a <= 5; a++) for (int b = -5; b <= 5; b++) for (int c = -5; c <= 5; c++) {
            expect(Integer.toString(a-b+c), Calculator.format(Calculator.compile(a + "-" + b + "+" + c, 0, 0).at(0)));
            expect(Integer.toString(a+b*c), Calculator.format(Calculator.compile(a + "+" + b + "*" + c, 0, 0).at(0)));
        }
        expect("0", Calculator.format(Calculator.compile("1+1-2", 0, 0).at(0)));
        expect("2", Calculator.format(Calculator.compile("sqrt(4)", 0, 0).at(0)));
        expect("0.5", Calculator.format(Calculator.compile("sin(30)", 0, 0).at(0)));
        expect("6", Calculator.format(Calculator.compile("ans*2", 0, 3).at(0)));
        expect("-2", Advanced.compute(4, "det\n1,2\n3,4", 0, 0));
        boolean rejected = false;
        try { Calculator.compile("1/0", 0, 0).at(0); } catch (IllegalArgumentException error) { rejected = true; }
        if (!rejected) throw new AssertionError("Division by zero must fail");
    }
    private static void expect(String expected, String actual) { if (!expected.equals(actual)) throw new AssertionError(expected + " != " + actual); }
}
