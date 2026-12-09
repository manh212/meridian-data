package com.lephuong.filemanager;

import android.app.Activity;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import com.google.android.accessibility.talkback.appstore.PluginHostBridge;

/**
 * Cấp địa chỉ content:// thông qua androidx.core.content.FileProvider có sẵn của Meridian
 * (${applicationId}.providers.FileProvider), thay thế cho ContentProvider cũ tự viết.
 */
public final class FmUri {

    public static final String PLUGIN_ID = "meridian_file_manager";
    private static final String PLUGIN_ACTIVITY = "com.google.android.accessibility.talkback.appstore.PluginAppActivity";
    private static final String EXTRA_PLUGIN_ID = "meridian_plugin_id";

    private FmUri() {}

    public static String authority(Context c) {
        return c.getPackageName() + ".providers.FileProvider";
    }

    public static Uri uriFor(Context c, File f) {
        if (f == null || !f.isFile() || !f.canRead()) {
            throw new IllegalArgumentException("File is missing or unreadable");
        }
        Context app = c.getApplicationContext();
        Uri uri = PluginHostBridge.getUriForFile(app != null ? app : c, f);
        if (uri == null || !"content".equals(uri.getScheme()) || !authority(c).equals(uri.getAuthority())) {
            throw new IllegalStateException("Host FileProvider did not return a shareable content URI");
        }
        return uri;
    }

    public static Intent shareChooser(Context c, List<File> files, String title) {
        if (files == null || files.isEmpty()) throw new IllegalArgumentException("No files to share");
        ArrayList<Uri> uris = new ArrayList<>();
        List<String> mimeTypes = new ArrayList<>();
        ClipData clip = null;
        for (File file : files) {
            Uri uri = uriFor(c, file);
            uris.add(uri);
            mimeTypes.add(Fm.mime(file.getName()));
            if (clip == null) clip = ClipData.newRawUri(file.getName(), uri);
            else clip.addItem(new ClipData.Item(uri));
        }
        Intent send = new Intent(uris.size() == 1 ? Intent.ACTION_SEND : Intent.ACTION_SEND_MULTIPLE);
        send.setType(FmSharePolicy.commonMime(mimeTypes));
        if (uris.size() == 1) send.putExtra(Intent.EXTRA_STREAM, uris.get(0));
        else send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        send.setClipData(clip);
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent chooser = Intent.createChooser(send, title);
        chooser.setClipData(clip);
        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (!(c instanceof Activity)) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return chooser;
    }

    /** Intent mở tệp bằng ứng dụng khác. */
    public static Intent viewIntent(Context c, File f, String mime) {
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uriFor(c, f), mime != null ? mime : Fm.mime(f.getName()));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (!(c instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return i;
    }

    /** Intent mở Quản lý tệp thông qua PluginAppActivity của Meridian. */
    public static Intent launcherIntent(Context c, String path, String action) {
        Intent i = new Intent();
        i.setClassName(c.getPackageName(), PLUGIN_ACTIVITY);
        i.putExtra(EXTRA_PLUGIN_ID, PLUGIN_ID);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (path != null) i.putExtra("path", path);
        if (action != null) i.putExtra("action", action);
        return i;
    }
}
