package com.Braille;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;

public final class EightDotMode implements CompoundButton.OnCheckedChangeListener {
    private final SharedPreferences preferences;

    private EightDotMode(SharedPreferences sharedPreferences) {
        this.preferences = sharedPreferences;
    }

    public static void addCheckBox(Context context, LinearLayout linearLayout) {
        CheckBox checkBox = new CheckBox(context);
        checkBox.setText("Sử dụng bố cục 8 chấm");
        checkBox.setChecked(isEnabled(context));
        OptionSpeech.attach(checkBox, new EightDotMode(preferences(context)));
        linearLayout.addView(checkBox);
    }

    private static String coordinateKey(int i, String str) {
        return str.concat(Integer.toString(i));
    }

    private static void drawCalibrated(View view, Canvas canvas, Paint paint, SharedPreferences sharedPreferences) {
        float width = view.getWidth();
        float height = view.getHeight();
        paint.setTextSize(width / 16.0f);
        for (int i = 1; i <= 8; i++) {
            canvas.drawText(Integer.toString(i), sharedPreferences.getFloat(coordinateKey(i, "eight_cal_x_"), 0.0f) * width, sharedPreferences.getFloat(coordinateKey(i, "eight_cal_y_"), 0.0f) * height, paint);
        }
    }

    public static void drawGrid(View view, Canvas canvas) {
        canvas.drawColor(-16777216);
        Paint paint = new Paint(1);
        paint.setColor(-1);
        paint.setTextAlign(Paint.Align.CENTER);
        Context context = view.getContext();
        if (useCalibrated(context)) {
            drawCalibrated(view, canvas, paint, preferences(context));
            return;
        }
        float width = view.getWidth() / 4.0f;
        float height = view.getHeight() / 4.0f;
        paint.setTextSize(width * 0.25f);
        int i = 0;
        while (i < 8) {
            float f = ((i % 4) + 0.5f) * width;
            float f2 = (i >= 4 ? 3.0f : 1.0f) * height;
            canvas.drawText(Integer.toString(resolve(view, f, f2)), f, f2, paint);
            i++;
        }
    }

    public static String extendedCell(String str) {
        if (str.indexOf(55) < 0 && str.indexOf(56) < 0) {
            return null;
        }
        int i = 0;
        int length = str.length();
        for (int i2 = 0; i2 < length; i2++) {
            int charAt = str.charAt(i2) - '1';
            if (charAt < 0 || charAt > 7) {
                return null;
            }
            i |= 1 << charAt;
        }
        return String.valueOf((char) (i + 10240));
    }

    public static boolean isEnabled(Context context) {
        return preferences(context).getBoolean("eight_dot_fixed_layout", false);
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("BraillePhoneBreakthroughV2Prefs", 0);
    }

    public static void resetPoints(Context context) {
        SharedPreferences.Editor edit = preferences(context).edit();
        edit.putBoolean("eight_cal_valid", false);
        edit.apply();
    }

    public static int resolve(View view, float f, float f2) {
        int height;
        int width = view.getWidth();
        if (width <= 0 || (height = view.getHeight()) <= 0) {
            return 1;
        }
        int min = Math.min(Math.max((int) ((f * 4.0f) / width), 0), 3);
        if (f2 < height / 2.0f) {
            if (min != 3) {
                return min + 1;
            }
            return 7;
        }
        if (min != 3) {
            return min + 4;
        }
        return 8;
    }

    public static int resolveCalibrated(View view, float f, float f2) {
        int height;
        Context context = view.getContext();
        if (useCalibrated(context)) {
            SharedPreferences preferences = preferences(context);
            int width = view.getWidth();
            if (width > 0 && (height = view.getHeight()) > 0) {
                float f3 = width;
                float f4 = height;
                int i = 1;
                float f5 = Float.MAX_VALUE;
                for (int i2 = 1; i2 <= 8; i2++) {
                    float f6 = f - (preferences.getFloat(coordinateKey(i2, "eight_cal_x_"), 0.0f) * f3);
                    float f7 = f2 - (preferences.getFloat(coordinateKey(i2, "eight_cal_y_"), 0.0f) * f4);
                    float f8 = (f6 * f6) + (f7 * f7);
                    if (f8 < f5) {
                        f5 = f8;
                        i = i2;
                    }
                }
                return TouchRadiusSettings.limit(view, f5, i);
            }
        }
        return resolve(view, f, f2);
    }

    public static void savePoints(Context context, float[] fArr, float[] fArr2) {
        SharedPreferences.Editor edit = preferences(context).edit();
        for (int i = 1; i <= 8; i++) {
            edit.putFloat(coordinateKey(i, "eight_cal_x_"), fArr[i]);
            edit.putFloat(coordinateKey(i, "eight_cal_y_"), fArr2[i]);
        }
        edit.putBoolean("eight_cal_valid", true);
        edit.apply();
    }

    public static boolean useCalibrated(Context context) {
        return preferences(context).getBoolean("eight_cal_valid", false);
    }

    @Override // android.widget.CompoundButton.OnCheckedChangeListener
    public void onCheckedChanged(CompoundButton compoundButton, boolean z) {
        this.preferences.edit().putBoolean("eight_dot_fixed_layout", z).apply();
    }
}
