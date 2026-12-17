package vn.sosang.calculator;

import android.app.Activity;
import com.google.android.accessibility.talkback.appstore.PluginAppHost;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

public final class CasioPluginApp implements PluginAppHost {
    private Activity host;
    private FrameLayout rootContainer;
    private static final String[] CALCULATOR_TYPES = {"Học sinh", "Đơn giản"};
    private static final String[] SETTINGS_SECTIONS = {
        "Kiểu máy tính", "Kích thước máy tính", "Chế độ chạm", "Giọng nói",
        "Chế độ đọc", "Hướng dẫn sử dụng chi tiết", "Giao diện máy tính"
    };
    private static final String[] THEME_NAMES = {"Xanh đêm", "Sáng", "Tương phản cao"};
    // Background, control, key, accent, text, display, display text, accent text.
    private static final int[][] THEMES = {
        {0xff101829, 0xff22324b, 0xff293d58, 0xffa6efd2, 0xfff4f7ff, 0xffccebdc, 0xff122d2a, 0xff102820},
        {0xffeef3f7, 0xffd3e4ec, 0xffe0eaf2, 0xff185363, 0xff142e40, 0xfff8fcfd, 0xff142e40, 0xffffffff},
        {0xff000000, 0xff252525, 0xff191919, 0xffffe665, 0xffffffff, 0xff101010, 0xffffffff, 0xff000000}
    };
    private int backgroundColor, controlColor, keyColor, accentColor, textColor;
    private int displayColor, displayTextColor, accentTextColor;
    private static final Locale VI = Locale.forLanguageTag("vi-VN");
    private static final String[] READ_MODES = {
        "Đọc ký tự vừa nhập", "Đọc nối toàn bộ biểu thức", "Chỉ đọc kết quả",
        "Đọc phép tính và kết quả khi bấm bằng"
    };
    private static final String[] ANGLES = {"Độ", "Radian", "Grad"};
    private static final String[] ANGLE_ABBREVIATIONS = {"DEG", "RAD", "GRAD"};

    private final StringBuilder expression = new StringBuilder();
    private int cursor;
    private double ans;
    private double previousAns;
    private final List<String> history = new ArrayList<>();
    private final List<Runnable> sizeLabels = new ArrayList<>();
    private boolean shift;
    private boolean replaceOnDigit;
    private int settingsPage = -1;
    private final Bundle[] drafts = {new Bundle(), new Bundle()};
    private TextView settingsConfirmation;
    private boolean hasResult;
    private boolean showingFraction;
    private static final String[] VARIABLES = {"A", "B", "C", "D", "F", "M", "Y"};
    private static final String GUIDE = "Bắt đầu\n"
        + "Cài đặt nằm ở góc trên bên phải. Mở Kiểu máy tính để chọn Học sinh với phím khoa học hoặc Đơn giản với số, bốn phép tính, phần trăm và ngoặc. Từ một mục, bấm Quay lại để về danh sách Cài đặt, rồi bấm Quay lại lần nữa để về bàn phím. Giao diện máy tính nằm cuối danh sách với ba kiểu Xanh đêm, Sáng và Tương phản cao. Ở Kích thước máy tính, chiều ngang và chiều dài mặc định 100 phần trăm. Các nút trừ và cộng chỉnh riêng từng chiều theo bước 5 phần trăm. Chọn Về máy tính hoặc bấm Quay lại hai lần. Giọng đọc của ứng dụng mặc định tắt. Khi dùng TalkBack, hãy chọn Chế độ đọc để nghe xác nhận đã nhập.\n\n"
        + "Nhập bằng một hoặc hai chạm\n"
        + "Ở chế độ một chạm, khi bật TalkBack hãy đặt ngón lên bàn phím, nghe tên phím rồi nhấc ngón ngay trên phím để nhập. Có thể trượt tới phím khác và dừng một nhịp trước khi nhấc. Để hủy, trượt ra ngoài bàn phím trước khi nhấc. Ở chế độ hai chạm, chọn phím rồi chạm đúp theo TalkBack. Cài đặt và các hộp thoại dùng cử chỉ Android thông thường.\n\n"
        + "Chọn cách đọc\n"
        + "Đọc ký tự vừa nhập xác nhận từng phím, ví dụ Không hoặc Dấu nhân. Đọc nối toàn bộ biểu thức sẽ đọc Sáu, Sáu nhân, rồi Sáu nhân bảy. Chỉ đọc kết quả đợi tới khi bấm Bằng. Chế độ cuối đọc cả phép tính lẫn kết quả khi bấm Bằng. Kích hoạt vùng kết quả để nghe lại phép tính và kết quả.\n\n"
        + "Phép tính đầu tiên\n"
        + "Bấm 6, nhân, 7, rồi bằng. Kết quả là 42. Dấu chấm dùng cho số thập phân, dấu phẩy tách đối số. DEL xóa trước con trỏ, AC xóa phép tính và kết quả. Dùng hai phím con trỏ để sửa vị trí. Ans chèn kết quả số trước.\n\n"
        + "Các phím khoa học\n"
        + "GÓC đổi Độ, Radian, Grad. Thử sin, 30, đóng ngoặc, bằng ở chế độ Độ. SHIFT đổi các phím có chức năng phụ. Ví dụ SHIFT rồi sin cho arcsin. CALC tính biểu thức theo x. SHIFT rồi CALC mở SOLVE. Với x^2−9, dùng giá trị bắt đầu 2 để tìm nghiệm gần 3. Nếu có dấu bằng trong biểu thức, SOLVE tìm nghiệm làm hai vế bằng nhau.\n\n"
        + "Lưu và đổi dạng kết quả\n"
        + "RCL mở danh sách ô nhớ, SHIFT rồi RCL lưu kết quả vào ô. M cộng và SHIFT rồi M cộng cập nhật ô M. ALPHA chèn x hoặc một biến đã lưu. S↔D đổi giữa thập phân và phân số gần đúng. ENG dùng số mũ bội của 3. Phím độ, phút, giây đổi kết quả đang có sang cách viết góc.\n\n"
        + "Chế độ nâng cao\n"
        + "MODE mở các công cụ giải tích, phương trình, bất phương trình, hệ tuyến tính, ma trận, vectơ, số phức, thống kê, xác suất, bảng hàm, hệ cơ số, hằng số và đổi đơn vị. Mỗi công cụ có ví dụ và cú pháp ở trên ô nhập. Dùng bàn phím Android để thay ví dụ, sau đó bấm Tính kết quả.\n\n"
        + "Chức năng bổ sung\n"
        + "FACT phân tích số nguyên dương. SHIFT rồi FACT mở phép chia có số dư. Vào Hàm để gọi GCD, LCM, tổng, tích, đổi tọa độ hoặc tỷ lệ. Ví dụ GCD của 18 và 24 là 6. Lịch sử cho phép chép lại một biểu thức đã tính. Ở kiểu Học sinh, mở lịch sử trong Hàm.";
    private String resultText = "";
    private SharedPreferences settings;
    private AccessibilityManager accessibility;
    private TextToSpeech tts;
    private boolean speechReady;
    private TextView expressionView;
    private TextView resultView;
    private TextView angleView;
    private Button shiftButton;
    private final List<Button> touchKeys = new ArrayList<>();
    private final LiftToType liftToType = new LiftToType();
    private final List<Runnable> shiftLabels = new ArrayList<>();

    private Runnable unwatch;

