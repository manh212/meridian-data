package com.lephuong.filemanager;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Environment;
import android.os.Process;
import android.os.UserManager;
import android.provider.Settings;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;

import java.io.File;
import java.io.IOException;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

/** Isolated Robolectric (API 35) intent capture. Files are empty; no installer is executed. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, shadows = FmApkLauncherTest.Bridge.class,
        instrumentedPackages = "com.google.android.accessibility.talkback.appstore")
public class FmApkLauncherTest {
    @Implements(value = PluginHostBridge.class, isInAndroidSdk = false)
    public static class Bridge {
        static boolean badUri;

        @Implementation
        public static Uri getUriForFile(Context context, File file) {
            return badUri ? Uri.fromFile(file) : new Uri.Builder().scheme("content")
                    .authority(FmUri.authority(context)).appendPath("files").appendPath(file.getName()).build();
        }
    }

    public static class Host extends Activity {
        Intent sent;
        int attempts;
        RuntimeException failure;

        @Override public void startActivity(Intent intent) {
            attempts++;
            if (failure != null) throw failure;
            sent = intent;
        }
    }

    private Host host;
    private File apk;
    private String spoken;

    @Before public void setup() throws IOException {
        host = Robolectric.buildActivity(Host.class).setup().get();
        shadowOf(host.getPackageManager()).setCanRequestPackageInstalls(true);
        Bridge.badUri = false;
        apk = File.createTempFile("Tệp mẫu #", ".APK", host.getCacheDir());
    }

    private void tap() {
        new FileActivity(host) {
            @Override void say(String message) { spoken = message; }
        }.openFile(apk);
    }

    private void checkView(Intent intent) {
        assertEquals(Intent.ACTION_VIEW, intent.getAction());
        assertEquals("application/vnd.android.package-archive", intent.getType());
        assertEquals("content", intent.getScheme());
        assertEquals(FmUri.authority(host), intent.getData().getAuthority());
        assertEquals(apk.getName(), intent.getData().getLastPathSegment());
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, intent.getFlags());
        assertEquals(1, intent.getClipData().getItemCount());
        assertEquals(intent.getData(), intent.getClipData().getItemAt(0).getUri());
    }

    @Test public void singleApkUsesTypedReadOnlyViewWithoutPrematureSpeech() {
        tap();
        assertNull(spoken);
        assertEquals(1, host.attempts);
        checkView(host.sent);
    }

    @Test public void downloadWithSystemHandlerLaunchesDirectly() throws IOException {
        File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        assertTrue(downloads.isDirectory() || downloads.mkdirs());
        apk = File.createTempFile("Download", ".apk", downloads);
        handler(true);
        tap();
        assertNull(spoken);
        checkView(host.sent);
    }

    private void handler(boolean system) {
        ResolveInfo result = new ResolveInfo();
        result.activityInfo = new ActivityInfo();
        result.activityInfo.name = "example.ViewActivity";
        result.activityInfo.packageName = "example";
        result.activityInfo.applicationInfo = new ApplicationInfo();
        result.activityInfo.applicationInfo.packageName = "example";
        result.activityInfo.applicationInfo.flags = system ? ApplicationInfo.FLAG_SYSTEM : 0;
        result.activityInfo.exported = true;
        shadowOf(host.getPackageManager()).addResolveInfoForIntent(FmUri.viewIntent(host, apk, null), result);
    }

    @Test public void thirdPartyDefaultGetsChooserInsteadOfAutomaticGrant() {
        handler(false);
        tap();
        assertEquals(Intent.ACTION_CHOOSER, host.sent.getAction());
        Intent target = host.sent.getParcelableExtra(Intent.EXTRA_INTENT);
        checkView(target);
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, host.sent.getFlags());
        assertEquals(target.getData(), host.sent.getClipData().getItemAt(0).getUri());
    }

    @Test public void missingSourcePermissionOpensOnlySettingsWithoutAFileGrant() {
        shadowOf(host.getPackageManager()).setCanRequestPackageInstalls(false);
        tap();
        assertEquals(1, host.attempts);
        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, host.sent.getAction());
        assertEquals("package:" + host.getPackageName(), host.sent.getDataString());
        assertNull(host.sent.getClipData());
        assertEquals(0, host.sent.getFlags());
        assertTrue(spoken.contains("mở lại tệp"));
    }

    @Test public void adminPolicyBlocksLaunchAndPermissionPrompt() {
        shadowOf(host.getSystemService(UserManager.class)).setUserRestriction(
                Process.myUserHandle(), UserManager.DISALLOW_INSTALL_APPS, true);
        tap();
        assertEquals(0, host.attempts);
        assertTrue(spoken.contains("Chính sách"));
    }

    @Test public void noInstallerReportsFailureAndNeverRetriesAsWildcard() {
        host.failure = new ActivityNotFoundException();
        tap();
        assertEquals(1, host.attempts);
        assertTrue(spoken.contains("Không tìm thấy trình cài đặt"));
    }

    @Test public void forbiddenHandoffDoesNotRetry() {
        host.failure = new SecurityException();
        tap();
        assertEquals(1, host.attempts);
        assertTrue(spoken.contains("không cho phép"));
    }

    @Test public void invalidUrisMissingFilesAndSplitArchivesStayOutOfHandoff() {
        Bridge.badUri = true;
        tap();
        assertTrue(spoken.contains("Không đọc được"));
        Bridge.badUri = false;
        assertNotNull(FmApkLauncher.open(host, new File(host.getCacheDir(), "missing.apk")));
        for (String ext : new String[] {"apks", "xapk", "apkm"}) {
            assertTrue(FmApk.isSplitPackage("parts." + ext));
            assertNotNull(FmApkLauncher.open(host, new File(host.getCacheDir(), "parts." + ext)));
        }
        assertEquals(0, host.attempts);
    }
}
