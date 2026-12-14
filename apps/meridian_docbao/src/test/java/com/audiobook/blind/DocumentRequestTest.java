package com.audiobook.blind;

import android.app.*;
import android.content.*;
import android.os.Bundle;
import android.os.Parcel;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;
import java.io.*;
import java.util.Collections;
import java.util.concurrent.*;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public class DocumentRequestTest {
    Context context;
    Prefs prefs;
    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("docbao", 0).edit().clear().commit();
        prefs = new Prefs(context);
        prefs.voices(Collections.singletonList(new Prefs.Voice(Online.ZERO, "maichi", "Mai Chi", true)));
        PluginHostBridge.lastExtras = null;
    }
    private JSONObject call(String tool, String text) throws Exception {
        CompletableFuture<String> result = new CompletableFuture<>();
        new DocBaoToolProvider().execute(context,tool,new JSONObject().put("text",text)
                .put("title","/private/test.txt").toString(), result::complete);
        return new JSONObject(result.get(5,TimeUnit.SECONDS));
    }
    private DocBaoActivity open() {
        DocBaoActivity screen = new DocBaoActivity();
        screen.attach(Robolectric.buildActivity(Activity.class).setup().get(), null, new Intent().putExtras(PluginHostBridge.lastExtras));
        screen.onCreate(null);
        return screen;
    }
    @Test public void playerOnlySendsBoundedContentAndHonorsAutoReadOff() throws Exception {
        prefs.autoRead(false);
        assertEquals("error",call("read_text_in_player","a".repeat(24001)).getString("status"));
        assertNull(PluginHostBridge.lastExtras);
        JSONObject r = call("read_text_in_player","a".repeat(24000));
        assertEquals("success",r.getString("status"));
        Bundle request = PluginHostBridge.lastExtras;
        assertEquals("Văn bản",request.getString(DocBaoHost.EXTRA_CUSTOM_TITLE));
        Parcel parcel = Parcel.obtain();
        try { parcel.writeBundle(request); assertTrue(parcel.dataSize() < 65536); }
        finally { parcel.recycle(); }
        DocBaoActivity screen = open();
        assertNull(getField(screen,"articleProgram"));
        assertFalse(screen.getIntent().hasExtra(DocBaoHost.EXTRA_CUSTOM_TEXT));
    }
    @Test public void noOnlinePrefetchOnPreviewButPlayUsesInformedVoice() throws Exception {
        prefs.autoRead(true);
        prefs.online(true);
        call("read_text_in_player","tài liệu thử");
        DocBaoActivity screen = open();
        assertNull(getField(screen,"articleProgram"));
        Runnable play = getField(screen,"pToggle");
        play.run();
        NewsService.Program p = getField(screen,"articleProgram");
        assertEquals(Online.ZERO, p.documentVoice.service);
        assertEquals("maichi", p.documentVoice.id);
    }
    @Test public void offlineAutoReadNeverSelectsSavedOnlineVoice() throws Exception {
        prefs.autoRead(true);
        prefs.online(false);
        call("read_text_in_player","mẫu");
        NewsService.Program p = getField(open(),"articleProgram");
        assertNotNull(p);
        assertNull(p.documentVoice);
    }
    @Test public void toolAsksForChoiceAndCancelDoesNotGenerate() throws Exception {
        prefs.online(true);
        JSONObject r = call("synthesize_online_voice","nội dung thử");
        assertEquals("pending", r.getString("status"));
        assertFalse(r.toString().contains("/private/"));
        DocBaoActivity screen = open();
        AlertDialog dlg = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dlg);
        assertTrue(dlg.isShowing());
        assertEquals("Trực tuyến",dlg.getButton(AlertDialog.BUTTON_NEUTRAL).getText().toString());
        dlg.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        assertNull(getField(screen,"exportTask"));
        assertNull(getField(screen,"articleProgram"));
    }
    @Test public void localSummaryNeedsNoNetworkAndLinkValidationMatchesHost() {
        assertEquals("https://example.org/a",DocumentRequest.link("https://example.org/a#reader"));
        assertEquals("",DocumentRequest.link("file:///private/test"));
        assertEquals("",DocumentRequest.link("https://name@example.org/a"));
        assertTrue(ArticleSummary.fallbackExtractive(Collections.singletonList("Ý chính.")).contains("Ý chính."));
    }
    @Test public void wavUsesAllChunksAndOnlyCleansOwnStagingFiles() throws Exception {
        String first = "A".repeat(700), last = "B".repeat(120);
        File online = new File(context.getCacheDir(),"online");
        online.mkdirs();
        File sentinel = new File(context.getCacheDir(),"unrelated");
        assertTrue(sentinel.createNewFile());
        for (String text : new String[]{first,last}) {
            File wav = new File(online,Online.digest("zerotts|maichi|" + text) + ".wav");
            try (FileOutputStream output = new FileOutputStream(wav)) {
                output.write(WavAudio.header(160,24000));
                output.write(new byte[160]);
            }
        }
        ArticleFiles file = new ArticleFiles("Test","","docbao://custom/export","",Collections.singletonList(first+last));
        VoiceProfile profile = new VoiceProfile("","",1,1,1,Collections.emptyList());
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        ArticleAudio.export(context,file,ArticleFiles.Format.WAV,profile,VoiceProfile.VIETNAMESE,
                prefs.activeVoices().get(0), x -> {}, writer -> {writer.write(result);return "test.wav";});
        assertEquals(320, WavAudio.inspect(result.toByteArray()).size);
        assertTrue(sentinel.exists());
        assertEquals(0,context.getCacheDir().list((dir,name) -> name.startsWith("docbao-audio-")).length);
    }
}
