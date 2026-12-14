package com.audiobook.blind;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public class SettingsScreenTest {
    private Context context;
    private Prefs prefs;
    private DocBaoActivity screen;
    private LinearLayout content;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("docbao", 0).edit().clear().commit();
        prefs = new Prefs(context);
    }

    private void open() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        host.setIntent(DocBaoHost.activityIntent(host, UtilitySettingsActivity.class));
        DocBaoRouterActivity router = new DocBaoRouterActivity();
        router.onCreate(host, null);
        screen = callInstanceMethod(router, "top");
        assertTrue(screen instanceof UtilitySettingsActivity);
        content = getField(screen, "content");
    }

    private View item(String name) {
        for (int i = 0; i < content.getChildCount(); i++) {
            View v = content.getChildAt(i);
            if (v.getImportantForAccessibility() == View.IMPORTANT_FOR_ACCESSIBILITY_NO) continue;
            if (v instanceof TextView && ((TextView) v).getText().toString().startsWith(name)) return v;
            if (name.contentEquals(v.getContentDescription() == null ? "" : v.getContentDescription())) return v;
        }
        throw new AssertionError(name);
    }

    private void click(String name) {
        assertTrue(item(name).performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null));
    }

    private void choose(int index) {
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        ListView list = dialog.getListView();
        assertTrue(list.performItemClick(list.getAdapter().getView(index, null, list), index, index));
    }

    private void check(String title) {
        TextView header = getField(screen, "titleView");
        assertTrue(header.createAccessibilityNodeInfo().isHeading());
        assertEquals(title, header.getText().toString());
        Set<String> labels = new HashSet<>();
        int width = Math.round(320 * context.getResources().getDisplayMetrics().density);
        int min = Math.round(48 * context.getResources().getDisplayMetrics().density);
        content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        for (int i = 0; i < content.getChildCount(); i++) {
            View v = content.getChildAt(i);
            if (v.getImportantForAccessibility() == View.IMPORTANT_FOR_ACCESSIBILITY_NO) {
                assertFalse(v.isClickable());
                assertTrue(content.getChildAt(i + 1) instanceof SeekBar);
                continue;
            }
            AccessibilityNodeInfo info = v.createAccessibilityNodeInfo();
            assertFalse(info.isHeading());
            assertTrue(v instanceof Button || v instanceof SeekBar);
            assertTrue(v.getMeasuredHeight() >= min && v.getMeasuredWidth() >= min);
            if (v instanceof SeekBar) {
                assertNotNull(info.getRangeInfo());
                assertNotNull(info.getStateDescription());
                assertTrue(labels.add(info.getContentDescription().toString()));
            } else {
                assertTrue(info.isClickable());
                assertTrue(info.isFocusable());
                String label = info.getText().toString();
                assertFalse(label.trim().isEmpty() || label.equals(title));
                assertFalse(label.contains("Mở thông tin ứng dụng") || label.contains("Cho phép") || label.contains("giới hạn pin"));
                assertTrue(label, labels.add(label));
                if (v instanceof Switch) {
                    assertTrue(info.isCheckable());
                    assertEquals(((Switch) v).isChecked(), info.isChecked());
                }
            }
        }
    }

    @Test public void onlyActionableRowsAndBackRestoresMenuPosition() {
        prefs.online(true);
        prefs.dailyOnline(true);
        Map<String, ?> before = context.getSharedPreferences("docbao", 0).getAll();
        open();
        check("Cài đặt");
        assertEquals(6, content.getChildCount());
        click("Cài đặt chung");
        check("Cài đặt chung");
        click("Quay lại");
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(item("Cài đặt chung").isFocused());
        click("Bản tin tự động");
        check("Cài đặt bản tin");
        screen.onBackPressed();
        click("Giọng đọc");
        check("Giọng đọc");
        screen.onBackPressed();
        click("Báo quốc tế");
        check("Báo quốc tế");
        screen.onBackPressed();
        click("Hướng dẫn");
        check("Hướng dẫn");
        click("1. Màn hình chính");
        assertTrue(ShadowAlertDialog.getLatestAlertDialog().isShowing());
        assertEquals(before, context.getSharedPreferences("docbao", 0).getAll());
    }

    @Test public void slidersAndSwitchExposeOneCurrentStateAndPersist() {
        prefs.autoRead(false);
        open();
        click("Cài đặt chung");
        View toggle = item("Tự đọc khi mở bài");
        assertFalse(toggle.createAccessibilityNodeInfo().isChecked());
        assertTrue(toggle.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null));
        assertTrue(toggle.createAccessibilityNodeInfo().isChecked());
        assertTrue(prefs.autoRead());
        SeekBar bar = (SeekBar) item("Cỡ chữ bài báo");
        Bundle change = new Bundle();
        change.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 27);
        assertTrue(bar.performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(), change));
        assertEquals(27, prefs.textSize());
        assertEquals("27", bar.createAccessibilityNodeInfo().getStateDescription());
        ((SeekBar) item("Âm lượng hiệu ứng")).setProgress(8);
        assertEquals(80, prefs.sfxVolume());
        click("Thông báo tin nóng");
        assertFalse(prefs.hotOn());
        check("Cài đặt chung");
        screen.onBackPressed();
        click("Cài đặt chung");
        assertEquals("80%", item("Âm lượng hiệu ứng").createAccessibilityNodeInfo().getStateDescription());
    }

    @Test public void savedProviderAndBulletinChoicesRemainSeparate() {
        prefs.online(true);
        prefs.voices(Collections.singletonList(new Prefs.Voice(Online.ZERO,"maichi","Mai Chi",true)));
        prefs.dailyOnline(false);
        open();
        click("Giọng đọc");
        check("Giọng đọc");
        click("Mai Chi");
        assertTrue(prefs.activeVoices().isEmpty());
        click("Mai Chi");
        assertEquals(1, prefs.activeVoices().size());
        click("Nghe thử hoặc xóa");
        ShadowAlertDialog.getLatestAlertDialog().cancel();
        assertEquals(1, prefs.activeVoices().size());
        screen.onBackPressed();
        click("Bản tin tự động");
        click("Nguồn giọng bản tin");
        choose(1);
        assertTrue(prefs.dailyOnline());
        click("Nguồn giọng bản tin");
        choose(0);
        assertFalse(prefs.dailyOnline());
        assertTrue(prefs.online());
        click("Nhật ký chạy nền");
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(dialog.isShowing());
        assertTrue(dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick());
        shadowOf(Looper.getMainLooper()).idle();
        assertNotNull(ShadowAlertDialog.getLatestAlertDialog().getListView());
    }

    @Test public void offlineAndBilingualAtLargeFontKeepAllControlsReadable() {
        RuntimeEnvironment.setFontScale(2f);
        try {
            prefs.online(false);
            prefs.readMode(Prefs.READ_BOTH);
            open();
            click("Giọng đọc");
            shadowOf((TextToSpeech) getField(screen, "tts")).getOnInitListener().onInit(TextToSpeech.SUCCESS);
            shadowOf(Looper.getMainLooper()).idle();
            check("Giọng đọc");
            assertNotNull(item("Tốc độ đọc"));
            screen.onBackPressed();
            click("Báo quốc tế");
            shadowOf((TextToSpeech) getField(screen, "trPreview")).getOnInitListener().onInit(TextToSpeech.SUCCESS);
            shadowOf(Looper.getMainLooper()).idle();
            check("Báo quốc tế");
            ((SeekBar) item("Âm lượng giọng dịch")).setProgress(41);
            assertEquals(41, prefs.volTranslated());
            click("Chế độ đọc:");
            choose(Prefs.READ_ORIGINAL);
            assertEquals(Prefs.READ_ORIGINAL, prefs.readMode());
            check("Báo quốc tế");
            screen.onBackPressed();
            click("Bản tin tự động");
            check("Cài đặt bản tin");
            for (int i = 0; i < content.getChildCount(); i++) {
                View v = content.getChildAt(i);
                if (v instanceof Button) {
                    TextView label = (TextView) v;
                    assertTrue(label.getMaxLines() > 1 || label.getMaxLines() == -1);
                    assertNull(label.getEllipsize());
                }
            }
        } finally { RuntimeEnvironment.setFontScale(1f); }
    }

    @Test public void mainTabIncludesReadingActionsAndQuickActions() {
        prefs.autoRead(false);
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        screen = new DocBaoActivity();
        screen.attach(host, null, new Intent().putExtra(DocBaoHost.EXTRA_CUSTOM_TEXT, "Ví dụ"));
        screen.onCreate(null);
        Button settingsTab = getField(screen, "settingsTab");
        assertTrue(settingsTab.performClick());
        shadowOf(Looper.getMainLooper()).idle();
        content = getField(screen, "content");
        check("Cài đặt");
        assertEquals(9, content.getChildCount());
        assertNotNull(item("Quay lại"));
        assertNotNull(item("Tủ bài"));
        assertNotNull(item("Đọc từ liên kết"));
        assertNotNull(item("Đọc từ bảng nhớ"));
        View general = item("Cài đặt chung");
        assertTrue(general.createAccessibilityNodeInfo().getActionList().stream()
                .anyMatch(a -> a.getLabel() != null && a.getLabel().toString().contains("đọc liên tục")));
    }
}
