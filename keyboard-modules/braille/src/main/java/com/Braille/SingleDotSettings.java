package com.Braille;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;

public final class SingleDotSettings implements View.OnClickListener, DialogInterface.OnClickListener {
    private final MainActivity activity;

    private SingleDotSettings(MainActivity mainActivity) {
        this.activity = mainActivity;
    }

    public static void addTo(MainActivity mainActivity, LinearLayout linearLayout) {
        Button button = new Button(mainActivity);
        button.setAllCaps(false);
        button.setText("Chỉnh riêng một chấm");
        button.setOnClickListener(new SingleDotSettings(mainActivity));
        linearLayout.addView(button);
    }

    public static boolean read(Context context, View view, boolean z, float[] fArr, float[] fArr2) {
        String str;
        String str2;
        String str3;
        float f;
        float f2;
        SharedPreferences sharedPreferences = context.getSharedPreferences("BraillePhoneBreakthroughV2Prefs", 0);
        if (!z) {
            str = "use_calibrated_points";
            str2 = "cal_x_";
            str3 = "cal_y_";
            int width = view.getWidth();
            if (width > 0) {
                f = width;
                int height = view.getHeight();
                f2 = height > 0 ? height : 1.0f;
            }
            return false;
        }
        str = "eight_cal_valid";
        str2 = "eight_cal_x_";
        str3 = "eight_cal_y_";
        f = 1.0f;
        f2 = 1.0f;
        boolean z2 = sharedPreferences.getBoolean(str, false);
        if (z2) {
            int length = fArr.length;
            for (int i = 1; i < length; i++) {
                String num = Integer.toString(i);
                fArr[i] = sharedPreferences.getFloat(str2.concat(num), 0.0f) / f;
                fArr2[i] = sharedPreferences.getFloat(str3.concat(num), 0.0f) / f2;
            }
            return z2;
        }
        return false;
    }

    @Override // android.content.DialogInterface.OnClickListener
    public void onClick(DialogInterface dialogInterface, int i) {
        this.activity.openSingleDotAdjustment(i + 1);
    }

    @Override // android.view.View.OnClickListener
    public void onClick(View view) {
        MainActivity mainActivity = this.activity;
        int i = ((EightDotMode.isEnabled(mainActivity) ? 1 : 0) * 2) + 6;
        String[] strArr = new String[i];
        for (int i2 = 0; i2 < i; i2++) {
            strArr[i2] = "Chấm ".concat(Integer.toString(i2 + 1));
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(mainActivity);
        builder.setTitle("Chọn chấm cần chỉnh");
        builder.setItems(strArr, this);
        builder.show();
    }
}
