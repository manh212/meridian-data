package com.ngocnhi.tinnhan;

import android.content.Context;
import android.content.Intent;
import androidx.annotation.Keep;
import androidx.annotation.NonNull;
import com.google.android.accessibility.talkback.appstore.MeridianSmsHost;
import com.google.android.accessibility.talkback.appstore.PluginActivityDelegate;

/** Điểm vào chính của gói plugin Tin nhắn Meridian (meridian_sms.mpk). */
@Keep
public final class MeridianSmsPlugin implements MeridianSmsHost {
    public MeridianSmsPlugin() {}

    @NonNull
    @Override
    public PluginActivityDelegate createConversationsDelegate() {
        return new ConversationsActivity();
    }

    @NonNull
    @Override
    public PluginActivityDelegate createThreadDelegate() {
        return new ThreadActivity();
    }

    @Override
    public void onSmsDeliver(@NonNull Context context, @NonNull Intent intent) {
        SmsReceiver.handleDeliver(context, intent);
    }

    @Override
    public void onMmsDeliver(@NonNull Context context, @NonNull Intent intent) {
        MmsReceiver.handleDeliver(context, intent);
    }

    @Override
    public void onActionBroadcast(@NonNull Context context, @NonNull Intent intent, int resultCode) {
        TnActionReceiver.handleAction(context, intent, resultCode);
    }

    @Override
    public void onRespondViaMessage(@NonNull Context context, @NonNull Intent intent) {
        RespondService.handleRespond(context, intent);
    }
}
