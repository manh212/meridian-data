package com.Braille;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

public final class LayoutProfileButton implements View.OnClickListener, DialogInterface.OnClickListener {
    private final MainActivity activity;
    private EditText nameInput;
    private String[] names;

    private LayoutProfileButton(MainActivity mainActivity) {
        this.activity = mainActivity;
    }

    public static void addTo(MainActivity mainActivity, LinearLayout linearLayout) {
        Button button = new Button(mainActivity);
        button.setAllCaps(false);
        button.setText("Bố cục đã lưu");
        button.setOnClickListener(new LayoutProfileButton(mainActivity));
        linearLayout.addView(button);
    }

    @Override // android.content.DialogInterface.OnClickListener
    public void onClick(DialogInterface dialogInterface, int i) {
        String[] strArr;
        String str;
        MainActivity mainActivity = this.activity;
        if (i == -1) {
            str = LayoutProfiles.save(mainActivity, this.nameInput.getText().toString().trim()) ? "Đã lưu bố cục." : "Tên bố cục cần có từ 1 đến 60 ký tự.";
        } else if (i == -3) {
            String[] names = LayoutProfiles.names(mainActivity);
            this.names = names;
            if (names.length != 0) {
                AlertDialog.Builder builder = new AlertDialog.Builder(mainActivity);
                builder.setTitle("Chọn bố cục");
                builder.setItems(names, this);
                builder.show();
                return;
            }
            str = "Chưa có bố cục đã lưu.";
        } else {
            if (i < 0 || (strArr = this.names) == null || i >= strArr.length) {
                return;
            }
            if (LayoutProfiles.restore(mainActivity, strArr[i])) {
                mainActivity.reloadLayoutProfile();
                return;
            }
            str = "Không mở được bố cục.";
        }
        mainActivity.announceDotLocator(str);
    }

    @Override // android.view.View.OnClickListener
    public void onClick(View view) {
        MainActivity mainActivity = this.activity;
        EditText editText = new EditText(mainActivity);
        editText.setHint("Tên bố cục để lưu");
        editText.setSingleLine(true);
        this.nameInput = editText;
        AlertDialog.Builder builder = new AlertDialog.Builder(mainActivity);
        builder.setTitle("Bố cục đã lưu");
        builder.setMessage("Nhập tên để lưu bố cục hiện tại. Nếu dùng lại tên cũ, bản lưu mang tên đó sẽ được cập nhật.");
        builder.setView(editText);
        builder.setPositiveButton("Lưu bố cục", this);
        builder.setNeutralButton("Chọn bố cục đã lưu", this);
        builder.setNegativeButton("Đóng", (DialogInterface.OnClickListener) null);
        builder.show();
    }
}
