package com.google.android.accessibility.talkback.appstore;

/** Entry method only: production compiles against the host SDK, whose default methods have no JVM bodies. */
public interface PluginAppHost {
    android.view.View onCreateView(android.app.Activity host, android.os.Bundle state);
}
