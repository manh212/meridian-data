package com.ngocnhi.tinnhan;

import android.app.Activity;
import android.content.Intent;
import android.os.Looper;
import android.provider.Settings;
import android.widget.EditText;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.*;

/** Synthetic input and enabled-service list; no actual calls, messages or live services. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, manifest=Config.NONE)
public class SmsReaderGateTest {
    private static void reader(Activity host, boolean on) {
        String service = "/com.google.android.marvin.talkback.TalkBackService";
        String list = "other.package" + service + ":" + host.getPackageName() + "/.Other";
        if (on) list += ":" + host.getPackageName() + service;
        String key = Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES;
        Settings.Secure.putString(host.getContentResolver(), key, list);
        host.getContentResolver().notifyChange(Settings.Secure.getUriFor(key), null);
        assertEquals(on, ReaderAccess.enabled(host));
    }

    private static android.view.View mic(android.view.View v) {
        if (v instanceof android.widget.Button && "Giọng nói".contentEquals(((android.widget.Button)v).getText())) return v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup children = (android.view.ViewGroup)v;
            for (int i = 0; i < children.getChildCount(); i++) {
                android.view.View found = mic(children.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    @Test public void draftSurvivesBlockedClickPermissionAndLateResult() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        reader(host, false);
        ThreadActivity t = new ThreadActivity();
        t.onCreate(host, null);
        t.onResume();
        EditText input = getField(t, "input");
        input.setText("Bản nháp");
        android.view.View voice = mic(host.getWindow().getDecorView());
        assertNotNull(voice);
        android.view.accessibility.AccessibilityNodeInfo node = voice.createAccessibilityNodeInfo();
        assertEquals("Giọng nói", node.getText().toString());
        assertTrue(node.isClickable() && node.isFocusable());
        assertNull(node.getContentDescription());
        assertNull(node.getHintText());
        assertNull(node.getTooltipText());
        assertNull(node.getStateDescription());
        assertTrue(voice.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null));
        assertFalse(t.prefs.contains("asked_mic"));
        assertNull(shadowOf(host).getNextStartedActivityForResult());
        assertEquals("[]", new SmsAssistantTools().catalog(host));
        t.onRequestPermissionsResult(12, new String[]{android.Manifest.permission.RECORD_AUDIO}, new int[]{0});
        assertFalse((boolean)getField(t,"voiceOn"));
        assertNull(getField(t,"sr"));
        Intent result = new Intent().putStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS,
                new java.util.ArrayList<>(java.util.Arrays.asList("thử")));
        t.onActivityResult(11, Activity.RESULT_OK, result);
        assertEquals("Bản nháp", input.getText().toString());
        reader(host, true);
        t.onActivityResult(11, Activity.RESULT_OK, result);
        assertEquals("Bản nháp thử", input.getText().toString());
        t.onDestroy();
    }

    @Test public void pauseIsNotDisabledAndObserverStopsExactlyOnce() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        reader(host, true);
        int[] stopped = {0};
        Runnable close = ReaderAccess.watch(host, () -> stopped[0]++);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(0, stopped[0]);
        reader(host, false);
        shadowOf(Looper.getMainLooper()).idle();
        reader(host, false);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, stopped[0]);
        close.run();
    }
}
