package vn.sosang.calculator;

import android.content.Context;
import android.content.SharedPreferences;
import com.google.android.accessibility.talkback.appstore.PluginToolProvider;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;

public final class AssistantTools implements PluginToolProvider {
    @Override public String catalog(Context context) {
        JSONArray tools = new JSONArray();
        tools.put(PluginToolProvider.tool("calculate", "Tính biểu thức khoa học", "expression:string; angle?:deg|rad|grad. + - * / ^ ! %, pi, e, ans, x, sin cos tan asin acos atan sinh cosh tanh log ln sqrt cbrt exp abs fact int floor ceil ncr npr mod logb root gcd lcm ranint rand; x?:number. memory a,b,c,d,f,m,y,preans supported.", false));
        for (int i = 0; i < Advanced.TITLES.length; i++) {
            tools.put(PluginToolProvider.tool("mode" + i, Advanced.TITLES[i], "input:string. " + Advanced.INSTRUCTIONS[i] + " Ví dụ: " + Advanced.EXAMPLES[i], false));
        }
        tools.put(PluginToolProvider.tool("solve", "Giải phương trình theo x", "expression:string (f(x)=0); initial?:number; angle?:deg|rad|grad", false));
        tools.put(PluginToolProvider.tool("format", "Đổi dạng kết quả", "value:number; format:fraction|factors|engineering|degrees", false));
        tools.put(PluginToolProvider.tool("settings", "Đọc hoặc đổi đơn vị góc máy tính", "angle?:deg|rad|grad. Omit angle to read current setting; calculation angle overrides do not change this setting.", false));
        tools.put(PluginToolProvider.tool("memory", "Đọc hoặc lưu bộ nhớ máy tính", "name:a|b|c|d|f|m|y|ans; value?:number; clear?:boolean", false));
        return tools.toString();
    }

    @Override public void execute(Context context, String tool, String arguments, Consumer<String> completion) {
        if (!ReaderAccess.enabled(context)) {
            completion.accept(PluginToolProvider.result("error", ReaderAccess.MESSAGE, null));
            return;
        }
        try {
            JSONObject args = new JSONObject(arguments);
            SharedPreferences state = context.getSharedPreferences("calculator", Context.MODE_PRIVATE);
            int angle = state.getInt("angle", 0);
            if (args.has("angle")) {
                String unit = args.getString("angle");
                if (!unit.equals("deg") && !unit.equals("rad") && !unit.equals("grad")) throw new IllegalArgumentException("Đơn vị góc không hợp lệ");
                angle = unit.equals("deg") ? 0 : unit.equals("rad") ? 1 : 2;
            }
            double ans = Double.longBitsToDouble(state.getLong("ans", Double.doubleToLongBits(0)));
            Map<String, Double> memory = new HashMap<>();
            for (String name : new String[]{"a","b","c","d","f","m","y"}) {
                memory.put(name, Double.longBitsToDouble(state.getLong("memory_" + name.toUpperCase(java.util.Locale.ROOT), Double.doubleToLongBits(0))));
            }
            memory.put("preans", Double.longBitsToDouble(state.getLong("preans", 0L)));
            String output;
            Double value = null;
            if (tool.equals("calculate")) {
                double x = args.optDouble("x", 0);
                value = Calculator.compile(args.getString("expression"), angle, ans, memory).at(x);
                output = Calculator.format(value);
            } else if (tool.startsWith("mode")) {
                int mode = Integer.parseInt(tool.substring(4));
                if (mode < 0 || mode >= Advanced.TITLES.length) throw new IllegalArgumentException("Chế độ tính không hợp lệ");
                output = Advanced.compute(mode, args.getString("input"), angle, ans);
            } else if (tool.equals("solve")) {
                value = ResultTools.solve(Calculator.compile(args.getString("expression"), angle, ans, memory), args.optDouble("initial", 0));
                output = "x = " + Calculator.format(value);
            } else if (tool.equals("format")) {
                double number = Calculator.finite(args.getDouble("value"));
                switch (args.getString("format")) {
                    case "fraction": output = ResultTools.fraction(number); break;
                    case "factors": output = ResultTools.factors(number); break;
                    case "engineering": output = ResultTools.engineering(number); break;
                    case "degrees": output = ResultTools.degrees(number); break;
                    default: throw new IllegalArgumentException("Dạng kết quả không hợp lệ");
                }
            } else if (tool.equals("settings")) {
                if (args.has("angle")) state.edit().putInt("angle", angle).apply();
                output = angle == 0 ? "Đơn vị góc: độ" : angle == 1 ? "Đơn vị góc: radian" : "Đơn vị góc: grad";
            } else if (tool.equals("memory")) {
                String name = args.getString("name");
                if (!memory.containsKey(name) && !name.equals("ans")) throw new IllegalArgumentException("Tên bộ nhớ không hợp lệ");
                double number = args.optBoolean("clear") ? 0 : args.has("value") ? Calculator.finite(args.getDouble("value")) : name.equals("ans") ? ans : memory.get(name);
                state.edit().putLong(name.equals("ans") ? "ans" : "memory_" + name.toUpperCase(java.util.Locale.ROOT), Double.doubleToLongBits(number)).apply();
                output = name + " = " + Calculator.format(number);
            } else throw new IllegalArgumentException("Không có phép tính này");
            SharedPreferences.Editor edit = state.edit();
            if (value != null) edit.putLong("preans", Double.doubleToLongBits(ans)).putLong("ans", Double.doubleToLongBits(value));
            edit.apply();
            JSONObject result = new JSONObject().put("text", output);
            if (value != null) result.put("value", value);
            completion.accept(PluginToolProvider.result("success", output, result));
        } catch (Exception error) {
            completion.accept(PluginToolProvider.result("error", error.getMessage() == null ? "Không tính được biểu thức" : error.getMessage(), null));
        }
    }
}
