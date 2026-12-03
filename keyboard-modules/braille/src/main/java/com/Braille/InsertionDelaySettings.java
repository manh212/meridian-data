package com.Braille;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;

public final class InsertionDelaySettings implements View.OnClickListener, DialogInterface.OnClickListener {
    private final MainActivity activity;

    private InsertionDelaySettings(MainActivity mainActivity) {
        this.activity = mainActivity;
    }

    public static void addTo(MainActivity mainActivity, LinearLayout linearLayout) {
        Button button = new Button(mainActivity);
        button.setAllCaps(false);
        button.setText("Độ trễ chèn ký tự");
        button.setOnClickListener(new InsertionDelaySettings(mainActivity));
        linearLayout.addView(button);
    }

    public static int delay(Context context) {
        switch (selected(context)) {
            case 1:
                return 50;
            case 2:
                return 100;
            case 3:
                return 200;
            default:
                return 0;
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("BraillePhoneBreakthroughV2Prefs", 0);
    }

    private static int selected(Context context) {
        return prefs(context).getInt("chord_insertion_delay_choice", 0);
    }

    @Override // android.content.DialogInterface.OnClickListener
    public void onClick(DialogInterface dialogInterface, int i) {
        MainActivity mainActivity = this.activity;
        SharedPreferences.Editor edit = prefs(mainActivity).edit();
        edit.putInt("chord_insertion_delay_choice", i);
        edit.apply();
        dialogInterface.dismiss();
        mainActivity.announceDotLocator("Đã đổi độ trễ chèn ký tự.");
    }

    @Override // android.view.View.OnClickListener
    public void onClick(View view) {
        MainActivity mainActivity = this.activity;
        AlertDialog.Builder builder = new AlertDialog.Builder(mainActivity);
        builder.setTitle("Độ trễ chèn ký tự\nChèn ngay hoặc chờ thêm sau khi đã nhận đủ chấm.");
        ChoiceSpeech.items(builder, new String[]{"Chèn ngay", "Chờ 50 ms", "Chờ 100 ms", "Chờ 200 ms"}, selected(mainActivity), this);
        builder.show();
    }
}
