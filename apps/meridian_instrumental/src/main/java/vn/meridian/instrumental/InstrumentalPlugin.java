package vn.meridian.instrumental;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;

import com.google.android.accessibility.talkback.appstore.PluginAppHost;
import com.google.android.accessibility.talkback.appstore.PluginHostBridge;

/**
 * Entry point for Nhạc cụ Meridian on the Meridian App Store (.mpk).
 * Launches MainActivity inside the host's PluginProxyActivity.
 */
public final class InstrumentalPlugin implements PluginAppHost {
    public static final String PLUGIN_ID = "meridian_instrumental";

    @Override
    public View onCreateView(Activity host, Bundle state) {
        Bundle extras = host.getIntent() != null ? host.getIntent().getExtras() : null;
        PluginHostBridge.launchProxyActivity(
                host, PLUGIN_ID, MainActivity.class.getName(), extras, false);
        host.finish();
        return new View(host);
    }
}
