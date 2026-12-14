package com.ngocnhi.meridian;

import android.app.AlertDialog;
import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

/** Native controls, not a single oversized announcement. Switching stations never refetches. */
final class LotteryDialog {
    private final LauncherWidgets.Host host;
    private final OnlineWidgetClient client;
    private final Context context;
    private final AlertDialog dialog;
    private final Button region, date;
    private final TextView status, special;
    private final RadioGroup stations;
    private final LinearLayout prizes;
    private final ScrollView scroll;
    private AlertDialog picker;
    private LotteryResults results;
    private String chosenDate, chosenStation;
    private int visibleRegion = -1;

    LotteryDialog(LauncherWidgets.Host host, OnlineWidgetClient client) {
        this.host = host;
        this.client = client;
        context = host.getUiContext();
        scroll = new ScrollView(context);
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(16 * context.getResources().getDisplayMetrics().density);
        box.setPadding(pad, 0, pad, pad);
        scroll.addView(box);
        region = new Button(context);
        region.setOnClickListener(v -> chooseRegion());
        box.addView(region);
        status = label(box);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        date = new Button(context);
        date.setOnClickListener(v -> chooseDate());
        box.addView(date);
        stations = new RadioGroup(context);
        stations.setOrientation(LinearLayout.VERTICAL);
        box.addView(stations);
        special = label(box);
        special.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        prizes = new LinearLayout(context);
        prizes.setOrientation(LinearLayout.VERTICAL);
        box.addView(prizes);
        dialog = new AlertDialog.Builder(context).setTitle("Xổ số 3 miền").setView(scroll)
                .setNeutralButton("Làm mới", null).setPositiveButton("Đóng", null).create();
    }

    private TextView label(LinearLayout parent) {
        TextView t = new TextView(context);
        t.setTextSize(17);
        int pad = Math.round(8 * context.getResources().getDisplayMetrics().density);
        t.setPadding(0, pad, 0, pad);
        t.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        t.setFocusable(true);
        parent.addView(t);
        return t;
    }

    void show() {
        if (dialog.isShowing()) return;
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> load(true));
        load(false);
    }

    void dismiss() {
        if (picker != null) picker.dismiss();
        dialog.dismiss();
    }

    private void chooseRegion() {
        String[][] feeds = OnlineExtraFetchers.LOTTERY_FEEDS;
        String[] names = new String[feeds.length];
        for (int i = 0; i < names.length; i++) names[i] = feeds[i][0];
        picker = new AlertDialog.Builder(context).setTitle("Chọn miền").setItems(names, (d, i) -> {
            if (i == client.lotteryRegion()) return;
            client.setLotteryRegion(i);
            host.refreshInfoViews();
            load(true);
        }).show();
    }

    private void chooseDate() {
        LotteryResults current = results;
        String[] days = new String[current.draws.size()];
        for (int i = 0; i < days.length; i++) days[i] = current.draws.get(i).date;
        picker = new AlertDialog.Builder(context).setTitle("Chọn ngày xổ số").setItems(days, (d, i) -> {
            if (current != results) return;
            chosenDate = days[i];
            showDraw(current.draws.get(i));
        }).show();
    }

    private void load(boolean force) {
        int index = client.lotteryRegion();
        if (index != visibleRegion) {
            visibleRegion = index;
            chosenDate = chosenStation = null;
        }
        String[][] feeds = OnlineExtraFetchers.LOTTERY_FEEDS;
        String name = index >= 0 && index < feeds.length ? feeds[index][0] : "";
        region.setText("Chọn miền: " + name);
        results = null;
        date.setVisibility(View.GONE);
        stations.removeAllViews();
        special.setVisibility(View.GONE);
        prizes.removeAllViews();
        scroll.scrollTo(0, 0);
        LotteryResults cached = force ? null : client.currentLottery();
        if (cached != null) {
            display(cached);
            return;
        }
        status.setVisibility(View.VISIBLE);
        status.setText("Đang tải kết quả " + name + "…");
        client.refreshLottery(true, k -> host.refreshInfoViews(), (fresh, error) -> {
            if (!dialog.isShowing() || index != client.lotteryRegion()) return;
            if (fresh == null) {
                status.setText("Không tải được kết quả " + name + error + ". Chọn Làm mới để thử lại.");
            } else display(fresh);
        });
    }

    private void display(LotteryResults data) {
        results = data;
        if (data.draws.isEmpty()) {
            status.setVisibility(View.VISIBLE);
            status.setText(data.summary());
            return;
        }
        LotteryResults.Draw latest = data.draws.get(0);
        if (latest.date.equals(LotteryResults.today())) status.setVisibility(View.GONE);
        else {
            status.setVisibility(View.VISIBLE);
            status.setText("Nguồn chưa đăng kết quả hôm nay. Kỳ gần nhất: " + latest.date + ".");
        }
        LotteryResults.Draw selected = latest;
        for (LotteryResults.Draw draw : data.draws) if (draw.date.equals(chosenDate)) selected = draw;
        if (!selected.date.equals(chosenDate)) chosenDate = null;
        showDraw(selected);
    }

    private void showDraw(LotteryResults.Draw draw) {
        date.setText("Chọn ngày: " + draw.date);
        date.setVisibility(View.VISIBLE);
        stations.removeAllViews();
        if (!draw.stations.containsKey(chosenStation)) chosenStation = draw.stations.keySet().iterator().next();
        if (results.region != 0) for (String name : draw.stations.keySet()) {
            RadioButton button = new RadioButton(context);
            button.setId(View.generateViewId());
            button.setText("Đài " + name);
            button.setMinHeight(Math.round(48 * context.getResources().getDisplayMetrics().density));
            button.setOnClickListener(v -> showStation(draw, name));
            stations.addView(button);
            if (name.equals(chosenStation)) stations.check(button.getId());
        }
        showStation(draw, chosenStation);
        scroll.scrollTo(0, 0);
    }

    private void showStation(LotteryResults.Draw draw, String station) {
        chosenStation = station;
        String[] values = draw.stations.get(station);
        String prefix = (results.region == 0 ? station : "Đài " + station) + ", " + draw.date + ". Giải đặc biệt: ";
        special.setVisibility(View.VISIBLE);
        special.setText(prefix + values[0]);
        special.setContentDescription(prefix + LotteryResults.spoken(values[0]));
        prizes.removeAllViews();
        for (int i = 1; i < values.length; i++) {
            TextView line = label(prizes);
            line.setText("Giải " + i + ": " + values[i]);
            line.setContentDescription("Giải " + i + ": " + LotteryResults.spoken(values[i]));
        }
    }
}
