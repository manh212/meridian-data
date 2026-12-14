package com.ngocnhi.meridian;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;
import java.util.Locale;

/** Keep controls distinct for TalkBack and keyboard users. Focusing a row never opens a map. */
final class NearbyDialog {
    private static final String GOOGLE_MAPS = "com.google.android.apps.maps";
    private final LauncherWidgets.Host host;
    private final OnlineWidgetClient client;
    private final Context context;
    private final AlertDialog dialog;
    private final LinearLayout actions;
    private final ScrollView scroll;
    private final TextView status;
    private int generation;
    private long loadedAt;

    NearbyDialog(LauncherWidgets.Host host, OnlineWidgetClient client) {
        this.host = host;
        this.client = client;
        context = host.getUiContext();
        scroll = new ScrollView(context);
        LinearLayout body = column();
        int pad = Math.round(16 * context.getResources().getDisplayMetrics().density);
        body.setPadding(pad, pad, pad, pad);
        scroll.addView(body);
        status = label(body, "Đang tải bản đồ…");
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        actions = column();
        body.addView(actions);
        dialog = new AlertDialog.Builder(context).setTitle("Quanh đây & Trạm xe buýt").setView(scroll)
                .setNeutralButton("Làm mới", null).setPositiveButton("Đóng", null).create();
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private TextView label(LinearLayout parent, String text) {
        TextView v = new TextView(context);
        v.setText(text);
        v.setTextSize(17);
        v.setFocusable(true);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        parent.addView(v);
        return v;
    }

    private Button action(LinearLayout parent, String text, Runnable run) {
        Button b = new Button(context);
        b.setText(text);
        b.setAllCaps(false);
        b.setSingleLine(false);
        b.setOnClickListener(v -> run.run());
        b.setFocusable(true);
        b.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        b.setMinimumHeight(Math.round(48 * context.getResources().getDisplayMetrics().density));
        parent.addView(b, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        return b;
    }

    void show() {
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> load(null));
        load(null, true);
    }

    void dismiss() { dialog.dismiss(); }

    private void load(WidgetLocation expandAt) { load(expandAt, false); }

    private void load(WidgetLocation expandAt, boolean opening) {
        int request = ++generation;
        actions.removeAllViews();
        scroll.scrollTo(0,0);
        boolean wide = expandAt != null;
        status.setText(wide ? "Đang tìm trong 1,5 km…" : "Đang tải bản đồ…");
        Button refresh = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        refresh.setEnabled(false);
        // A superseding city selection or shared refresh can invalidate an
        // in-flight request without delivering its callback. Keep a way back.
        refresh.postDelayed(() -> {
            if (dialog.isShowing() && generation == request && !refresh.isEnabled()) {
                refresh.setEnabled(true);
                status.setText("Chưa nhận được kết quả. Có thể làm mới để thử lại.");
            }
        }, 30000);
        OnlineWidgetClient.Results results = (center, notice, page) -> {
            if (!dialog.isShowing() || request != generation) return;
            long age = page == null ? 0 : Math.max(0L, System.currentTimeMillis() - page.receivedAt);
            loadedAt = SystemClock.elapsedRealtime() - age;
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(true);
            status.setText(page == null ? notice : notice + page.status);
            if (center == null) return;
            // This is one combined tile, not a bus-only query. An empty or failed
            // OSM response can still have a valid user-selected search area.
            action(actions, "Tìm trên Google Maps", () -> {
                if (current(request,center)) search(center);
            });
            action(actions, "Mở bản đồ khu vực", () -> {
                if (current(request,center)) map(center,null);
            });
            if (page != null) {
                group("Trạm và bến xe buýt",page.stops,center,request);
                group("Địa điểm khác",page.places,center,request);
                if (!wide) action(actions, "Tìm rộng hơn trong 1,5 km", () -> {
                    if (current(request,center)) load(center);
                });
                else action(actions, "Quay lại bán kính ban đầu", () -> load(null));
                label(actions,"© OpenStreetMap contributors");
            }
        };
        if (wide) client.expandNearby(expandAt,results);
        else {
            if (opening) client.openNearby(k -> host.refreshInfoViews(), results);
            else client.refreshNearby(true, k -> host.refreshInfoViews(), results);
            host.refreshInfoViews();
        }
    }

    private void group(String title, List<NearbyMap.Item> rows, WidgetLocation point, int request) {
        if (rows.isEmpty()) return;
        TextView heading = label(actions,title);
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        LinearLayout section = column();
        actions.addView(section);
        append(section,title,rows,point,request,0);
    }

    private void append(LinearLayout section,String title,List<NearbyMap.Item> rows,
                        WidgetLocation point,int request,int offset) {
        int end = Math.min(offset+8,rows.size());
        for (int i=offset;i<end;i++) {
            NearbyMap.Item row = rows.get(i);
            // Lead with the place, not the same action prefix on every swipe.
            Button b = action(section,row.text + " · Chỉ đường", () -> {
                if (current(request,point)) map(point,row);
            });
            b.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View hostView, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(hostView,info);
                    info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                            AccessibilityNodeInfo.ACTION_CLICK, "Chỉ đường"));
                }
            });
            if (offset > 0 && i == offset) b.requestFocus();
        }
        if (end < rows.size()) {
            action(section,"Xem thêm: "+title, () -> {
                if (!current(request,point)) return;
                section.removeViewAt(section.getChildCount()-1);
                append(section,title,rows,point,request,end);
            });
        }
    }

    private boolean current(int request, WidgetLocation point) {
        if (!dialog.isShowing() || generation != request) return false;
        WidgetLocation now = WidgetLocation.selected(host.getPrefs(),false);
        if (now != null && point.scope.equals(now.scope) && SystemClock.elapsedRealtime()-loadedAt < 600000L) return true;
        actions.removeAllViews();
        generation++;
        status.setText("Khu vực đã thay đổi hoặc kết quả đã cũ. Hãy làm mới.");
        return false;
    }

    private void map(WidgetLocation center, NearbyMap.Item item) {
        // Area only: same coarse centre used in the map query, no fabricated marker.
        // Directions: only the selected public destination, no device origin or automatic start.
        boolean area = item == null;
        String coords = area ? coarse(center)
                : String.format(Locale.US,"%.7f,%.7f",item.lat,item.lon);
        Uri web = area
                ? Uri.parse("https://www.google.com/maps/@?api=1&map_action=map&zoom=15").buildUpon()
                    .appendQueryParameter("center",coords).build()
                : Uri.parse("https://www.google.com/maps/dir/?api=1").buildUpon()
                    .appendQueryParameter("destination",coords).build();
        Uri geo = Uri.parse(area ? "geo:"+coords+"?z=15" : "geo:0,0?q="+Uri.encode(coords));
        if (!area && open(web,GOOGLE_MAPS)) return;
        if (open(area ? geo : web)) return;
        if (open(area ? web : geo)) {
            if (!area) host.say("Đã mở điểm đến trên bản đồ. Chọn Chỉ đường trong ứng dụng bản đồ.");
            return;
        }
        unavailable();
    }

    private static String coarse(WidgetLocation center) {
        return String.format(Locale.US,"%.3f,%.3f",
                Math.round(center.lat*200)/200.0,Math.round(center.lon*200)/200.0);
    }

    private void search(WidgetLocation center) {
        // Android geo: biases general queries toward this rounded area.
        // Maps URLs have no radius parameter: send a plain text search,
        // not a destination, a precise location, or a reverse-geocoded address.
        String coords = coarse(center);
        String query = "Địa điểm";
        Uri geo = Uri.parse("geo:"+coords+"?q="+Uri.encode(query));
        if (open(geo,GOOGLE_MAPS)) return;
        Uri web = Uri.parse("https://www.google.com/maps/search/?api=1").buildUpon()
                .appendQueryParameter("query",query+" gần "+coords).build();
        if (!open(web)) unavailable();
    }

    private void unavailable() {
        String msg = "Không mở được bản đồ. Hãy kiểm tra ứng dụng bản đồ hoặc trình duyệt.";
        status.setText(msg);
        host.say(msg);
    }

    private boolean open(Uri uri) {
        return open(uri,null);
    }

    private boolean open(Uri uri, String app) {
        try {
            context.startActivity(new Intent(Intent.ACTION_VIEW,uri).setPackage(app));
            return true;
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            return false;
        }
    }
}