    @Override public View onCreateView(Activity hostActivity, Bundle state) {
        if (!ReaderAccess.allow(hostActivity)) { hostActivity.finish(); return new View(hostActivity); }
        this.host = hostActivity;
        unwatch = ReaderAccess.watch(hostActivity, hostActivity::finish);
        this.rootContainer = new FrameLayout(hostActivity);
        settings = host.getSharedPreferences("calculator", Context.MODE_PRIVATE);
        accessibility = (AccessibilityManager) host.getSystemService(Context.ACCESSIBILITY_SERVICE);
        if (state != null) {
            expression.append(state.getString("expression", ""));
            cursor = Math.max(0, Math.min(expression.length(), state.getInt("cursor")));
            ans = state.getDouble("ans");
            previousAns = state.getDouble("previous_ans");
            shift = state.getBoolean("shift");
            replaceOnDigit = state.getBoolean("replace");
            resultText = state.getString("result", "");
            hasResult = state.getBoolean("has_result");
            showingFraction = state.getBoolean("fraction");
        }
        try {
            org.json.JSONArray stored = new org.json.JSONArray(settings.getString("history", "[]"));
            for (int i = 0; i < Math.min(30, stored.length()); i++) history.add(stored.getString(i));
        } catch (org.json.JSONException ignored) { }
        if (state != null) {
            for (int i = 0; i < drafts.length; i++) {
                Bundle draft = state.getBundle("draft_" + i);
                if (draft != null) drafts[i] = draft;
            }
        }
        applyTheme();
        tts = new TextToSpeech(host, code -> speechReady = code == TextToSpeech.SUCCESS);
        int destination = state == null ? -1 : state.getInt("settings_page", -1);
        if (destination >= 0) showSettingsPage(destination);
        else showCalculator();
        return rootContainer;
    }

    @Override public boolean onBackPressed() {
        if (settingsPage > 0) {
            showSettings();
            return true;
        }
        if (settingsPage == 0) {
            showCalculator();
            return true;
        }
        return false;
    }

    @Override public void onPause() {
        if (tts != null) tts.stop();
        stopAiVoice();
    }

    @Override public void onDestroy() {
        if (unwatch != null) { unwatch.run(); unwatch = null; }
        if (tts != null) tts.shutdown();
    }

    private void setContentView(View content) {
        rootContainer.removeAllViews();
        rootContainer.addView(
            content,
            new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        );
    }

    private int dp(float value) {
        return Math.round(value * host.getResources().getDisplayMetrics().density);
    }

