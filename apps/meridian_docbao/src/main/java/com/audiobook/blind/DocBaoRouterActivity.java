package com.audiobook.blind;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import com.google.android.accessibility.talkback.appstore.PluginActivityDelegate;

import java.util.ArrayList;
import java.util.List;

/**
 * Bộ định tuyến màn hình cho meridian_docbao chạy trong PluginProxyActivity.
 * Duy trì ngăn xếp màn hình (DocBaoActivity, UtilitySettingsActivity, FootballScoresActivity, LawActivity)
 * với đầy đủ vòng đời onCreate/onStart/onResume/onPause/onStop/onDestroy/onNewIntent/onBackPressed.
 */
public final class DocBaoRouterActivity implements PluginActivityDelegate {
    private Activity host;
    private Runnable unwatch;
    private final List<DocBaoScreen> stack = new ArrayList<>();
    private boolean started;
    private boolean resumed;
    // PluginProxyActivity dispatches legacy Back only. Use one callback for its whole
    // virtual stack on Android 13+, never a separate callback per utility.
    private Object backRegistration;

    @android.annotation.TargetApi(33)
    private static final class PlatformBack {
        static Object register(Activity host, DocBaoRouterActivity router) {
            android.window.OnBackInvokedCallback callback = new android.window.OnBackInvokedCallback() {
                @Override public void onBackInvoked() {
                    if (router.resumed && router.host == host && router.backRegistration == this
                            && !host.isFinishing()) router.onBackPressed();
                }
            };
            host.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            return callback;
        }
        static void unregister(Activity host, Object callback) {
            host.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                    (android.window.OnBackInvokedCallback) callback);
        }
    }

    private void detachBack() {
        resumed = false;
        if (android.os.Build.VERSION.SDK_INT >= 33 && host != null && backRegistration != null) {
            PlatformBack.unregister(host, backRegistration);
            backRegistration = null;
        }
    }

    @Override
    public void onCreate(Activity host, Bundle savedInstanceState) {
        this.host = host;
        if (!ReaderAccess.allow(host)) { host.finish(); return; }
        host.setTheme(android.R.style.Theme_Material_Light_NoActionBar);
        unwatch = ReaderAccess.watch(host, host::finish);
        DocBaoHost.ensureBootReceiverRegistered(host);
        Intent intent = host.getIntent();
        String target = resolveTarget(intent);
        if (intent != null && DocBaoActivity.class.getName().equals(target)
                && intent.getIntExtra(UtilityChrome.TAB, -1) == 2
                && !intent.hasExtra(DocBaoHost.EXTRA_CUSTOM_TEXT) && !intent.hasExtra(DocBaoHost.EXTRA_SHARED_URL)) {
            int kind = UtilityChrome.selected(host);
            target = UtilityChrome.target(kind).getName();
            // Keep the host launch intent unchanged so a recreated proxy restores
            // the current selection instead of the original shortcut destination.
            intent = new Intent(intent).putExtra(UtilityChrome.EXTRA_KIND, kind);
            intent.removeExtra(UtilityChrome.TAB);
        }
        DocBaoScreen screen = instantiate(target);
        screen.attach(host, this, intent);
        stack.add(screen);
        screen.onCreate(savedInstanceState);
    }

    @Override
    public void onStart() {
        started = true;
        DocBaoScreen top = top();
        if (top != null) top.onStart();
    }

    @Override
    public void onResume() {
        if (host == null || host.isFinishing()) return;
        if (!ReaderAccess.enabled(host)) { host.finish(); return; }
        resumed = true;
        if (android.os.Build.VERSION.SDK_INT >= 33 && backRegistration == null)
            backRegistration = PlatformBack.register(host, this);
        DocBaoScreen top = top();
        if (top != null) top.onResume();
    }

    @Override
    public void onPause() {
        detachBack();
        DocBaoScreen top = top();
        if (top != null) top.onPause();
    }

    @Override
    public void onStop() {
        started = false;
        DocBaoScreen top = top();
        if (top != null) top.onStop();
    }

    @Override
    public void onDestroy() {
        if (unwatch != null) { unwatch.run(); unwatch = null; }
        detachBack();
        for (int i = stack.size() - 1; i >= 0; i--) {
            try {
                stack.get(i).onDestroy();
            } catch (Throwable ignored) {}
        }
        stack.clear();
        host = null;
    }

    @Override
    public void onNewIntent(Intent intent) {
        if (!ReaderAccess.enabled(host)) { if (host != null) host.finish(); return; }
        if (intent == null) return;
        // Replace, rather than stack, repeated external shortcuts. Internal pushes
        // (a tool opening its settings) still retain their actual parent.
        DocBaoScreen previous = top();
        String destination = resolveTarget(intent);
        navigate(intent);
        if (previous != null && top() != previous && stack.contains(previous)
                && !UtilitySettingsActivity.class.getName().equals(destination)) {
            while (stack.size() > 1) {
                DocBaoScreen parent = stack.get(stack.size() - 2);
                if (parent.getClass() == DocBaoActivity.class) break;
                finishScreen(parent);
            }
        }
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        DocBaoScreen top = top();
        if (top != null) top.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        DocBaoScreen top = top();
        if (top != null) top.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    @Override
    public void onSaveInstanceState(Bundle outState) {
        DocBaoScreen top = top();
        if (top != null) top.onSaveInstanceState(outState);
    }

    @Override
    public boolean onBackPressed() {
        DocBaoScreen top = top();
        if (top == null) return false;
        top.onBackPressed();
        return true;
    }

    void navigate(Intent intent) {
        if (host == null || intent == null) return;
        if (!ReaderAccess.enabled(host)) { host.finish(); return; }
        String target = resolveTarget(intent);
        boolean clearTop = (intent.getFlags() & Intent.FLAG_ACTIVITY_CLEAR_TOP) != 0
                || DocBaoActivity.class.getName().equals(target);
        boolean singleTop = (intent.getFlags() & Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0;

        DocBaoScreen current = top();
        if (current != null && current.getClass().getName().equals(target) && (singleTop || clearTop)) {
            current.setIntent(intent);
            current.onNewIntent(intent);
            return;
        }

        if (clearTop) {
            int existingIndex = -1;
            for (int i = stack.size() - 1; i >= 0; i--) {
                if (stack.get(i).getClass().getName().equals(target)) {
                    existingIndex = i;
                    break;
                }
            }
            if (existingIndex >= 0) {
                if (resumed && current != null) current.onPause();
                if (started && current != null) current.onStop();
                for (int i = stack.size() - 1; i > existingIndex; i--) {
                    DocBaoScreen popped = stack.remove(i);
                    try { popped.onDestroy(); } catch (Throwable ignored) {}
                }
                DocBaoScreen restored = top();
                if (restored != null) {
                    View v = restored.contentView();
                    if (v != null) host.setContentView(v);
                    restored.setIntent(intent);
                    restored.onNewIntent(intent);
                    if (started) restored.onStart();
                    if (resumed) restored.onResume();
                }
                return;
            }
        }

        if (current != null) {
            if (resumed) current.onPause();
            if (started) current.onStop();
        }
        DocBaoScreen next = instantiate(target);
        next.attach(host, this, intent);
        stack.add(next);
        next.onCreate(null);
        if (started) next.onStart();
        if (resumed) next.onResume();
    }

    void finishScreen(DocBaoScreen screen) {
        if (host == null) return;
        int idx = stack.indexOf(screen);
        if (idx < 0) return;
        if (stack.size() <= 1) {
            // A direct tool shortcut has no previous DocBaoActivity. Replace that
            // single screen, rather than exiting or keeping the shortcut below Home.
            if (screen.getClass() != DocBaoActivity.class) {
                navigate(DocBaoHost.activityIntent(host, DocBaoActivity.class));
                finishScreen(screen);
                return;
            }
            host.finish();
            return;
        }
        boolean wasTop = (idx == stack.size() - 1);
        if (wasTop) {
            if (resumed) screen.onPause();
            if (started) screen.onStop();
        }
        stack.remove(idx);
        try { screen.onDestroy(); } catch (Throwable ignored) {}
        if (wasTop) {
            DocBaoScreen nextTop = top();
            if (nextTop != null) {
                View v = nextTop.contentView();
                if (v != null) host.setContentView(v);
                if (started) nextTop.onStart();
                if (resumed) nextTop.onResume();
            }
        }
    }

    private DocBaoScreen top() {
        return stack.isEmpty() ? null : stack.get(stack.size() - 1);
    }

    private static String resolveTarget(Intent intent) {
        if (intent != null) {
            String target = intent.getStringExtra(DocBaoHost.EXTRA_SCREEN);
            if (target != null && !target.isEmpty()) return target;
        }
        return DocBaoActivity.class.getName();
    }

    private static DocBaoScreen instantiate(String className) {
        if (UtilitySettingsActivity.class.getName().equals(className)) {
            return new UtilitySettingsActivity();
        }
        if (FootballScoresActivity.class.getName().equals(className)) {
            return new FootballScoresActivity();
        }
        if (vn.docphapluat.LawActivity.class.getName().equals(className)) {
            return new vn.docphapluat.LawActivity();
        }
        return new DocBaoActivity();
    }
}
