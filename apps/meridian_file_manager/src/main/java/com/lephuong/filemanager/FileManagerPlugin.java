package com.lephuong.filemanager;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;

import com.google.android.accessibility.talkback.appstore.PluginAppHost;

/**
 * Điểm vào chính cho gói plugin meridian_file_manager (.mpk) chạy bên trong PluginAppActivity.
 */
public final class FileManagerPlugin implements PluginAppHost {

    private FileActivity delegate;

    @Override
    public View onCreateView(Activity host, Bundle savedInstanceState) {
        delegate = new FileActivity(host);
        return delegate.onCreateView(savedInstanceState);
    }

    @Override
    public void onResume() {
        if (delegate != null) delegate.onResume();
    }

    @Override
    public void onPause() {
        if (delegate != null) delegate.onPause();
    }

    @Override
    public void onDestroy() {
        if (delegate != null) {
            delegate.onDestroy();
            delegate = null;
        }
    }

    @Override
    public boolean onBackPressed() {
        return delegate != null && delegate.onBackPressed();
    }

    @Override
    public void onNewIntent(Intent intent) {
        if (delegate != null && intent != null) delegate.onNewIntent(intent);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        return delegate != null && delegate.onKeyDown(keyCode, event);
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (delegate != null) delegate.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (delegate != null) delegate.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }
}
