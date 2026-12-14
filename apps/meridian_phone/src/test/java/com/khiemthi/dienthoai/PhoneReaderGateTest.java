package com.khiemthi.dienthoai;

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
public class PhoneReaderGateTest {
    private static void reader(Activity host, boolean on) {
        String service = "/com.google.android.marvin.talkback.TalkBackService";
        String list = "other.package" + service + ":" + host.getPackageName() + "/.Other";
        if (on) list += ":" + host.getPackageName() + service;
        String key = Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES;
        Settings.Secure.putString(host.getContentResolver(), key, list);
        host.getContentResolver().notifyChange(Settings.Secure.getUriFor(key), null);
        assertEquals(on, ReaderAccess.enabled(host));
    }

    @Test public void keypadStillWorksButLongClickNeedsOurOwnService() {
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        reader(a, false);
        while (shadowOf(a).getNextStartedActivityForResult() != null) {}
        EditText input = getField(a, "numberField");
        input.setText("12345");
        assertTrue(input.performLongClick());
        assertNull(shadowOf(a).getNextStartedActivityForResult());
        assertEquals("12345", input.getText().toString());
        assertEquals("[]", new PhoneToolProvider().catalog(a));
        assertFalse(PhoneHost.listenForSpeech(a, value -> fail()));
        reader(a, true);
        assertTrue(input.performLongClick());
        assertEquals(VoiceDialActivity.ACTION_FILL, shadowOf(a).getNextStartedActivityForResult().intent.getAction());
        reader(a, false);
        a.onActivityResult(getStaticField(MainActivity.class,"REQ_VOICE"), Activity.RESULT_OK,
                new Intent().putExtra(VoiceDialActivity.EXTRA_NUMBER,"222"));
        assertEquals("12345", input.getText().toString());
    }

    @Test public void legacyVoiceRouteFinishesAndFakeNumbersCannotFallThroughToSim() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        reader(host, false);
        VoiceDialActivity old = Robolectric.buildActivity(VoiceDialActivity.class,
                new Intent(VoiceDialActivity.ACTION_FILL)).create().get();
        assertTrue(old.isFinishing());
        assertTrue(FakeConnectionService.callOut(host, new FakeCalls.Call()));
        assertNull(shadowOf(host).getNextStartedActivity());
    }
}
