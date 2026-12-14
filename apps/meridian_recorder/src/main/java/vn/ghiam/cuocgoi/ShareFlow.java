package vn.ghiam.cuocgoi;

import android.app.Activity;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.List;

/** Prepare on a worker. A failed group never reaches the chooser. */
final class ShareFlow {
    interface Result { void ready(ArrayList<Uri> uris); }

    static void prepare(Context context, List<String> ids, Result callback) {
        Context app = context.getApplicationContext();
        List<String> requested = new ArrayList<>(ids);
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            ArrayList<Uri> prepared = new ArrayList<>();
            try {
                for (String id : requested) prepared.add(ShareGrants.create(app, id));
            } catch (Exception error) {
                discard(prepared);
                prepared.clear();
            }
            main.post(() -> callback.ready(prepared));
        }, "RecorderShare").start();
    }

    static void discard(List<Uri> uris) {
        for (Uri uri : uris) ShareGrants.discard(uri);
    }

    static Intent intent(Context context, ArrayList<Uri> uris) {
        List<String> types = new ArrayList<>();
        ClipData clip = null;
        for (Uri uri : uris) {
            types.add(ShareGrants.mime(context, uri));
            if (clip == null) clip = ClipData.newRawUri("Bản ghi", uri);
            else clip.addItem(new ClipData.Item(uri));
        }
        Intent share = new Intent();
        if (uris.size() == 1) share.setAction(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.get(0));
        else share.setAction(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        share.setType(AudioExportPolicy.commonMime(types));
        share.setClipData(clip);
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return share;
    }

    static void send(Context context, ArrayList<Uri> uris) {
        Intent chooser = Intent.createChooser(intent(context, uris), "Chia sẻ bản ghi");
        if (!(context instanceof Activity)) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(chooser);
    }
    private ShareFlow() {}
}
