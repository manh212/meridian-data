package com.Braille;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.TextView;
import java.util.ArrayList;

public final class EditableSymbolRows implements AdapterView.OnItemClickListener, AdapterView.OnItemLongClickListener, DialogInterface.OnClickListener {
    private final MainActivity activity;
    private final ArrayAdapter adapter;
    private EditText input;
    private final boolean music;
    private final ArrayList rows;
    private int selected;
    private final ArrayList shown;

    private EditableSymbolRows(MainActivity mainActivity, String[] strArr, boolean z) {
        this.activity = mainActivity;
        this.music = z;
        ArrayList arrayList = new ArrayList();
        this.rows = arrayList;
        ArrayList arrayList2 = new ArrayList();
        this.shown = arrayList2;
        for (String str : strArr) {
            String display = SymbolRowStore.display(mainActivity, str, z);
            if (!display.isEmpty()) {
                arrayList.add(str);
                arrayList2.add(display);
            }
        }
        this.adapter = new ArrayAdapter(mainActivity, android.R.layout.simple_list_item_1, arrayList2);
    }

    private void confirm(AlertDialog.Builder builder, String str) {
        builder.setPositiveButton(str, this);
        builder.setNegativeButton("Hủy", (DialogInterface.OnClickListener) null);
        builder.show();
    }

    public static void open(MainActivity mainActivity, String str, String[] strArr, boolean z) {
        EditableSymbolRows editableSymbolRows = new EditableSymbolRows(mainActivity, strArr, z);
        LinearLayout linearLayout = new LinearLayout(mainActivity);
        linearLayout.setOrientation(1);
        if (z) {
        }
        TextView textView = new TextView(mainActivity);
        textView.setText(z ? "Bật bảng để gõ ký hiệu bằng một tổ hợp chấm. Đây là mã của ứng dụng. Chọn một mục để sửa hoặc nhấn giữ để xóa." : "Chọn một mục để sửa. Nhấn giữ để xóa.");
        linearLayout.addView(textView);
        ListView listView = new ListView(mainActivity);
        listView.setAdapter((ListAdapter) editableSymbolRows.adapter);
        listView.setOnItemClickListener(editableSymbolRows);
        listView.setOnItemLongClickListener(editableSymbolRows);
        linearLayout.addView(listView, new LinearLayout.LayoutParams(-1, 0, 1.0f));
        AlertDialog.Builder builder = new AlertDialog.Builder(mainActivity);
        builder.setTitle(str);
        builder.setView(linearLayout);
        builder.setNegativeButton("Đóng", (DialogInterface.OnClickListener) null);
        if (z) {
            builder.setNeutralButton("Thêm ký hiệu", new MusicSymbolEditor(mainActivity));
        }
        builder.show();
    }

    @Override // android.content.DialogInterface.OnClickListener
    public void onClick(DialogInterface dialogInterface, int i) {
        String str;
        String str2;
        MainActivity mainActivity = this.activity;
        ArrayList arrayList = this.rows;
        ArrayList arrayList2 = this.shown;
        int i2 = this.selected;
        String str3 = (String) arrayList.get(i2);
        String str4 = (String) arrayList2.get(i2);
        EditText editText = this.input;
        if (editText != null) {
            str = editText.getText().toString().trim();
            if (str.isEmpty() || str.contains("|")) {
                str2 = "Hãy nhập nội dung. Dấu gạch đứng dùng để phân cách kết quả.";
                mainActivity.announceDotLocator(str2);
            }
        } else {
            str = "";
        }
        String save = SymbolRowStore.save(mainActivity, str3, str4, str, this.music);
        if (save.isEmpty()) {
            arrayList.remove(i2);
            arrayList2.remove(i2);
            str2 = "Đã xóa mục.";
        } else {
            arrayList2.set(i2, save);
            str2 = "Đã lưu.";
        }
        this.adapter.notifyDataSetChanged();
        mainActivity.announceDotLocator(str2);
    }

    @Override // android.widget.AdapterView.OnItemClickListener
    public void onItemClick(AdapterView adapterView, View view, int i, long j) {
        this.selected = i;
        MainActivity mainActivity = this.activity;
        String str = (String) this.shown.get(i);
        String label = SymbolRowStore.label(str);
        if (this.music) {
            label = MusicSymbols.lookup(mainActivity, SymbolRowStore.key(str));
        }
        EditText editText = new EditText(mainActivity);
        editText.setHint("Nội dung thay thế");
        editText.setText(label);
        this.input = editText;
        AlertDialog.Builder builder = new AlertDialog.Builder(mainActivity);
        builder.setTitle(str);
        builder.setView(editText);
        SymbolPractice.addToEditor(builder, mainActivity, str, SymbolRowStore.key((String) this.rows.get(i)));
        confirm(builder, "Lưu");
    }

    @Override // android.widget.AdapterView.OnItemLongClickListener
    public boolean onItemLongClick(AdapterView adapterView, View view, int i, long j) {
        this.selected = i;
        this.input = null;
        AlertDialog.Builder builder = new AlertDialog.Builder(this.activity);
        builder.setTitle("Xóa mục này?");
        builder.setMessage((String) this.shown.get(i));
        confirm(builder, "Xóa");
        return true;
    }
}
