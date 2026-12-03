package com.Braille;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.widget.EditText;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;

public final class Grade2Editor implements DialogInterface.OnClickListener {
    private final MainActivity activity;
    private final EditText result;
    private final EditText sequence;

    private Grade2Editor(MainActivity mainActivity, EditText editText, EditText editText2) {
        this.activity = mainActivity;
        this.sequence = editText;
        this.result = editText2;
    }

    public static String[] listPersonal(Context context) {
        Map<String, ?> all = prefs(context).getAll();
        all.size();
        ArrayList arrayList = new ArrayList();
        for (Map.Entry<String, ?> entry : all.entrySet()) {
            String str = (String) entry.getValue();
            if (!str.isEmpty()) {
                String key = entry.getKey();
                for (String str2 : str.split("\\|")) {
                    arrayList.add(str2.concat(" — ").concat(key));
                }
            }
        }
        String[] strArr = (String[]) arrayList.toArray(new String[0]);
        Arrays.sort(strArr);
        return strArr;
    }

    public static String lookup(Context context, String str) {
        return prefs(context).getString(str, null);
    }

    public static void open(MainActivity mainActivity) {
        LinearLayout linearLayout = new LinearLayout(mainActivity);
        linearLayout.setOrientation(1);
        EditText editText = new EditText(mainActivity);
        editText.setHint("Chuỗi ô, ví dụ 2456-56-125");
        editText.setSingleLine(true);
        linearLayout.addView(editText);
        EditText editText2 = new EditText(mainActivity);
        editText2.setHint("Nội dung chèn khi chốt");
        linearLayout.addView(editText2);
        Grade2Editor grade2Editor = new Grade2Editor(mainActivity, editText, editText2);
        AlertDialog.Builder builder = new AlertDialog.Builder(mainActivity);
        builder.setTitle("Bảng gõ tắt");
        builder.setMessage("Nhập chuỗi để tra, thêm hoặc sửa một mục. Mục cá nhân được ưu tiên. Bỏ trống nội dung và bấm Lưu để dùng lại bảng có sẵn.");
        builder.setView(linearLayout);
        builder.setPositiveButton("Lưu", grade2Editor);
        builder.setNeutralButton("Tra chuỗi", grade2Editor);
        builder.setNegativeButton("Đóng", (DialogInterface.OnClickListener) null);
        builder.show();
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("BrailleGrade2Custom", 0);
    }

    private static void save(Context context, String str, String str2) {
        SharedPreferences.Editor edit = prefs(context).edit();
        if (str2.isEmpty()) {
            edit.remove(str);
        } else {
            edit.putString(str, str2);
        }
        edit.apply();
    }

    @Override // android.content.DialogInterface.OnClickListener
    public void onClick(DialogInterface dialogInterface, int i) {
        MainActivity mainActivity = this.activity;
        String trim = this.sequence.getText().toString().trim();
        String str = "Chuỗi cần dùng số chấm từ 1 đến 6, phân cách các ô bằng gạch ngang. Nội dung không dùng dấu gạch đứng.";
        if (trim.matches("[1-6]{1,6}(-[1-6]{1,6}){0,31}")) {
            if (i == -3) {
                String lookup = Grade2Buffer.lookup(mainActivity, trim);
                str = (lookup == null || lookup.isEmpty()) ? "Chưa có chuỗi này trong bảng." : lookup.replace("|", ", ");
            } else {
                String charSequence = this.result.getText().toString();
                if (!charSequence.contains("|")) {
                    save(mainActivity, trim, charSequence);
                    str = "Đã cập nhật mục gõ tắt.";
                }
            }
        }
        mainActivity.announceDotLocator(str);
    }
}
