package com.Braille;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;

public final class TouchRadiusSettings implements View.OnClickListener, DialogInterface.OnClickListener {
    private final MainActivity activity;

    private TouchRadiusSettings(MainActivity mainActivity) {
        this.activity = mainActivity;
    }

    public static void addTo(MainActivity mainActivity, LinearLayout linearLayout) {
        Button button = new Button(mainActivity);
        button.setAllCaps(false);
        button.setText("Vùng nhận chạm sau hiệu chuẩn");
        button.setOnClickListener(new TouchRadiusSettings(mainActivity));
        linearLayout.addView(button);
    }

    public static int limit(View view, float f, int i) {
        int selected = selected(view.getContext());
        if (selected == 0) {
            return i;
        }
        float f2 = (selected == 1 ? 24.0f : selected == 2 ? 40.0f : 64.0f) * view.getResources().getDisplayMetrics().density;
        if (f > f2 * f2) {
            return 0;
        }
        return i;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("BraillePhoneBreakthroughV2Prefs", 0);
    }

    private static int selected(Context context) {
        return prefs(context).getInt("calibrated_touch_radius", 0);
    }

    @Override // android.content.DialogInterface.OnClickListener
    public void onClick(DialogInterface dialogInterface, int i) {
        MainActivity mainActivity = this.activity;
        SharedPreferences.Editor edit = prefs(mainActivity).edit();
        edit.putInt("calibrated_touch_radius", i);
        edit.apply();
        dialogInterface.dismiss();
        mainActivity.announceDotLocator("Đã đổi vùng nhận chạm.");
    }

    @Override // android.view.View.OnClickListener
    public void onClick(View view) {
        MainActivity mainActivity = this.activity;
        AlertDialog.Builder builder = new AlertDialog.Builder(mainActivity);
        builder.setTitle("Vùng nhận chạm sau hiệu chuẩn");
        ChoiceSpeech.items(builder, new String[]{"Tự do: nhận điểm gần nhất", "Hẹp: bán kính 24 dp", "Vừa: bán kính 40 dp", "Rộng: bán kính 64 dp"}, selected(mainActivity), this);
        builder.show();
    }
}
