package com.ngocnhi.meridian;

import android.app.AlertDialog;
import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;
import java.util.function.Consumer;

/** A bounded, non-recycled list. All provinces remain in accessibility traversal order
 * across viewport boundaries, just like LauncherDrawerSurface in the All Apps drawer. */
final class ProvincePicker {
    private final LauncherDrawerSurface rows;
    private final AlertDialog dialog;
    private final TextView count;
    private final EditText filter;
    private final int color, height;

    ProvincePicker(Context context, String title, String note, List<LauncherWidgets.Action> modes,
                   List<LauncherWidgets.Action> provinces, List<LauncherWidgets.Action> extras,
                   Consumer<String> search) {
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        float density = context.getResources().getDisplayMetrics().density;
        height = Math.round(48*density);
        int pad = Math.round(16*density);
        content.setPadding(pad,0,pad,0);
        count = new TextView(context);
        color = count.getCurrentTextColor();
        count.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        filter = new EditText(context);
        filter.setId(View.generateViewId());
        count.setLabelFor(filter.getId());
        filter.setSingleLine(true);
        filter.setHint("Lọc tỉnh/thành, cả tên cũ, có hoặc không dấu");
        content.addView(filter);
        content.addView(count);
        rows = new LauncherDrawerSurface(context);
        rows.setVisibility(View.VISIBLE);
        content.addView(rows,new LinearLayout.LayoutParams(-1,-2));
        dialog = new AlertDialog.Builder(context).setTitle(title).setView(content)
                .setNegativeButton("Đóng",null).create();
        Runnable render = () -> {
            rows.clear();
            String raw = filter.getText().toString().trim();
            String query = OnlineExtraFetchers.fold(raw).replaceFirst("^(?:tinh|thanh pho|tp) ","");
            if (raw.isEmpty()) {
                row(note,null,null);
                for (LauncherWidgets.Action a : modes) row(a.label,a.run,null);
            }
            int matches = 0;
            for (int i=0; i<provinces.size(); i++) {
                String[] c = OnlineWidgetClient.VN_CITIES[i];
                if (!raw.isEmpty() && (query.isEmpty() ||
                        (!OutageProvince.matches(OutageProvince.resolve(c[0]),query)
                                && !OnlineExtraFetchers.fold(c[3]).contains(query)))) continue;
                LauncherWidgets.Action a = provinces.get(i);
                row(a.label,a.run,c[4]);
                matches++;
            }
            count.setText(matches == 0 ? "Không khớp tỉnh/thành. Có thể tìm qua mạng."
                    : matches+" trên "+provinces.size()+" tỉnh/thành");
            for (LauncherWidgets.Action a : extras)
                if (raw.isEmpty() || (!query.isEmpty() && OnlineExtraFetchers.fold(a.label).contains(query)))
                    row(a.label,a.run,null);
            row(raw.isEmpty() ? "Tìm địa danh khác qua mạng" : "Tìm qua mạng: "+raw,() -> search.accept(raw),null);
            if (raw.isEmpty() && !extras.isEmpty()) row("Tọa độ tham khảo: GeoNames, geonames.org, CC BY 4.0.",null,null);
        };
        filter.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence text,int start,int count,int after) {}
            public void onTextChanged(CharSequence text,int start,int before,int count) {}
            public void afterTextChanged(Editable text) { render.run(); }
        });
        render.run();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.show();
    }

    private void row(String label, Runnable action, String code) {
        LauncherDrawerSurface.Cell cell = rows.addItem();
        cell.setTextColor(color);
        cell.setTag(code);
        cell.setText(label);
        cell.setSingleLine(false);
        cell.setMaxLines(Integer.MAX_VALUE);
        cell.setMinHeight(height);
        if (action != null) cell.setOnClickListener(v -> {
            dialog.dismiss();
            action.run();
        });
    }
}
