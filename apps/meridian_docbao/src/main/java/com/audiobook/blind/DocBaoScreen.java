package com.audiobook.blind;

import android.app.Activity;
import android.content.ContextWrapper;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

/**
 * Lớp cơ sở thay thế android.app.Activity cho 4 màn hình của Đọc Báo
 * (DocBaoActivity, UtilitySettingsActivity, FootballScoresActivity, LawActivity)
 * để chạy gọn trong một PluginProxyActivity duy nhất của Meridian.
 */
public abstract class DocBaoScreen extends ContextWrapper {
    public static final int RESULT_OK = Activity.RESULT_OK;
    public static final int RESULT_CANCELED = Activity.RESULT_CANCELED;
    protected Activity host;
    private DocBaoRouterActivity router;
    private Intent screenIntent;
    private View contentView;

    public DocBaoScreen() {
        super(null);
    }

    final void attach(Activity host, DocBaoRouterActivity router, Intent intent) {
        this.host = host;
        this.router = router;
        this.screenIntent = intent;
        attachBaseContext(host);
    }

    public final Activity hostActivity() {
        return host;
    }

    public Intent getIntent() {
        return screenIntent != null ? screenIntent : (host != null ? host.getIntent() : new Intent());
    }

    public void setIntent(Intent intent) {
        this.screenIntent = intent;
    }

    public Window getWindow() {
        return host.getWindow();
    }

    public WindowManager getWindowManager() {
        return host.getWindowManager();
    }

    public LayoutInflater getLayoutInflater() {
        return host.getLayoutInflater();
    }

    public void setTitle(CharSequence title) {
        host.setTitle(title);
    }

    public void setContentView(View view) {
        if (view != null) {
            view.setFitsSystemWindows(true);
        }
        this.contentView = view;
        host.setContentView(view);
        if (view != null) {
            view.requestApplyInsets();
        }
    }

    final View contentView() {
        return contentView;
    }

    public void runOnUiThread(Runnable action) {
        host.runOnUiThread(action);
    }

    @Override
    public void startActivity(Intent intent) {
        if (intent != null && intent.hasExtra(DocBaoHost.EXTRA_SCREEN) && router != null) {
            router.navigate(intent);
            return;
        }
        host.startActivity(intent);
    }

    public void startActivityForResult(Intent intent, int requestCode) {
        host.startActivityForResult(intent, requestCode);
    }

    public void requestPermissions(String[] permissions, int requestCode) {
        if (Build.VERSION.SDK_INT >= 23) {
            host.requestPermissions(permissions, requestCode);
        }
    }

    public boolean shouldShowRequestPermissionRationale(String permission) {
        return Build.VERSION.SDK_INT >= 23 && host.shouldShowRequestPermissionRationale(permission);
    }

    public void finish() {
        if (router != null) router.finishScreen(this);
        else if (host != null) host.finish();
    }

    public void finishAndRemoveTask() {
        if (router != null) router.finishScreen(this);
        else if (host != null) {
            if (Build.VERSION.SDK_INT >= 21) host.finishAndRemoveTask();
            else host.finish();
        }
    }

    public android.content.SharedPreferences getPreferences(int mode) {
        return getSharedPreferences("docbao_" + getClass().getSimpleName(), mode);
    }

    public android.window.OnBackInvokedDispatcher getOnBackInvokedDispatcher() {
        return host.getOnBackInvokedDispatcher();
    }

    public boolean isFinishing() {
        return host == null || host.isFinishing();
    }

    public boolean isDestroyed() {
        return host == null || (Build.VERSION.SDK_INT >= 17 && host.isDestroyed());
    }

    protected void onCreate(Bundle savedInstanceState) {}

    protected void onStart() {}

    protected void onResume() {}

    protected void onPause() {}

    protected void onStop() {}

    protected void onDestroy() {}

    protected void onNewIntent(Intent intent) {}

    protected void onActivityResult(int requestCode, int resultCode, Intent data) {}

    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {}

    protected void onSaveInstanceState(Bundle outState) {}

    public void onBackPressed() {
        finish();
    }
}
