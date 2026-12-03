package com.Braille;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;

public final class Grade2Browse implements DialogInterface.OnClickListener, View.OnClickListener {
    private final MainActivity activity;
    private AlertDialog menu;

    private Grade2Browse(MainActivity mainActivity) {
        this.activity = mainActivity;
    }

    public static void open(MainActivity mainActivity) {
        String[] strArr = {"Ký hiệu, phụ âm, nhóm nguyên âm và vần", "Từ gõ tắt thường dùng", "Cụm từ tiện ích", "Mục cá nhân", "Tra chuỗi, thêm hoặc sửa mục", "Tra theo tên hoặc tổ hợp chấm"};
        Grade2Browse grade2Browse = new Grade2Browse(mainActivity);
        ScrollView scrollView = new ScrollView(mainActivity);
        LinearLayout linearLayout = new LinearLayout(mainActivity);
        linearLayout.setOrientation(1);
        int length = strArr.length;
        for (int i = 0; i < length; i++) {
            Button button = new Button(mainActivity);
            button.setText(strArr[i]);
            button.setAllCaps(false);
            button.setTag(Integer.valueOf(i));
            button.setOnClickListener(grade2Browse);
            linearLayout.addView(button);
        }
        scrollView.addView(linearLayout);
        AlertDialog.Builder builder = new AlertDialog.Builder(mainActivity);
        builder.setTitle("Bảng gõ tắt");
        builder.setView(scrollView);
        builder.setNegativeButton("Đóng", (DialogInterface.OnClickListener) null);
        grade2Browse.menu = builder.show();
    }

    public static void showEntries(MainActivity mainActivity, String[] strArr) {
        EditableSymbolRows.open(mainActivity, "Nội dung và chuỗi chấm", strArr, false);
    }

    @Override // android.content.DialogInterface.OnClickListener
    public void onClick(DialogInterface dialogInterface, int i) {
        String[] items;
        MainActivity mainActivity = this.activity;
        if (i == 5) {
            Grade2Read.open(mainActivity);
            return;
        }
        if (i == 4) {
            Grade2Editor.open(mainActivity);
            return;
        }
        if (i == 3) {
            items = Grade2Editor.listPersonal(mainActivity);
        } else {
            if (i == 1) {
                Grade2WordGroups.open(mainActivity);
                return;
            }
            items = Grade2Catalog.items(i);
        }
        if (items.length == 0) {
            mainActivity.announceDotLocator("Chưa có mục cá nhân. Chọn Tra chuỗi, thêm hoặc sửa mục để bổ sung.");
        } else {
            showEntries(mainActivity, items);
        }
    }

    @Override // android.view.View.OnClickListener
    public void onClick(View view) {
        int intValue = ((Integer) view.getTag()).intValue();
        AlertDialog alertDialog = this.menu;
        if (alertDialog != null) {
            alertDialog.dismiss();
            onClick(alertDialog, intValue);
        }
    }
}
