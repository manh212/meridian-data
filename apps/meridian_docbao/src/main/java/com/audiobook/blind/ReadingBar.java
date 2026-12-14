package com.audiobook.blind;

import android.app.AlertDialog;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.LinearLayout;

/** A single fixed-height row. Each slot is one real button, also in icon mode. */
final class ReadingBar extends LinearLayout {
    static final int SHARE = android.R.drawable.ic_menu_share, EXPORT = android.R.drawable.ic_menu_save;
    static final int PREV = android.R.drawable.ic_media_previous, NEXT = android.R.drawable.ic_media_next;
    static final int BACK = android.R.drawable.ic_media_rew, FORWARD = android.R.drawable.ic_media_ff;
    static final int PLAY = android.R.drawable.ic_media_play, STOP = android.R.drawable.ic_media_pause;
    private final DocBaoAppearance style;

    ReadingBar(DocBaoScreen screen) {
        super(screen);
        style = new DocBaoAppearance(screen);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setBackgroundColor(style.surface);
        setPadding(0,style.dp(3),0,style.dp(3));
    }

    Button slot(String label, int image, Runnable click) {
        Key key = new Key(style);
        style.styleToolbarButton(key);
        key.setPadding(style.dp(2),0,style.dp(2),0);
        key.setSingleLine(true);
        key.setGravity(Gravity.CENTER);
        key.setOnClickListener(v -> click.run());
        bind(key,label,image);
        LayoutParams params = new LayoutParams(0,style.dp(52),1);
        params.setMargins(style.dp(2),0,style.dp(2),0);
        addView(key,params);
        return key;
    }

    static void bind(Button key, String label, int image) {
        if (!label.contentEquals(key.getText())) key.setText(label);
        Key slot = (Key) key;
        if (slot.image == image) return;
        slot.image = image;
        slot.icon = key.getContext().getDrawable(image).mutate();
        slot.invalidate();
    }

    static void state(Button key, boolean playing) {
        bind(key, playing ? "Dừng" : "Phát", playing ? STOP : PLAY);
    }

    /** Preserve touch access to the extra controls without a second row. */
    static void more(Button key, Runnable back, Runnable forward, Runnable speed) {
        boolean seek = back != null && forward != null;
        ((Key) key).longLabel = seek ? "Điều khiển đọc" : "Đổi tốc độ";
        key.setOnLongClickListener(v -> {
            if (!seek) { speed.run(); return true; }
            String[] names = {"Tua lùi một đoạn","Tua tới một đoạn","Tốc độ"};
            new AlertDialog.Builder(v.getContext()).setTitle("Điều khiển đọc")
                    .setItems(names,(d,i) -> {
                        if (i == 0) back.run();
                        else if (i == 1) forward.run();
                        else speed.run();
                    }).setNegativeButton("Đóng",null).show();
            return true;
        });
    }

    private static final class Key extends Button {
        final int size;
        int image;
        String longLabel;
        Drawable icon;
        Key(DocBaoAppearance style) { super(style.context); size = style.dp(26); }
        boolean useIcon() {
            return getPaint().measureText(getText().toString()) > getWidth() - getPaddingLeft() - getPaddingRight()
                    || getLineHeight() > getHeight();
        }
        @Override protected void onDraw(Canvas canvas) {
            if (icon == null || !useIcon()) { super.onDraw(canvas); return; }
            int x = getScrollX() + (getWidth() - size) / 2;
            int y = getScrollY() + (getHeight() - size) / 2;
            icon.setBounds(x, y, x + size, y + size);
            icon.setTint(getCurrentTextColor());
            icon.draw(canvas);
        }
        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            if (isLongClickable()) info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                    AccessibilityNodeInfo.ACTION_LONG_CLICK, longLabel));
        }
    }
}
