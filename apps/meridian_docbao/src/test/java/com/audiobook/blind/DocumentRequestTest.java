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
    private Prefs.Voice resolved(NewsService.Program program) {
        NewsService service = new NewsService();
        setField(service,"prefs",new Prefs(context));
        return callInstanceMethod(service, "segVoice", ClassParameter.from(NewsService.Program.class,program),
                ClassParameter.from(int.class,program.start),
                ClassParameter.from(NewsService.Seg.class,new NewsService.Seg("Nội dung mẫu",false)));
    }
    private void assertNoDialog() {
        AlertDialog latest = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(latest == null || !latest.isShowing());
    }
    private void legacyOnline() {
        context.getSharedPreferences("docbao",0).edit().putBoolean("online",true)
                .remove("online_informed").commit();
    }
    @Test public void upgradedManualPlayIgnoresRetiredProviderWithoutQuestion() throws Exception {
        prefs.autoRead(false);
        legacyOnline();
        call("read_text_in_player","tài liệu thử");
        DocBaoActivity screen = open();
        assertNull(getField(screen,"articleProgram"));
        assertNoDialog();
        Runnable play = getField(screen,"pToggle");
        play.run();
        NewsService.Program p = getField(screen,"articleProgram");
        assertNotNull(p);
        assertNull(resolved(p));
        assertNoDialog();
        prefs.online(false);
        assertNull(resolved(p));
        assertNull(DocumentRequest.selected(prefs,Online.ZERO,"maichi"));
    }
    @Test public void autoReadOnWorksForLegacyAndCurrentSharedFilesWithoutVoiceDialog() {
        legacyOnline();
        for (String title : new String[]{"Bài mẫu.pdf","Bài mẫu.epub","Bảng nhớ tạm","Văn bản từ ảnh OCR"}) {
            PluginHostBridge.lastExtras = new Bundle();
            PluginHostBridge.lastExtras.putString(DocBaoHost.EXTRA_CUSTOM_TEXT,"Mẫu không gửi qua mạng");
            PluginHostBridge.lastExtras.putString(DocBaoHost.EXTRA_CUSTOM_TITLE,title);
            DocBaoActivity screen = open();
            NewsService.Program p = getField(screen,"articleProgram");
            assertNotNull(p);
            assertEquals(title,p.story(0).title);
            assertNull(resolved(p));
            assertNoDialog();
            prefs.online(true);
        }
    }
    @Test public void actualSharedArticleAutoAndManualUseTheSingleVoiceSetting() {
        String url = "https://example.vn/tin-mau";
        Extract.registerCustom(url,"Tin thử",Collections.singletonList("Nội dung"));
        PluginHostBridge.lastExtras = new Bundle();
        PluginHostBridge.lastExtras.putString(DocBaoHost.EXTRA_SHARED_URL,url);
        NewsService.Program offline = getField(open(),"articleProgram");
        assertNotNull(offline);
        assertNull(resolved(offline));
        assertNoDialog();
        legacyOnline();
        NewsService.Program automatic = getField(open(),"articleProgram");
        assertNotNull(automatic);
        assertNull(resolved(automatic));
        assertNoDialog();
        prefs.autoRead(false);
        DocBaoActivity screen = open();
        assertNull(getField(screen,"articleProgram"));
        ((Runnable)getField(screen,"pToggle")).run();
        assertNull(resolved(getField(screen,"articleProgram")));
        assertNoDialog();
    }
    @Test public void offlineAutoReadUsesLocalSettingsAndIgnoresStaleFlag() throws Exception {
        context.getSharedPreferences("docbao",0).edit().putBoolean("online_informed",true).commit();
        call("read_text_in_player","mẫu");
        NewsService.Program p = getField(open(),"articleProgram");
        assertNotNull(p);
        assertNull(resolved(p));
        assertNoDialog();
        prefs.system(Online.ASSISTANT,"","",1,1,true);
        assertEquals(Online.ASSISTANT,resolved(getField(open(),"articleProgram")).service);
        assertNoDialog();
    }
    @Test public void toolOnlyConfirmsFileCreationAndCancelDoesNotGenerate() throws Exception {
        legacyOnline();
        JSONObject r = call("synthesize_online_voice","nội dung thử");
        assertEquals("pending", r.getString("status"));
        assertFalse(r.toString().contains("/private/"));
        DocBaoActivity screen = open();
        AlertDialog dlg = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dlg);
        assertTrue(dlg.isShowing());
        assertEquals("Tạo tệp",dlg.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
        assertNotEquals(android.view.View.VISIBLE,dlg.getButton(AlertDialog.BUTTON_NEUTRAL).getVisibility());
        assertFalse(String.valueOf(Shadows.shadowOf(dlg).getMessage()).contains("ZeroTTS"));
        assertNull(dlg.getButton(AlertDialog.BUTTON_POSITIVE).getContentDescription());
        dlg.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        assertNull(getField(screen,"exportTask"));
        assertNull(getField(screen,"articleProgram"));
    }
    @Test public void changingSettingsBeforeToolExportDoesNotSendToTheOldProvider() throws Exception {
        legacyOnline();
        call("synthesize_online_voice","nội dung thử");
        DocBaoActivity screen = open();
        prefs.online(false);
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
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
        String first = "A".repeat(Online.chunk(Online.ASSISTANT)), last = "B".repeat(120);
        File online = new File(context.getCacheDir(),"voice-local");
        online.mkdirs();
        File sentinel = new File(context.getCacheDir(),"unrelated");
        assertTrue(sentinel.createNewFile());
        for (String text : new String[]{first,last}) {
            File wav = new File(online,Online.digest("v2|" + Online.ASSISTANT + "|default|" + text) + ".wav");
            try (FileOutputStream output = new FileOutputStream(wav)) {
                output.write(WavAudio.header(160,24000));
                output.write(new byte[160]);
            }
        }
        ArticleFiles file = new ArticleFiles("Test","","docbao://custom/export","",Collections.singletonList(first+last));
        VoiceProfile profile = new VoiceProfile("","",1,1,1,Collections.emptyList());
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        prefs.system(Online.ASSISTANT,"","",1,1,true);
        Prefs.Voice selected = DocumentRequest.selected(prefs,"","");
        assertEquals(Online.ASSISTANT+"|default", selected.key());
        ArticleAudio.export(context,file,ArticleFiles.Format.WAV,profile,VoiceProfile.VIETNAMESE,
                selected, x -> {}, writer -> {writer.write(result);return "test.wav";});
        assertEquals(320, WavAudio.inspect(result.toByteArray()).size);
        assertTrue(sentinel.exists());
        assertEquals(0,context.getCacheDir().list((dir,name) -> name.startsWith("docbao-audio-")).length);
    }
}
