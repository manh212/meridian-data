package vn.sosang.calculator;

import android.app.Activity;
import android.os.Bundle;

public final class MainActivity extends Activity {
    private CasioPluginApp app;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        app = new CasioPluginApp();
        setContentView(app.onCreateView(this, savedInstanceState));
    }

    @Override
    public void onBackPressed() {
        if (app == null || !app.onBackPressed()) {
            super.onBackPressed();
        }
    }

    @Override
    protected void onPause() {
        if (app != null) app.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (app != null) app.onDestroy();
        super.onDestroy();
    }
}
