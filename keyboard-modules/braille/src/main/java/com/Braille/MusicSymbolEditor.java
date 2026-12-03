package com.Braille;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

public final class MusicSymbolEditor implements DialogInterface.OnClickListener, View.OnClickListener {
    private final MainActivity activity;
    private EditText dots;
    private AlertDialog editor;
    private EditText text;

    public MusicSymbolEditor(MainActivity mainActivity) {
        this.activity = mainActivity;
    }

    private static String read(EditText editText) {
        return editText.getText().toString().trim();
    }

    @Override // android.content.DialogInterface.OnClickListener
    public void onClick(DialogInterface dialogInterface, int i) {
        MainActivity mainActivity = this.activity;
        LinearLayout linearLayout = new LinearLayout(mainActivity);
        linearLayout.setOrientation(1);
        EditText editText = new EditText(mainActivity);
        editText.setHint("Ký hiệu hoặc nội dung sẽ chèn");
        editText.setSingleLine(true);
        this.text = editText;
        linearLayout.addView(editText);
        EditText editText2 = new EditText(mainActivity);
        editText2.setHint("Tổ hợp chấm từ 1 đến 8");
        editText2.setSingleLine(true);
        editText2.setInputType(2);
        this.dots = editText2;
        linearLayout.addView(editText2);
        Button button = new Button(mainActivity);
        button.setText("Lưu ký hiệu");
        button.setAllCaps(false);
        button.setOnClickListener(this);
        linearLayout.addView(button);
        AlertDialog.Builder builder = new AlertDialog.Builder(mainActivity);
        builder.setTitle("Thêm ký hiệu thanh nhạc");
        builder.setView(linearLayout);
        builder.setNegativeButton("Hủy", (DialogInterface.OnClickListener) null);
        this.editor = builder.show();
    }

    @Override // android.view.View.OnClickListener
    public void onClick(View view) {
        String str;
        MainActivity mainActivity = this.activity;
        EditText editText = this.text;
        String read = read(editText);
        if (read.isEmpty()) {
            str = "Hãy nhập ký hiệu hoặc nội dung cần chèn.";
        } else {
            editText = this.dots;
            String normalize = EmojiDots.normalize(read(editText));
            if (normalize.isEmpty()) {
                str = "Nhập các số chấm từ 1 đến 8, ví dụ 178.";
            } else {
                String lookup = MusicSymbols.lookup(mainActivity, normalize);
                if (lookup == null || lookup.isEmpty()) {
                    SharedPreferences.Editor edit = MusicSymbols.prefs(mainActivity).edit();
                    edit.putString(normalize, read);
                    edit.apply();
                    this.editor.dismiss();
                    MusicSymbols.open(mainActivity);
                    str = "Đã thêm ký hiệu với tổ hợp ".concat(normalize);
                    mainActivity.announceDotLocator(str);
                }
                str = "Tổ hợp này đã có ký hiệu. Hãy chọn tổ hợp khác hoặc sửa mục hiện có.";
            }
        }
        editText.setError(str);
        mainActivity.announceDotLocator(str);
    }
}
