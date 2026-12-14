package com.audiobook.blind;

import android.app.Activity;
import android.content.Intent;
import com.google.android.accessibility.talkback.appstore.MeridianReaderGate;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import java.io.IOException;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, manifest=Config.NONE)
public class ReaderGateTest {
    Activity host;
    @Before public void before() {
        host = Robolectric.buildActivity(Activity.class).setup().get();
        MeridianReaderGate.enabled = false;
        PluginHostBridge.lastExtras = null;
    }
    @After public void after() {
        MeridianReaderGate.enabled = true;
        NewsService.clearPending();
    }
    @Test public void directShareAndProxyCannotOpen() {
        host.setIntent(new Intent().putExtra(DocBaoHost.EXTRA_CUSTOM_TEXT, "fixture"));
        DocBaoRouterActivity router = new DocBaoRouterActivity();
        router.onCreate(host, null);
        router.onResume();
        router.onNewIntent(new Intent().putExtra(DocBaoHost.EXTRA_SHARED_URL,"https://example.org/"));
        assertTrue(host.isFinishing());
        assertFalse(router.onBackPressed());
        router.onDestroy();
        assertEquals(ReaderAccess.MESSAGE, new DocBaoPlugin.OpenFootballScores().execute(host,null,null));
        assertNull(PluginHostBridge.lastExtras);
    }
    @Test public void notificationToolAndSummaryDoNotStartWork() {
        NewsService.start(host, new NewsService.Program("fixture", Collections.emptyList(), false, 0));
        NewsService.command(host, NewsService.TOGGLE);
        AtomicReference<String> reply = new AtomicReference<>();
        new DocBaoToolProvider().execute(host, "read_text_in_player", "{}", reply::set);
        assertTrue(reply.get().contains(ReaderAccess.MESSAGE));
        assertNull(PluginHostBridge.lastExtras);
        ArticleSummary.summarize(host, Collections.singletonList("fixture"), true,
            (value,error) -> reply.set(error));
        assertEquals(ReaderAccess.MESSAGE, reply.get());
        assertNull(shadowOf(host).getNextStartedService());
    }
    @Test public void scheduledGenerationAndVoiceBlockedWithoutLosingOptIn() {
        Prefs prefs = new Prefs(host);
        prefs.dailyAuto(true);
        assertFalse(Daily.allowed(host, false));
        assertFalse(DailyService.start(host, true));
        assertEquals(0,Daily.prepare(host, new AtomicBoolean(), true));
        assertTrue(Daily.work(host, new AtomicBoolean()));
        new DailyReceiver().onReceive(host, new Intent(DailyReceiver.ALARM));
        assertNull(shadowOf(host).getNextStartedService());
        Online.init(host);
        assertThrows(IOException.class, () -> Online.speak(host.getCacheDir(), Online.AIDANCING,
                "fixture", "fixture", new Online.Call()));
        assertTrue(new Prefs(host).dailyAuto());
        MeridianReaderGate.enabled = true;
        assertTrue(ReaderAccess.enabled(host));
        assertNull(shadowOf(host).getNextStartedService());
    }
}
