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

    @Test public void menuButtonsExposeOnlyTheirVietnameseNamesInReadingOrder() {
        open();
        String[] names = {"Quay lại", "Cài đặt chung", "Giọng đọc",
                "Đọc báo bằng tiếng nước ngoài", "Bản tin tự động", "Hướng dẫn"};
        assertEquals(names.length, content.getChildCount());
        for (int index = 0; index < names.length; index++) {
            View row = content.getChildAt(index);
            AccessibilityNodeInfo node = row.createAccessibilityNodeInfo();
            String name = names[index];
            assertTrue(name, row instanceof Button);
            assertTrue(name, node.isClickable() && node.isFocusable());
            assertEquals(name, node.getText().toString());
            assertNull(name, node.getContentDescription());
            assertNull(name, node.getHintText());
            assertNull(name, node.getTooltipText());
            assertNull(name, node.getStateDescription());
            assertNull(name, row.getTooltipText());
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
        shadowOf((TextToSpeech) getField(screen, "tts")).getOnInitListener().onInit(TextToSpeech.SUCCESS);
        shadowOf(Looper.getMainLooper()).idle();
        check("Giọng đọc");
        screen.onBackPressed();
        click("Đọc báo bằng tiếng nước ngoài");
        check("Đọc báo bằng tiếng nước ngoài");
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

    private void missing(String label) {
        for (int i = 0; i < content.getChildCount(); i++) {
            View row = content.getChildAt(i);
            if (row instanceof TextView) assertFalse(label, ((TextView) row).getText().toString().startsWith(label));
        }
    }

    @Test public void originalVoiceAndTranslationStaySeparate() {
        prefs.system("", "vi-test", "en-test", 1f, 1f, true);
        open();
        click("Đọc báo bằng tiếng nước ngoài");
        assertSame(item("Đọc báo bằng giọng tiếng Anh"), content.getChildAt(1));
        assertSame(item("Giọng tiếng Anh: en-test"), content.getChildAt(2));
        assertSame(item("Nghe thử tiếng Anh"), content.getChildAt(3));
        click("Đọc báo bằng giọng tiếng Anh");
        assertFalse(prefs.englishVoice());
        screen.onBackPressed();
        click("Giọng đọc");
        shadowOf((TextToSpeech) getField(screen, "tts")).getOnInitListener().onInit(TextToSpeech.SUCCESS);
        shadowOf(Looper.getMainLooper()).idle();
        missing("Nghe thử tiếng Anh");
        missing("Giọng tiếng Anh");
        missing("Cài thêm giọng đọc cho máy");
        click("Lưu giọng đọc");
        assertEquals("vi-test", prefs.voiceVi());
        assertEquals("en-test", prefs.voiceEn());
        assertFalse(prefs.englishVoice());
        screen.onBackPressed();
        click("Bản tin tự động");
        click("Nhật ký chạy nền");
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(dialog.isShowing());
        assertTrue(dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick());
        shadowOf(Looper.getMainLooper()).idle();
        assertNotNull(ShadowAlertDialog.getLatestAlertDialog().getListView());
    }

    @Test public void motionSensorFollowsScreenPlaybackAndSavedChoice() {
        android.hardware.SensorManager sensors = context.getSystemService(android.hardware.SensorManager.class);
        android.os.PowerManager power = context.getSystemService(android.os.PowerManager.class);
        android.hardware.Sensor sensor = org.robolectric.shadows.ShadowSensor.newInstance(
                android.hardware.Sensor.TYPE_ACCELEROMETER);
        shadowOf(sensors).addSensor(sensor);
        ShakeControl control = new ShakeControl(context, new android.os.Handler(Looper.getMainLooper()),
                () -> fail("Changing screen state must never advance playback"));
        try {
            open();
            click("Cài đặt chung");
            click("Lắc để chuyển bài: Tắt");
            choose(ReadingMotion.SCREEN_OFF);
            assertEquals(ReadingMotion.SCREEN_OFF, prefs.shakeMode());
            assertNotNull(item("Độ nhạy khi lắc: Vừa"));
            shadowOf(power).setIsInteractive(true);
            control.update(prefs.shakeMode(), prefs.shakeLevel(), true);
            assertFalse(shadowOf(sensors).hasListener(control));
            shadowOf(power).setIsInteractive(false);
            control.update(prefs.shakeMode(), prefs.shakeLevel(), true);
            assertTrue(shadowOf(sensors).hasListener(control));
            shadowOf(power).setIsInteractive(true);
            control.update(prefs.shakeMode(), prefs.shakeLevel(), true);
            assertFalse(shadowOf(sensors).hasListener(control));
            control.update(ReadingMotion.ALWAYS, prefs.shakeLevel(), true);
            assertTrue(shadowOf(sensors).hasListener(control));
            control.update(ReadingMotion.ALWAYS, prefs.shakeLevel(), false);
            assertFalse(shadowOf(sensors).hasListener(control));
        } finally {
            control.update(ReadingMotion.OFF, 1, false);
            shadowOf(power).setIsInteractive(true);
            shadowOf(sensors).removeSensor(sensor);
        }
    }

    @Test public void readingControlsAndScreenLifecycle() {
        open();
        assertFalse(prefs.keepScreenOn());
        assertEquals(0, prefs.shakeMode());
        assertEquals(1, prefs.shakeLevel());
        click("Cài đặt chung");
        missing("Độ nhạy khi lắc");
        missing("Kiểm tra tin nóng ngay");
        missing("Nghe hiệu ứng chuyển bài");
        missing("Nghe nhạc mở đầu");
        click("Giữ màn hình sáng khi đọc báo");
        assertTrue(prefs.keepScreenOn());
        View root = getField(screen, "root");
        assertFalse(root.getKeepScreenOn());
        NewsService news = new NewsService();
        setField(news, "program", new NewsService.Program("Tin", Collections.emptyList(), false, 0));
        setField(news, "playing", true);
        setStaticField(NewsService.class, "instance", news);
        try {
            screen.onResume();
            assertTrue(root.getKeepScreenOn());
            setField(news, "paused", true);
            callInstanceMethod(screen, "updateKeepScreen");
            assertFalse(root.getKeepScreenOn());
            setField(news, "paused", false);
            callInstanceMethod(screen, "updateKeepScreen");
            assertTrue(root.getKeepScreenOn());
            screen.onPause();
            assertFalse(root.getKeepScreenOn());
        } finally {
            setStaticField(NewsService.class, "instance", null);
            NewsService.listen(null);
        }
        prefs.shakeMode(ReadingMotion.SCREEN_OFF);
        screen.onBackPressed();
        click("Cài đặt chung");
        click("Độ nhạy khi lắc: Vừa");
        choose(2);
        assertEquals(2, prefs.shakeLevel());
        click("Lắc để chuyển bài");
        choose(0);
        missing("Độ nhạy khi lắc");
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
            click("Đọc báo bằng tiếng nước ngoài");
            shadowOf((TextToSpeech) getField(screen, "trPreview")).getOnInitListener().onInit(TextToSpeech.SUCCESS);
            shadowOf(Looper.getMainLooper()).idle();
            check("Đọc báo bằng tiếng nước ngoài");
            ((SeekBar) item("Âm lượng giọng dịch")).setProgress(41);
            assertEquals(41, prefs.volTranslated());
            click("Chế độ đọc:");
            choose(Prefs.READ_ORIGINAL);
            assertEquals(Prefs.READ_ORIGINAL, prefs.readMode());
            check("Đọc báo bằng tiếng nước ngoài");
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

    @Test public void mainTabKeepsNavigationAndAccessibleQuickActions() {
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
        assertEquals(6, content.getChildCount());
        assertSame(item("Cài đặt chung"), content.getChildAt(1));
        assertSame(item("Giọng đọc"), content.getChildAt(2));
        assertSame(item("Đọc báo bằng tiếng nước ngoài"), content.getChildAt(3));
        assertSame(item("Bản tin tự động"), content.getChildAt(4));
        assertNotNull(item("Quay lại"));
        missing("Tủ bài");
        missing("Đọc từ liên kết");
        missing("Đọc từ bảng nhớ");
        Button tools = getField(screen, "utilityTab");
        assertTrue(tools.createAccessibilityNodeInfo().getActionList().stream()
                .anyMatch(a -> "Đọc từ liên kết".equals(a.getLabel())));
        View general = item("Cài đặt chung");
        assertTrue(general.createAccessibilityNodeInfo().getActionList().stream()
                .anyMatch(a -> a.getLabel() != null && a.getLabel().toString().contains("đọc liên tục")));
    }
}
