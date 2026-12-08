package vn.sosang.calculator;

public final class CasioAssistantCoverageTest {
    public static void main(String[] args) {
        if (Advanced.TITLES.length != 17 || Advanced.EXAMPLES.length != Advanced.TITLES.length) throw new AssertionError("Missing advanced mode");
        for (int mode = 0; mode < Advanced.TITLES.length; mode++) {
            String result = Advanced.compute(mode, Advanced.EXAMPLES[mode], 0, 0);
            if (result == null || result.trim().isEmpty()) throw new AssertionError(Advanced.TITLES[mode]);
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