    private GradientDrawable background(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private LinearLayout vertical() {
        LinearLayout layout = new LinearLayout(host);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(host);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private Button button(String value, String label, int color, Runnable action) {
        Button button = new Button(host);
        button.setText(value);
        button.setContentDescription(label);
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setTextColor(color == accentColor ? accentTextColor : textColor);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(dp(52));
        button.setMinimumHeight(dp(52));
        button.setPadding(dp(3), dp(5), dp(3), dp(5));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x448aaccb), background(color, calculatorType() == 1 && settingsPage < 0 ? 18 : 11), null));
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private void applyTouchPreference(Button key) {
        key.setOnTouchListener(new View.OnTouchListener() {
            private long previousTap;
            private float downX;
            private float downY;
            private boolean armed;

            @Override public boolean onTouch(View view, MotionEvent event) {
                if (!settings.getBoolean("double", false) || accessibility.isTouchExplorationEnabled()) {
                    previousTap = 0;
                    armed = false;
                    return false;
                }
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    downX = event.getX();
                    downY = event.getY();
                    armed = true;
                    view.setPressed(true);
                } else if (action == MotionEvent.ACTION_MOVE) {
                    int slop = ViewConfiguration.get(host).getScaledTouchSlop();
                    if (Math.abs(event.getX() - downX) > slop || Math.abs(event.getY() - downY) > slop) {
                        armed = false;
                        previousTap = 0;
                        view.setPressed(false);
                    }
                } else if (action == MotionEvent.ACTION_UP) {
                    view.setPressed(false);
                    if (!armed) return true;
                    long now = SystemClock.uptimeMillis();
                    if (previousTap != 0 && now - previousTap <= ViewConfiguration.getDoubleTapTimeout()) {
                        previousTap = 0;
                        view.performClick();
                    } else previousTap = now;
                    armed = false;
                } else if (action == MotionEvent.ACTION_CANCEL) {
                    armed = false;
                    previousTap = 0;
                    view.setPressed(false);
                }
                return true;
            }
        });
    }

    private int processKeyboardHover(MotionEvent event) {
        if (!event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)
            || !accessibility.isTouchExplorationEnabled() || settings.getBoolean("double", false)) {
            liftToType.reset();
            return -1;
        }
        int action = event.getActionMasked();
        int hit = hitKey(event.getRawX(), event.getRawY());
        long time = event.getEventTime();
        if (action == MotionEvent.ACTION_HOVER_ENTER) liftToType.begin(hit, time);
        else if (action == MotionEvent.ACTION_HOVER_MOVE) liftToType.move(hit, time);
        else if (action == MotionEvent.ACTION_HOVER_EXIT) return liftToType.end(hit, time, host.hasWindowFocus());
        return -1;
    }

    private int hitKey(float x, float y) {
        Rect visible = new Rect();
        int[] position = new int[2];
        for (int index = 0; index < touchKeys.size(); index++) {
            Button key = touchKeys.get(index);
            if (!key.isEnabled() || !key.isShown() || !key.getLocalVisibleRect(visible)) continue;
            key.getLocationOnScreen(position);
            float localX = x - position[0], localY = y - position[1];
            if (localX >= visible.left && localX < visible.right
                && localY >= visible.top && localY < visible.bottom) return index;
        }
        return -1;
    }

    private void showCalculator() {
        settingsPage = -1;
        boolean simple = calculatorType() == 1;
        touchKeys.clear();
        LinearLayout page = vertical();
        FrameLayout screen = new FrameLayout(host) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                FrameLayout.LayoutParams panel = (FrameLayout.LayoutParams) page.getLayoutParams();
                panel.width = MeasureSpec.getSize(widthSpec) * sizePercent("width") / 100;
                panel.height = MeasureSpec.getSize(heightSpec) * sizePercent("height") / 100;
                super.onMeasure(widthSpec, heightSpec);
            }

            @Override public boolean dispatchHoverEvent(MotionEvent event) {
                int selection = processKeyboardHover(event);
                boolean handled = super.dispatchHoverEvent(event);
                if (selection >= 0) {
                    Button key = touchKeys.get(selection);
                    post(() -> {
                        if (hasWindowFocus() && key.isShown() && !settings.getBoolean("double", false)
                            && accessibility.isTouchExplorationEnabled()) key.performClick();
                    });
                }
                return handled || selection >= 0;
            }

            @Override public void onWindowFocusChanged(boolean hasFocus) {
                super.onWindowFocusChanged(hasFocus);
                if (!hasFocus) liftToType.reset();
            }
        };
        screen.setBackgroundColor(backgroundColor);
        page.setPadding(dp(5), dp(3), dp(5), dp(3));
        screen.addView(page, new FrameLayout.LayoutParams(-1, -1, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        setContentView(screen);

        LinearLayout header = new LinearLayout(host);
        header.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        Button preferences = button("Cài đặt", "Cài đặt", controlColor, this::showSettings);
        compact(preferences, 15);
        preferences.setPadding(dp(12), 0, dp(12), 0);
        header.addView(preferences, new LinearLayout.LayoutParams(-2, -1));
        page.addView(header, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout display = vertical();
        display.setPadding(dp(8), dp(2), dp(8), dp(2));
        display.setBackground(background(displayColor, 11));
        LinearLayout.LayoutParams displayParams = new LinearLayout.LayoutParams(-1, 0, simple ? 2 : 2.35f);
        displayParams.setMargins(dp(2), dp(2), dp(2), dp(2));
        page.addView(display, displayParams);
        angleView = null;
        if (!simple) {
            angleView = text("", 13, displayTextColor);
            compact(angleView, 13);
            display.addView(angleView, new LinearLayout.LayoutParams(-1, 0, 0.65f));
        }
        expressionView = text("", simple ? 27 : 19, displayTextColor);
        compact(expressionView, simple ? 27 : 19);
        expressionView.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        expressionView.setEllipsize(android.text.TextUtils.TruncateAt.START);
        display.addView(expressionView, new LinearLayout.LayoutParams(-1, 0, 1));
        resultView = text("", simple ? 38 : 24, displayTextColor);
        compact(resultView, simple ? 38 : 24);
        resultView.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        resultView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        resultView.setOnClickListener(view -> repeat());
        resultView.setFocusable(true);
        display.addView(resultView, new LinearLayout.LayoutParams(-1, 0, 1.12f));
        renderExpression();
        renderResult();
        if (angleView != null) updateAngle();

        LinearLayout keypad = vertical();
        shiftLabels.clear();
        if (simple) {
            page.addView(keypad, new LinearLayout.LayoutParams(-1, 0, 5.5f));
            showBasicKeys(keypad);
            return;
        }
        boolean landscape = host.getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        LinearLayout pair = new LinearLayout(host);
        LinearLayout numeric = landscape ? vertical() : keypad;
        if (landscape) {
            pair.addView(keypad, new LinearLayout.LayoutParams(0, -1, 1));
            pair.addView(numeric, new LinearLayout.LayoutParams(0, -1, 1));
            page.addView(pair, new LinearLayout.LayoutParams(-1, 0, 6.7f));
        } else page.addView(keypad, new LinearLayout.LayoutParams(-1, 0, 11));
        shiftButton = button("SHIFT", "Shift, chức năng phụ", keyColor, () -> {
            setShift(!shift);
            if (speechEnabled() && readMode() == 0) speak(shift ? "Bật Shift" : "Tắt Shift", true, shiftButton);
        });
        row(keypad, shiftButton,
            button("MODE", "Chọn chế độ tính", keyColor, this::showModes),
            button("GÓC", "Đổi đơn vị góc", keyColor, this::showAngles),
            button("◀", "Di chuyển con trỏ sang trái", keyColor, () -> move(-1)),
            button("▶", "Di chuyển con trỏ sang phải", keyColor, () -> move(1)));
        row(keypad, actionKey("CALC", "Tính với giá trị x", () -> askX(false),
                "SOLVE", "Tìm nghiệm gần một giá trị x", () -> askX(true)),
            button("ALPHA", "Chèn biến", keyColor, this::chooseVariable),
            actionKey("∫", "Mở tích phân", () -> showAdvanced(0, "x^2\n0,3"),
                "d/dx", "Mở đạo hàm", () -> showAdvanced(0, "x^2\n3")),
            key("(-)", "Dấu âm", "−"),
            actionKey("RCL", "Gọi ô nhớ", () -> chooseMemory(false),
                "STO", "Lưu vào ô nhớ", () -> chooseMemory(true)));
        row(keypad, key("sin", "Sin", "sin(", "sin⁻¹", "Arcsin", "asin("),
            key("cos", "Cosin", "cos(", "cos⁻¹", "Arccosin", "acos("),
            key("tan", "Tang", "tan(", "tan⁻¹", "Arctang", "atan("),
            key("log", "Logarit cơ số 10", "log(", "10ˣ", "Mười mũ", "10^("),
            key("ln", "Logarit tự nhiên", "ln(", "eˣ", "E mũ", "exp("));
        row(keypad, key("√", "Căn bậc hai", "sqrt(", "∛", "Căn bậc ba", "cbrt("),
            key("x²", "Bình phương", "^2", "x³", "Lập phương", "^3"),
            key("xʸ", "Lũy thừa", "^", "1/x", "Nghịch đảo", "^(-1)"),
            key("(", "Mở ngoặc", "(", "nCr", "Tổ hợp", "ncr("),
            key(")", "Đóng ngoặc", ")", "nPr", "Chỉnh hợp", "npr("));
        row(keypad, actionKey("S↔D", "Đổi phân số và thập phân", this::toggleFraction,
                "°′″", "Độ phút giây", this::showDegrees),
            button("ENG", "Định dạng kỹ thuật", keyColor, this::showEngineering),
            button("hyp", "Chọn hàm hyperbol", keyColor, this::showHyperbolic),
            key("logₐ", "Logarit cơ số tùy chọn", "logb(", "ⁿ√", "Căn bậc tùy chọn", "root("),
            key("a/b", "Nhập phân số", "÷", "%", "Phần trăm", "%"));
        row(keypad, actionKey("M+", "Cộng kết quả vào bộ nhớ M", () -> adjustMemory(true),
                "M−", "Trừ kết quả khỏi bộ nhớ M", () -> adjustMemory(false)),
            button("CONST", "Hằng số vật lý", keyColor, () -> showAdvanced(11)),
            button("CONV", "Đổi đơn vị", keyColor, () -> showAdvanced(12)),
            key("π", "Pi", "π", "e", "Hằng số Euler", "e"),
            actionKey("FACT", "Phân tích thừa số nguyên tố", this::showFactors,
                "÷R", "Chia lấy thương và số dư", () -> showAdvanced(16)));
        row(numeric, key("7","Bảy","7"), key("8","Tám","8"), key("9","Chín","9"),
            button("DEL","Xóa ký tự",controlColor,this::delete),
            button("AC","Xóa biểu thức và kết quả",controlColor,this::clear));
        row(numeric, key("4","Bốn","4"), key("5","Năm","5"), key("6","Sáu","6"),
            key("×","Dấu nhân","×"), key("÷","Chia","÷"));
        row(numeric, key("1","Một","1"), key("2","Hai","2"), key("3","Ba","3"),
            key("+","Cộng","+"), key("−","Trừ hoặc số âm","−"));
        row(numeric, key("0","Số không","0"), key(".","Chấm thập phân",".",",","Phân cách đối số",","),
            key("×10ˣ","Nhân mười mũ","×10^(","π","Pi","π"),
            key("Ans","Kết quả trước","Ans","x!","Giai thừa","!"),
            button("=","Bằng, tính kết quả",accentColor,this::evaluate));
        row(numeric, button("Hàm", "Thêm hàm và hằng số", controlColor, this::showFunctions));
        setShift(shift);
    }

    private void showBasicKeys(LinearLayout keypad) {
        row(keypad, button("AC", "Xóa biểu thức và kết quả", controlColor, this::clear),
            button("⌫", "Xóa ký tự", controlColor, this::delete),
            button("( )", "Mở hoặc đóng ngoặc", controlColor, this::insertBasicParenthesis),
            button("÷", "Chia", controlColor, () -> insert("÷", "Chia")));
        row(keypad, key("7", "Bảy", "7"), key("8", "Tám", "8"), key("9", "Chín", "9"),
            button("×", "Dấu nhân", controlColor, () -> insert("×", "Dấu nhân")));
        row(keypad, key("4", "Bốn", "4"), key("5", "Năm", "5"), key("6", "Sáu", "6"),
            button("−", "Trừ hoặc số âm", controlColor, () -> insert("−", "Trừ")));
        row(keypad, key("1", "Một", "1"), key("2", "Hai", "2"), key("3", "Ba", "3"),
            button("+", "Cộng", controlColor, () -> insert("+", "Cộng")));
        row(keypad, key("%", "Phần trăm", "%"), key("0", "Số không", "0"), key(",", "Dấu phẩy thập phân", "."),
            button("=", "Bằng, tính kết quả", accentColor, this::evaluate));
    }

    private void insertBasicParenthesis() {
        String symbol = BasicInput.parenthesis(expression, cursor, replaceOnDigit);
        insert(symbol, symbol.equals("(") ? "Mở ngoặc" : "Đóng ngoặc");
    }

    private int calculatorType() { return settings.getBoolean("simple", false) ? 1 : 0; }

    private void setCalculatorType(int next) {
        int previous = calculatorType();
        if (previous == next) return;
        Bundle old = drafts[previous];
        old.putString("input", expression.toString());
        old.putInt("cursor", cursor);
        old.putString("result", resultText);
        old.putDouble("ans", ans);
        old.putDouble("preans", previousAns);
        old.putBoolean("replace", replaceOnDigit);
        old.putBoolean("has_result", hasResult);
        old.putBoolean("fraction", showingFraction);
        old.putBoolean("shift", shift);

        Bundle draft = drafts[next];
        expression.setLength(0);
        expression.append(draft.getString("input", ""));
        cursor = draft.getInt("cursor");
        resultText = draft.getString("result", "");
        ans = draft.getDouble("ans");
        previousAns = draft.getDouble("preans");
        replaceOnDigit = draft.getBoolean("replace");
        hasResult = draft.getBoolean("has_result");
        showingFraction = draft.getBoolean("fraction");
        shift = draft.getBoolean("shift");
        settings.edit().putBoolean("simple", next == 1).apply();
    }

    private int selectedTheme() {
        return Math.max(0, Math.min(THEME_NAMES.length - 1, settings.getInt("theme", 0)));
    }

    private void applyTheme() {
        int[] theme = THEMES[selectedTheme()];
        backgroundColor = theme[0];
        controlColor = theme[1];
        keyColor = theme[2];
        accentColor = theme[3];
        textColor = theme[4];
        displayColor = theme[5];
        displayTextColor = theme[6];
        accentTextColor = theme[7];
        host.getWindow().setStatusBarColor(backgroundColor);
        host.getWindow().setNavigationBarColor(backgroundColor);
        int flags = selectedTheme() == 1 ? View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR : 0;
        if (selectedTheme() == 1) {
            if (android.os.Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            else host.getWindow().setNavigationBarColor(0xff142e40);
        }
        host.getWindow().getDecorView().setSystemUiVisibility(flags);
        host.setTheme(selectedTheme() == 1 ? android.R.style.Theme_Material_Light_NoActionBar : android.R.style.Theme_Material_NoActionBar);
    }

    private void row(LinearLayout page, Button... buttons) {
        LinearLayout row = new LinearLayout(host);
        page.addView(row, new LinearLayout.LayoutParams(-1, 0, 1));
        for (Button button : buttons) {
            boolean simple = calculatorType() == 1;
            compact(button, simple ? 30 : 16);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1);
            params.setMargins(dp(2), dp(1), dp(2), dp(1));
            row.addView(button, params);
            applyTouchPreference(button);
            touchKeys.add(button);
        }
    }

    private void compact(TextView view, int maxSp) {
        view.setSingleLine(true);
        view.setHorizontallyScrolling(false);
        view.setIncludeFontPadding(false);
        view.setMinHeight(0);
        view.setMinimumHeight(0);
        view.setPadding(dp(2), 0, dp(2), 0);
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            view.setAutoSizeTextTypeUniformWithConfiguration(7, maxSp, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        } else view.setTextSize(maxSp >= 27 ? 20 : Math.min(maxSp, 13));
    }

    private Button key(String title, String label, String value) {
        return button(title, label, keyColor, () -> insert(value, label));
    }

    private Button actionKey(String title, String label, Runnable action, String altTitle, String altLabel, Runnable alternate) {
        Button key = button(title, label, keyColor, () -> {
            boolean shifted = shift;
            setShift(false);
            (shifted ? alternate : action).run();
        });
        shiftLabels.add(() -> {
            key.setText(shift ? altTitle : title);
            key.setContentDescription(shift ? altLabel : label);
        });
        return key;
    }

    private Button key(String title, String label, String value, String altTitle, String altLabel, String altValue) {
        Button key = button(title, label, keyColor, () -> {
            boolean alternate = shift;
            setShift(false);
            insert(alternate ? altValue : value, alternate ? altLabel : label);
        });
        shiftLabels.add(() -> {
            key.setText(shift ? altTitle : title);
            key.setContentDescription(shift ? altLabel : label);
        });
        return key;
    }

    private void setShift(boolean enabled) {
        shift = enabled;
        shiftButton.setText(enabled ? "SHIFT ✓" : "SHIFT");
        shiftButton.setContentDescription("Shift, chức năng phụ, " + (enabled ? "đang bật" : "đang tắt"));
        if (android.os.Build.VERSION.SDK_INT >= 30) shiftButton.setStateDescription(enabled ? "Bật" : "Tắt");
        for (Runnable update : shiftLabels) update.run();
    }

    private void insert(String value, String spoken) {
        boolean startsFresh = !value.isEmpty() && (Character.isLetterOrDigit(value.charAt(0))
            || value.equals(".") || value.equals("("));
        if (replaceOnDigit) {
            expression.setLength(0);
            if (!startsFresh) expression.append("Ans");
            cursor = expression.length();
            resultText = "";
            renderResult();
        }
        replaceOnDigit = false;
        if (expression.length() + value.length() > 600) {
            notifyText("Biểu thức quá dài.", expressionView, true);
            return;
        }
        hasResult = false;
        showingFraction = false;
        expression.insert(cursor, value);
        cursor += value.length();
        renderExpression();
        confirmEntry(value.equals("0") ? "Không" : spoken);
    }

    private void confirmEntry(String key) {
        if (readMode() == 0) notifyText(key, expressionView, false);
        else if (readMode() == 1) notifyText(expression.length() == 0 ? "Biểu thức trống"
            : SpeechText.from(expression.toString()), expressionView, true);
    }

    private void delete() {
        replaceOnDigit = false;
        if (cursor == 0) return;
        hasResult = false;
        showingFraction = false;
        String removed = expression.substring(cursor - 1, cursor);
        expression.deleteCharAt(--cursor);
        renderExpression();
        confirmEntry("Đã xóa " + SpeechText.from(removed));
    }

    private void move(int distance) {
        replaceOnDigit = false;
        cursor = Math.max(0, Math.min(expression.length(), cursor + distance));
        renderExpression();
        if (readMode() == 0) notifyText("Vị trí " + cursor, expressionView, false);
    }

    private void clear() {
        expression.setLength(0);
        cursor = 0;
        resultText = "";
        hasResult = false;
        showingFraction = false;
        replaceOnDigit = false;
        if (calculatorType() == 0) setShift(false);
        renderExpression();
        renderResult();
        confirmEntry("Đã xóa");
    }

    private void renderExpression() {
        String visible = expression.substring(0, cursor) + "│" + expression.substring(cursor);
        expressionView.setText(calculatorType() == 1 ? visible.replace('.', ',') : visible);
        expressionView.setContentDescription(expression.length() == 0 ? "Biểu thức trống"
            : "Biểu thức " + SpeechText.from(expression.toString()) + ". Con trỏ ở vị trí " + cursor);
    }

    private void renderResult() {
        resultView.setText(resultText.isEmpty() ? (calculatorType() == 1 ? "" : "Kết quả")
            : calculatorType() == 1 ? resultText.replace('.', ',') : resultText);
        resultView.setContentDescription(resultText.isEmpty() ? "Chưa có kết quả" : "Kết quả " + SpeechText.from(resultText) + ". Kích hoạt để đọc lại phép tính và kết quả.");
    }

    private void evaluate() {
        String input = expression.toString();
        try {
            double value = compile(input).at(Double.NaN);
            setValue(value);
            recordHistory(input);
            publishResult(input, "Kết quả " + SpeechText.from(resultText), resultView);
        } catch (IllegalArgumentException ex) {
            resultText = "Lỗi. " + ex.getMessage();
            hasResult = false;
            publishResult(input, resultText, resultView);
        }
        renderResult();
    }

    private void publishResult(String input, String output, View source) {
        String message = readMode() == 3 ? SpeechText.from(input) + ". " + output : output;
        notifyText(message, source, true);
    }

    private void repeat() {
        String message = "Biểu thức " + (expression.length() == 0 ? "trống" : SpeechText.from(expression.toString()))
            + ". " + (resultText.isEmpty() ? "Chưa có kết quả" : "Kết quả " + SpeechText.from(resultText));
        notifyText(message, resultView, true);
    }

    private int angle() { return settings.getInt("angle", 0); }
    private int readMode() {
        if (settings.contains("read_v11")) return settings.getInt("read_v11", 2);
        int previous = settings.getInt("read", 2);
        return previous == 1 ? 3 : previous;
    }
    private boolean speechEnabled() { return settings.getBoolean("speech", false); }

    private void updateAngle() {
        angleView.setText(ANGLE_ABBREVIATIONS[angle()]);
        angleView.setContentDescription("Đơn vị góc " + ANGLES[angle()]);
    }

    private void showAngles() {
        options("Đơn vị góc", ANGLES, angle(), selected -> {
            settings.edit().putInt("angle", selected).apply();
            updateAngle();
            notifyText("Đơn vị góc " + ANGLES[selected], angleView, true);
        });
    }

    private void options(String title, String[] labels, int checked, Consumer<Integer> change) {
        new AlertDialog.Builder(host).setTitle(title)
            .setSingleChoiceItems(labels, checked, (dialog, index) -> {
                dialog.dismiss();
                change.accept(index);
            }).setNegativeButton("Đóng", null).show();
    }

    private void showSettings() { showSettingsPage(0); }

    private void showSettingsPage(int destination) {
        settingsPage = Math.max(0, Math.min(SETTINGS_SECTIONS.length, destination));
        sizeLabels.clear();
        ScrollView scroll = new ScrollView(host);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(backgroundColor);
        LinearLayout page = vertical();
        page.setPadding(dp(16), dp(12), dp(16), dp(20));
        scroll.addView(page);
        setContentView(scroll);
        String title = settingsPage == 0 ? "Cài đặt" : SETTINGS_SECTIONS[settingsPage - 1];
        if (android.os.Build.VERSION.SDK_INT >= 28) page.setAccessibilityPaneTitle(title);
        if (settingsPage == 0) {
            addHeading(page, title);
            for (int i = 0; i < SETTINGS_SECTIONS.length; i++) {
                final int subpage = i + 1;
                String section = SETTINGS_SECTIONS[i];
                String current = sectionSummary(i);
                String label = current.isEmpty() ? section : section + ". " + current;
                Button entry = button(current.isEmpty() ? section : section + "\n" + current, label,
                    controlColor, () -> showSettingsPage(subpage));
                entry.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                addSettingsButton(page, entry);
            }
            addSettingsButton(page, button("Về máy tính", "Về máy tính", accentColor, this::showCalculator));
            return;
        }
        addSettingsButton(page, button("Về Cài đặt", "Về Cài đặt", controlColor, this::showSettings));
        addHeading(page, title);
        settingsConfirmation = text("", 15, textColor);
        page.addView(settingsConfirmation);
        switch (settingsPage) {
            case 1:
                addChoiceGroup(page, CALCULATOR_TYPES, this::calculatorType, this::setCalculatorType);
                break;
            case 2:
                addSizeControl(page, "Chiều ngang", "width");
                addSizeControl(page, "Chiều dài", "height");
                addSettingsButton(page, button("Đặt lại 100%", "Đặt hai kích thước về 100 phần trăm", keyColor, () -> {
                    settings.edit().putInt("width", 100).putInt("height", 100).apply();
                    for (Runnable refresh : sizeLabels) refresh.run();
                    confirmSetting("Đã chọn chiều ngang và chiều dài 100 phần trăm.");
                }));
                break;
            case 3:
                addChoiceGroup(page, new String[]{"Chạm một lần", "Chạm hai lần"},
                    () -> settings.getBoolean("double", false) ? 1 : 0,
                    index -> settings.edit().putBoolean("double", index == 1).apply());
                page.addView(text("Với TalkBack, chạm một lần nhập khi nhấc ngón trên phím. Chạm hai lần dùng cử chỉ kích hoạt TalkBack.", 15, textColor));
                break;
            case 4:
                addChoiceGroup(page, new String[]{"Tắt giọng của ứng dụng", "Bật giọng của ứng dụng"},
                    () -> speechEnabled() ? 1 : 0, index -> {
                        settings.edit().putBoolean("speech", index == 1).apply();
                        if (index == 0) {
                            if (tts != null) tts.stop();
                            stopAiVoice();
                        }
                    });
                addVoiceControls(page);
                break;
            case 5:
                addChoiceGroup(page, READ_MODES, this::readMode,
                    index -> settings.edit().putInt("read_v11", index).apply());
                break;
            case 6:
                TextView guide = text(GUIDE, 17, textColor);
                guide.setTextIsSelectable(true);
                guide.setLineSpacing(dp(3), 1);
                page.addView(guide);
                break;
            case 7:
                addChoiceGroup(page, THEME_NAMES, this::selectedTheme, index -> {
                    if (selectedTheme() == index) return;
                    settings.edit().putInt("theme", index).apply();
                    applyTheme();
                    showSettingsPage(7);
                });
                break;
            default: break;
        }
    }

    private String sectionSummary(int section) {
        switch (section) {
            case 0: return CALCULATOR_TYPES[calculatorType()];
            case 1: return sizePercent("width") + "% ngang · " + sizePercent("height") + "% dài";
            case 2: return settings.getBoolean("double", false) ? "Chạm hai lần" : "Chạm một lần";
            case 3: return speechEnabled() ? "Giọng ứng dụng đang bật" : "Giọng ứng dụng đang tắt";
            case 4: return READ_MODES[readMode()];
            case 6: return THEME_NAMES[selectedTheme()];
            default: return "";
        }
    }

    private void addSettingsButton(LinearLayout page, Button button) {
        button.setPadding(dp(12), dp(8), dp(12), dp(8));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(7);
        page.addView(button, params);
    }

    private void addHeading(LinearLayout page, String title) {
        TextView heading = text(title, 18, textColor);
        heading.setTypeface(null, Typeface.BOLD);
        heading.setPadding(0, dp(12), 0, dp(4));
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        page.addView(heading);
    }

    private int sizePercent(String axis) {
        return Math.max(60, Math.min(100, settings.getInt(axis, 100)));
    }

    private void addSizeControl(LinearLayout page, String name, String axis) {
        LinearLayout line = new LinearLayout(host);
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView value = text("", 16, textColor);
        Runnable refresh = () -> value.setText(name + " " + sizePercent(axis) + "%");
        refresh.run();
        sizeLabels.add(refresh);
        line.addView(value, new LinearLayout.LayoutParams(0, -2, 1));
        for (int delta : new int[]{-5, 5}) {
            String label = (delta < 0 ? "Giảm " : "Tăng ") + name.toLowerCase(VI);
            Button adjust = button(delta < 0 ? "−" : "+", label + " 5 phần trăm", keyColor, () -> {
                int next = Math.max(60, Math.min(100, sizePercent(axis) + delta));
                settings.edit().putInt(axis, next).apply();
                refresh.run();
                confirmSetting("Đã chọn " + name.toLowerCase(VI) + " " + next + " phần trăm.");
            });
            line.addView(adjust, new LinearLayout.LayoutParams(dp(58), -2));
        }
        page.addView(line);
    }

    private void addChoiceGroup(LinearLayout page, String[] names, java.util.function.IntSupplier selected, Consumer<Integer> change) {
        List<Button> choices = new ArrayList<>();
        Runnable refresh = () -> {
            for (int i = 0; i < choices.size(); i++) {
                Button option = choices.get(i);
                boolean chosen = selected.getAsInt() == i;
                option.setText((chosen ? "✓ " : "") + names[i]);
                option.setContentDescription(names[i] + (chosen ? ", đã chọn" : ""));
                option.setSelected(chosen);
            }
        };
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            Button option = button(names[i], names[i], keyColor, () -> {
                change.accept(index);
                refresh.run();
                confirmSetting("Đã chọn " + names[index] + ".");
            });
            choices.add(option);
            addSettingsButton(page, option);
        }
        refresh.run();
    }

    private void confirmSetting(String message) {
        if (settingsConfirmation == null) return;
        settingsConfirmation.setText(message);
        if (accessibility.isEnabled()) settingsConfirmation.announceForAccessibility(message);
        else if (speechEnabled() && canSpeak()) speak(message, true, settingsConfirmation);
    }

    private static final String AI_VOICE_PREFIX = "ai:";
    private static final String HOST_BRIDGE_CLASS = "com.google.android.accessibility.talkback.appstore.PluginHostBridge";

    private boolean isAiVoiceSelected() {
        return settings.getString("voice", "").startsWith(AI_VOICE_PREFIX);
    }

    private String selectedAiVoiceId() {
        String raw = settings.getString("voice", "");
        if (!raw.startsWith(AI_VOICE_PREFIX)) return null;
        String id = raw.substring(AI_VOICE_PREFIX.length());
        return id.isEmpty() ? null : id;
    }

    private boolean isAiVoiceSupported() {
        try {
            Class.forName(HOST_BRIDGE_CLASS).getMethod("isAiVoiceReady", Context.class);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean isAiVoiceReady() {
        try {
            Object r = Class.forName(HOST_BRIDGE_CLASS)
                .getMethod("isAiVoiceReady", Context.class)
                .invoke(null, host);
            return Boolean.TRUE.equals(r);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void ensureAiVoiceDownloading() {
        try {
            Class.forName(HOST_BRIDGE_CLASS)
                .getMethod("ensureAiVoiceDownloading", Context.class)
                .invoke(null, host);
        } catch (Throwable ignored) {}
    }

    private String aiVoiceDownloadStatus() {
        try {
            Object r = Class.forName(HOST_BRIDGE_CLASS)
                .getMethod("getAiVoiceDownloadStatus", Context.class)
                .invoke(null, host);
            return r instanceof String ? (String) r : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private List<String> aiVoiceIds() {
        List<String> ids = new ArrayList<>();
        try {
            Object r = Class.forName(HOST_BRIDGE_CLASS)
                .getMethod("getAiVoiceIds", Context.class)
                .invoke(null, host);
            if (r instanceof List) {
                for (Object item : (List<?>) r) {
                    if (item instanceof String && !((String) item).isEmpty()) ids.add((String) item);
                }
            }
        } catch (Throwable ignored) {}
        if (ids.isEmpty() && isAiVoiceSupported()) ids.add("ai-nu");
        return ids;
    }

    private String aiVoiceLabel(String voiceId) {
        if (voiceId == null || voiceId.isEmpty()) return "Giọng nữ AI";
        try {
            Object r = Class.forName(HOST_BRIDGE_CLASS)
                .getMethod("getAiVoiceLabel", Context.class, String.class)
                .invoke(null, host, voiceId);
            if (r instanceof String && !((String) r).isEmpty()) return (String) r;
        } catch (Throwable ignored) {}
        return "Giọng nữ AI";
    }

    private int aiQuality() {
        int q = settings.getInt("ai_quality", 1);
        return (q < 0 || q > 2) ? 1 : q;
    }

    private String aiQualityLabel(int q) {
        switch (q) {
            case 0: return "Thấp (nhanh nhất)";
            case 2: return "Cao (mượt nhất)";
            default: return "Trung bình (cân bằng)";
        }
    }

    private boolean speakWithAiVoice(String message, boolean interrupt) {
        try {
            Class.forName(HOST_BRIDGE_CLASS)
                .getMethod("speakWithAiVoice", Context.class, String.class, String.class,
                    float.class, float.class, float.class, int.class, boolean.class, int.class)
                .invoke(null, host, message, selectedAiVoiceId(), 1.0f, 1.0f, 1.0f,
                    android.media.AudioManager.STREAM_MUSIC, interrupt, aiQuality());
            return true;
        } catch (NoSuchMethodException fallback) {
            try {
                Class.forName(HOST_BRIDGE_CLASS)
                    .getMethod("speakWithAiVoice", Context.class, String.class, String.class,
                        float.class, float.class, float.class, int.class, boolean.class)
                    .invoke(null, host, message, selectedAiVoiceId(), 1.0f, 1.0f, 1.0f,
                        android.media.AudioManager.STREAM_MUSIC, interrupt);
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void stopAiVoice() {
        try {
            Class.forName(HOST_BRIDGE_CLASS).getMethod("stopAiVoice").invoke(null);
        } catch (Throwable ignored) {}
    }

    private void addVoiceControls(LinearLayout page) {
        addHeading(page, "Chọn giọng tiếng Việt");
        TextView summary = text("", 16, textColor);
        Button qualityButton = button("", "Đổi chất lượng giọng nói AI", keyColor, null);
        Runnable refresh = () -> {
            if (isAiVoiceSelected()) {
                String label = aiVoiceLabel(selectedAiVoiceId());
                String st = aiVoiceDownloadStatus();
                summary.setText(st != null && !st.isEmpty()
                    ? "Đã chọn Giọng nói AI · " + label + " (" + st + ")"
                    : "Đã chọn Giọng nói AI · " + label + " · Ngoại tuyến");
                qualityButton.setText("Chất lượng giọng nói: " + aiQualityLabel(aiQuality()));
                qualityButton.setVisibility(View.VISIBLE);
                return;
            }
            qualityButton.setVisibility(View.GONE);
            Voice voice = findVoice();
            summary.setText(voice == null ? "Đã chọn giọng mặc định tiếng Việt"
                : "Đã chọn " + voice.getName() + (voice.isNetworkConnectionRequired() ? " · Cần mạng" : " · Ngoại tuyến"));
        };
        qualityButton.setOnClickListener(v -> {
            int nextQ = (aiQuality() + 1) % 3;
            settings.edit().putInt("ai_quality", nextQ).apply();
            refresh.run();
            confirmSetting("Chất lượng giọng nói: " + aiQualityLabel(nextQ));
        });
        refresh.run();
        page.addView(summary);
        page.addView(button("Đổi giọng", "Đổi sang giọng tiếng Việt kế tiếp", keyColor, () -> {
            List<String> keys = new ArrayList<>();
            keys.add("");
            for (String aiId : aiVoiceIds()) keys.add(AI_VOICE_PREFIX + aiId);
            for (Voice v : vietnameseVoices()) keys.add(v.getName());
            if (keys.size() <= 1) {
                confirmSetting("Thiết bị chưa cung cấp giọng tiếng Việt để chọn.");
                return;
            }
            String current = settings.getString("voice", "");
            int idx = keys.indexOf(current);
            String next = keys.get((idx + 1) % keys.size());
            settings.edit().putString("voice", next).apply();
            if (next.startsWith(AI_VOICE_PREFIX) && !isAiVoiceReady()) {
                ensureAiVoiceDownloading();
                refresh.run();
                confirmSetting("Đang tải xuống dữ liệu giọng nói…");
                return;
            }
            refresh.run();
            confirmSetting(summary.getText().toString());
        }));
        page.addView(qualityButton);
        page.addView(button("Nghe thử", "Nghe thử giọng đã chọn", keyColor, () -> {
            if (isAiVoiceSelected() && !isAiVoiceReady()) {
                ensureAiVoiceDownloading();
                confirmSetting("Đang tải xuống dữ liệu giọng nói…");
                return;
            }
            speak("Một nhân hai bằng hai", true, summary);
        }));
    }

    private List<Voice> vietnameseVoices() {
        List<Voice> voices = new ArrayList<>();
        if (speechReady) {
            java.util.Set<Voice> installed = tts.getVoices();
            if (installed != null) {
                for (Voice voice : installed) if ("vi".equals(voice.getLocale().getLanguage())) voices.add(voice);
            }
        }
        voices.sort(Comparator.comparing(Voice::isNetworkConnectionRequired).thenComparing(Voice::getName));
        return voices;
    }

    private Voice findVoice() {
        String name = settings.getString("voice", "");
        if (name.startsWith(AI_VOICE_PREFIX)) return null;
        for (Voice voice : vietnameseVoices()) if (voice.getName().equals(name)) return voice;
        return null;
    }

    private boolean canSpeak() {
        if (isAiVoiceSelected() && isAiVoiceReady()) return true;
        return speechReady && (findVoice() != null || tts.isLanguageAvailable(VI) >= TextToSpeech.LANG_AVAILABLE);
    }

    private void notifyText(String message, View source, boolean interrupt) {
        if (speechEnabled()) speak(message, interrupt, source);
        else if (accessibility.isEnabled()) source.announceForAccessibility(message);
    }

    private void speak(String message, boolean interrupt, View source) {
        if (isAiVoiceSelected()) {
            if (isAiVoiceReady() && speakWithAiVoice(message, interrupt)) return;
            if (!isAiVoiceReady()) ensureAiVoiceDownloading();
        }
        if (speechReady && (findVoice() != null || tts.isLanguageAvailable(VI) >= TextToSpeech.LANG_AVAILABLE)) {
            Voice voice = findVoice();
            int voiceStatus = voice == null ? tts.setLanguage(VI) : tts.setVoice(voice);
            if (voiceStatus >= TextToSpeech.SUCCESS) {
                int queue = interrupt ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD;
                int max = TextToSpeech.getMaxSpeechInputLength();
                boolean complete = true;
                for (int start = 0; start < message.length();) {
                    int end = Math.min(message.length(), start + max);
                    if (end < message.length()) {
                        int space = message.lastIndexOf(' ', end);
                        if (space > start) end = space;
                    }
                    String id = Long.toString(SystemClock.uptimeMillis()) + "-" + start;
                    if (tts.speak(message.substring(start, end), queue, null, id) != TextToSpeech.SUCCESS) {
                        complete = false;
                        break;
                    }
                    queue = TextToSpeech.QUEUE_ADD;
                    start = end;
                }
                if (complete) return;
            }
        }
        if (accessibility.isEnabled()) source.announceForAccessibility(message);
        else Toast.makeText(host, "Chưa phát được giọng tiếng Việt.", Toast.LENGTH_SHORT).show();
    }

    private Calculator.Expression compile(String input) {
        java.util.Map<String, Double> memory = new java.util.HashMap<>();
        for (String name : VARIABLES) {
            memory.put(name.toLowerCase(Locale.ROOT), Double.longBitsToDouble(settings.getLong("memory_" + name, 0L)));
        }
        memory.put("preans", previousAns);
        return Calculator.compile(input, angle(), ans, memory);
    }

    private void setValue(double value) {
        resultText = Calculator.format(value);
        previousAns = ans;
        ans = value;
        hasResult = true;
        showingFraction = false;
        replaceOnDigit = true;
    }

    private void askX(boolean solve) {
        if (expression.length() == 0) {
            notifyText("Hãy nhập biểu thức theo x trước.", expressionView, true);
            return;
        }
        LinearLayout content = vertical();
        content.setPadding(dp(18), 0, dp(18), 0);
        EditText input = new EditText(host);
        input.setId(View.generateViewId());
        TextView label = text(solve ? "Giá trị x bắt đầu" : "Giá trị x", 16, textColor);
        label.setLabelFor(input.getId());
        input.setSingleLine(true);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            | android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        input.setText(solve ? "1" : "0");
        input.selectAll();
        content.addView(label);
        content.addView(input);
        AlertDialog dialog = new AlertDialog.Builder(host).setTitle(solve ? "SOLVE" : "CALC")
            .setView(content).setNegativeButton("Hủy", null).setPositiveButton("Tính", null).create();
        dialog.setOnShowListener(unused -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                double initial = compile(input.getText().toString()).at(Double.NaN);
                String source = expression.toString();
                String[] sides = source.split("=", -1);
                if (sides.length > 2 || (!solve && sides.length != 1)) throw Calculator.error("Biểu thức có dấu bằng cần SOLVE.");
                Calculator.Expression left = compile(sides[0]);
                Calculator.Expression right = sides.length == 2 ? compile(sides[1]) : x -> 0;
                double value = solve ? ResultTools.solve(x -> Calculator.finite(left.at(x) - right.at(x)), initial) : left.at(initial);
                setValue(value);
                dialog.dismiss();
                renderResult();
                publishResult(source, (solve ? "Nghiệm x xấp xỉ " : "Kết quả ") + SpeechText.from(resultText), resultView);
            } catch (IllegalArgumentException error) {
                input.setError(error.getMessage());
                notifyText(error.getMessage(), input, true);
            }
        }));
        dialog.show();
    }

    private void chooseVariable() {
        String[] names = {"x", "A", "B", "C", "D", "F", "M", "Y", "Dấu bằng để giải phương trình"};
        options("ALPHA · Chèn biến hoặc dấu bằng", names, -1, index -> {
            String symbol = index == names.length - 1 ? "=" : names[index];
            insert(symbol, names[index]);
        });
    }

    private void chooseMemory(boolean store) {
        if (store && !hasResult) {
            notifyText("Hãy tính kết quả trước khi lưu.", resultView, true);
            return;
        }
        String[] labels = new String[VARIABLES.length];
        for (int i = 0; i < labels.length; i++) {
            double value = Double.longBitsToDouble(settings.getLong("memory_" + VARIABLES[i], 0L));
            labels[i] = VARIABLES[i] + ", " + Calculator.format(value);
        }
        options(store ? "STO · Lưu kết quả" : "RCL · Chèn ô nhớ", labels, -1, index -> {
            String name = VARIABLES[index];
            if (store) {
                settings.edit().putLong("memory_" + name, Double.doubleToRawLongBits(ans)).apply();
                notifyText("Đã lưu vào " + name, resultView, true);
            } else insert(name, name);
        });
    }

    private void adjustMemory(boolean add) {
        if (!hasResult) {
            notifyText("Hãy tính kết quả trước khi cập nhật ô nhớ M.", resultView, true);
            return;
        }
        double current = Double.longBitsToDouble(settings.getLong("memory_M", 0L));
        try {
            double value = Calculator.finite(add ? current + ans : current - ans);
            settings.edit().putLong("memory_M", Double.doubleToRawLongBits(value)).apply();
            notifyText("Bộ nhớ M bằng " + SpeechText.from(Calculator.format(value)), resultView, true);
        } catch (IllegalArgumentException error) { notifyText(error.getMessage(), resultView, true); }
    }

    private void showHyperbolic() {
        String[] names = {"Sin hyperbol", "Cosin hyperbol", "Tang hyperbol"};
        String[] values = {"sinh(", "cosh(", "tanh("};
        options("Hàm hyperbol", names, -1, index -> insert(values[index], names[index]));
    }

    private boolean hasValue() {
        if (hasResult) return true;
        notifyText("Hãy tính kết quả trước khi đổi dạng.", resultView, true);
        return false;
    }

    private void toggleFraction() {
        if (!hasValue()) return;
        try {
            boolean next = !showingFraction;
            showFormatted(next ? ResultTools.fraction(ans) : Calculator.format(ans), next);
        } catch (IllegalArgumentException error) { notifyText(error.getMessage(), resultView, true); }
    }

    private void showEngineering() {
        if (hasValue()) showFormatted(ResultTools.engineering(ans), false);
    }

    private void showDegrees() {
        if (!hasValue()) return;
        try {
            double degrees = ans * Calculator.factor(angle()) / Calculator.factor(0);
            showFormatted(ResultTools.degrees(degrees), false);
        } catch (IllegalArgumentException error) { notifyText(error.getMessage(), resultView, true); }
    }

    private void showFormatted(String value, boolean fraction) {
        resultText = value;
        showingFraction = fraction;
        renderResult();
        notifyText("Kết quả " + SpeechText.from(resultText), resultView, true);
    }

    private void showFactors() {
        try {
            double value = hasResult ? ans : compile(expression.toString()).at(Double.NaN);
            showFormatted(ResultTools.factors(value), false);
        } catch (IllegalArgumentException error) { notifyText(error.getMessage(), resultView, true); }
    }

    private void recordHistory(String input) {
        if (history.isEmpty() || !history.get(0).equals(input)) history.add(0, input);
        if (history.size() > 30) history.remove(history.size()-1);
        settings.edit().putString("history", new org.json.JSONArray(history).toString()).apply();
    }

    private void showHistory() {
        if (history.isEmpty()) {
            notifyText("Chưa có phép tính trong lịch sử.", expressionView, true);
            return;
        }
        String[] entries = history.toArray(new String[0]);
        String[] labels = java.util.Arrays.stream(entries).map(SpeechText::from).toArray(String[]::new);
        options("Lịch sử · Chọn biểu thức để dùng lại", labels, -1, index -> {
            expression.setLength(0);
            expression.append(entries[index]);
            cursor = expression.length();
            replaceOnDigit = false;
            hasResult = false;
            showingFraction = false;
            resultText = "";
            renderExpression();
            renderResult();
            notifyText("Đã chọn " + labels[index], expressionView, true);
        });
    }

    private void showFunctions() {
        String[] names = {"Biến x", "Số pi", "Hằng số Euler", "Giá trị tuyệt đối", "Phần trăm", "Số ngẫu nhiên",
            "Dấu phân cách đối số", "Logarit cơ số tùy chọn", "Phần dư", "Sin hyperbol", "Cosin hyperbol", "Tang hyperbol"};
        String[] values = {"x","π","e","abs(","%","rand()",",","logb(","mod(","sinh(","cosh(","tanh("};
        String[] extra = {"GCD · Ước chung lớn nhất", "LCM · Bội chung nhỏ nhất", "RanInt · Số nguyên ngẫu nhiên",
            "Int · Phần nguyên", "Intg · Làm tròn xuống", "PreAns · Kết quả trước Ans",
            "Σ và ∏ · Tổng và tích", "Pol và Rec · Đổi tọa độ", "RATIO · Tỷ lệ", "Lịch sử tính"};
        String[] extraValues = {"gcd(", "lcm(", "ranint(", "int(", "intg(", "PreAns"};
        String[] all = java.util.Arrays.copyOf(names, names.length + extra.length);
        System.arraycopy(extra, 0, all, names.length, extra.length);
        options("Hàm và hằng số", all, -1, index -> {
            if (index < names.length) insert(values[index], names[index]);
            else {
                int command = index - names.length;
                if (command < extraValues.length) insert(extraValues[command], all[index]);
                else if (command == 9) showHistory();
                else showAdvanced(new int[]{14, 15, 13}[command - extraValues.length]);
            }
        });
    }

    private void showModes() {
        options("Chọn chế độ", Advanced.TITLES, -1, this::showAdvanced);
    }

    private void showAdvanced(int mode) {
        showAdvanced(mode, Advanced.EXAMPLES[mode]);
    }

    private void showAdvanced(int mode, String example) {
        ScrollView scroll = new ScrollView(host);
        LinearLayout content = vertical();
        content.setPadding(dp(16), 0, dp(16), dp(12));
        scroll.addView(content);
        EditText input = new EditText(host);
        input.setId(View.generateViewId());
        TextView instructions = text(Advanced.INSTRUCTIONS[mode], 16, textColor);
        instructions.setLabelFor(input.getId());
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(6000)});
        input.setMinLines(2);
        input.setText(example);
        content.addView(instructions);
        content.addView(input);
        Button calculate = button("Tính kết quả", "Tính kết quả", accentColor, () -> {});
        content.addView(calculate);
        TextView output = text("Chưa có kết quả", 17, accentColor);
        output.setTextIsSelectable(true);
        content.addView(output);
        AlertDialog dialog = new AlertDialog.Builder(host).setTitle(Advanced.TITLES[mode])
            .setView(scroll).setNegativeButton("Đóng", null).create();
        calculate.setOnClickListener(view -> {
            String value;
            try { value = Advanced.compute(mode, input.getText().toString(), angle(), ans); }
            catch (IllegalArgumentException e) { value = "Lỗi. " + e.getMessage(); }
            output.setText(value);
            publishResult(input.getText().toString(), "Kết quả. " + SpeechText.from(value), output);
        });
        dialog.show();
    }
}
