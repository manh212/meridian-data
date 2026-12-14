package com.khiemthi.dienthoai;

import android.app.Activity;
import android.content.ComponentName;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.CallLog;
import android.telecom.Connection;
import android.telecom.ConnectionRequest;
import android.telecom.ConnectionService;
import android.telecom.DisconnectCause;
import android.telecom.PhoneAccount;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;

import java.util.Collections;
import java.util.List;

/**
 * Trợ lý gọi through Android's own calls (Telecom). The fake call comes from a calling account of this app, so
 * the system treats it as a real incoming call: its ringtone and vibration, the call state other apps and the
 * screen reader see, the gestures and keys set on the phone (volume key to silence, power key to end, flip,
 * headset and watch buttons), and the same call screen and notification as any call. The other side's voice
 * is the sentences, played through the call's sound path.
 *
 * The account has to be switched on once by the user in the phone's calling accounts; until then the app's
 * own fake call (FakeCallService) is used.
 */
public class FakeConnectionService extends ConnectionService {
    static final String ACCOUNT_ID = "tro_ly_goi";
    static final String EXTRA_SIM = "com.khiemthi.dienthoai.fake_sim", EXTRA_NETWORK = "com.khiemthi.dienthoai.fake_network",
            EXTRA_NAME = "com.khiemthi.dienthoai.fake_name";
    private static final String EXTRA_REDIAL = "fake_redial";
    private static final long RING_MS = 30_000;

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static FakeConnection current;
    private static int pendingId;
    private static boolean pendingRedial;
    private static long pendingSince;

    // ---------- the calling account ----------

    static PhoneAccountHandle handle(Context c) {
        return new PhoneAccountHandle(new ComponentName(c, FakeConnectionService.class), ACCOUNT_ID);
    }

    static boolean isOurs(Context c, PhoneAccountHandle h) {
        return h != null && h.getComponentName() != null && h.getComponentName().getPackageName().equals(c.getPackageName())
                && FakeConnectionService.class.getName().equals(h.getComponentName().getClassName());
    }

    /** Registers the "Trợ lý gọi" calling account (harmless when it is there already). */
    static void register(Context c) {
        try {
            TelecomManager t = (TelecomManager) c.getSystemService(Context.TELECOM_SERVICE);
            if (t == null) return;
            PhoneAccount a = PhoneAccount.builder(handle(c), "Trợ lý gọi")
                    .setCapabilities(PhoneAccount.CAPABILITY_CALL_PROVIDER)
                    .setShortDescription("Cuộc gọi giả lập của ứng dụng Điện thoại")
                    // an own scheme, so the phone never offers this account for calls you make
                    .setSupportedUriSchemes(Collections.singletonList("trolygoi"))
                    .build();
            t.registerPhoneAccount(a);
        } catch (Exception ignored) {}
    }

    /** Whether the user has switched the account on in the phone's calling accounts. */
    static boolean enabled(Context c) {
        try {
            TelecomManager t = (TelecomManager) c.getSystemService(Context.TELECOM_SERVICE);
            PhoneAccount a = t == null ? null : t.getPhoneAccount(handle(c));
            return a != null && a.isEnabled();
        } catch (Exception e) {
            return false;
        }
    }

    /** Opens the phone's calling accounts, where "Trợ lý gọi" is switched on. */
    static boolean openSettings(Activity a) {
        register(a);
        for (Intent i : new Intent[]{new Intent(TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS),
                new Intent("android.telecom.action.CHANGE_PHONE_ACCOUNTS").setPackage("com.android.server.telecom"),
                new Intent(TelecomManager.ACTION_SHOW_CALL_SETTINGS)}) {
            try { a.startActivity(i); return true; } catch (Exception ignored) {}
        }
        return false;
    }

    static boolean busy() {
        return current != null || (pendingId != 0 && System.currentTimeMillis() - pendingSince < 10_000);
    }

    /** Rings through Telecom. False when the account is off (or Telecom refused): the caller then uses the app's own fake call. */
    static boolean ring(Context ctx, int id, boolean redial) {
        if (!ReaderAccess.enabled(ctx)) return false;
        try { FakeCalls.Call fc = FakeCalls.call(ctx, id); if (fc != null) FakeTalk.prewarm(ctx, fc); } catch (Exception ignored) {}
        Context c = ctx.getApplicationContext();
        if (!FakeCalls.isFeatureEnabled(c)) return false;
        register(c);
        if (!enabled(c)) return false;
        FakeCalls.Call call = FakeCalls.call(c, id);
        if (call == null) return true;
        if (busy() || FakeCallService.busy() || FakeCallService.realCallInProgress(c)) {
            FakeCalls.postpone(c, id, redial, 60_000);   // another call is on: ring a minute after
            return true;
        }
        Bundle inner = new Bundle();
        inner.putInt(FakeCalls.EXTRA_ID, id);
        inner.putBoolean(EXTRA_REDIAL, redial);
        Bundle extras = new Bundle();
        extras.putParcelable(TelecomManager.EXTRA_INCOMING_CALL_ADDRESS, address(call));
        extras.putBundle(TelecomManager.EXTRA_INCOMING_CALL_EXTRAS, inner);
        extras.putInt(FakeCalls.EXTRA_ID, id);
        extras.putBoolean(EXTRA_REDIAL, redial);
        try {
            TelecomManager t = (TelecomManager) c.getSystemService(Context.TELECOM_SERVICE);
            pendingId = id;
            pendingRedial = redial;
            pendingSince = System.currentTimeMillis();
            t.addNewIncomingCall(handle(c), extras);
            FakeCallService.prepare(c, call, redial);
            return true;
        } catch (Exception e) {
            pendingId = 0;
            return false;
        }
    }

    private static Uri address(FakeCalls.Call call) { return Uri.fromParts(PhoneAccount.SCHEME_TEL, call.number, null); }

    /** A real call came in or went out: the fake call steps aside. */
    static void yieldToRealCall() {
        FakeConnection f = current;
        if (f == null) return;
        if (f.getState() == Connection.STATE_RINGING) f.missed();
        else f.remoteHangUp();
    }

    /** "SIM 1 Viettel" chosen for the fake call, from the call's extras. */
    static String simName(Context c, Bundle extras) {
        int slot = extras == null ? -1 : extras.getInt(EXTRA_SIM, -1);
        if (slot < 0) return "";
        List<SimCards.Sim> sims = SimCards.list(c);
        for (SimCards.Sim s : sims) if (s.slot == slot) return s.name(sims.size() >= 2);
        return "SIM " + (slot + 1);
    }

    // ---------- Telecom asks for the call ----------

    @Override public Connection onCreateIncomingConnection(PhoneAccountHandle account, ConnectionRequest request) {
        int id = 0;
        boolean redial = pendingRedial;
        Bundle e = request == null ? null : request.getExtras();
        if (e != null) {
            id = e.getInt(FakeCalls.EXTRA_ID, 0);
            Bundle inner = e.getBundle(TelecomManager.EXTRA_INCOMING_CALL_EXTRAS);
            if (id == 0 && inner != null) id = inner.getInt(FakeCalls.EXTRA_ID, 0);
            if (e.containsKey(EXTRA_REDIAL)) redial = e.getBoolean(EXTRA_REDIAL);
            else if (inner != null && inner.containsKey(EXTRA_REDIAL)) redial = inner.getBoolean(EXTRA_REDIAL);
        }
        if (id == 0) id = pendingId;
        pendingId = 0;
        FakeCalls.Call call = ReaderAccess.enabled(this) ? FakeCalls.call(this, id) : null;
        if (call == null) {
            Connection gone = new Connection() {};
            gone.setDisconnected(new DisconnectCause(DisconnectCause.CANCELED));
            return gone;
        }
        FakeConnection f = new FakeConnection(getApplicationContext(), call, redial);
        current = f;
        return f;
    }

    @Override public void onCreateIncomingConnectionFailed(PhoneAccountHandle account, ConnectionRequest request) {
        // Telecom would not take it (for example too many calls): ring the app's own way instead
        int id = pendingId;
        boolean redial = pendingRedial;
        pendingId = 0;
        if (id == 0 || !ReaderAccess.enabled(this)) return;
        Context c = getApplicationContext();
        android.content.Intent i = new android.content.Intent(c, FakeCallService.class).setAction(FakeCallService.ACTION_START)
                .putExtra(FakeCalls.EXTRA_ID, id).putExtra("redial", true);
        try {
            if (android.os.Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception ignored) {
            FakeCalls.postpone(c, id, redial, 60_000);
        }
    }

    // ---------- you call the fake caller ----------

    private static int pendingOutId;

    /**
     * You call a fake caller's number from the app: the call goes out through Trợ lý gọi, it rings like any call,
     * and the fake caller picks up and talks as set up. True when the call was placed (or must not go out for real).
     */
    static boolean callOut(Context ctx, FakeCalls.Call call) {
        if (!ReaderAccess.allow(ctx)) return true; // handled: never fall through to the SIM
        Context c = ctx.getApplicationContext();
        register(c);
        if (!enabled(c)) {
            // never ring the real number instead: it may belong to someone
            PhoneHost.speakDirect(c, "Hãy bật tài khoản gọi Trợ lý gọi để gọi " + call.who(), true);
            try { c.startActivity(new Intent(TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) {}
            return true;
        }
        if (busy()) return true;
        if (c.checkSelfPermission(android.Manifest.permission.CALL_PHONE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            PhoneHost.speakDirect(c, "Chưa cấp quyền gọi điện cho Meridian", true);
            return true;
        }
        Bundle out = new Bundle();
        out.putInt(FakeCalls.EXTRA_ID, call.id);
        Bundle extras = new Bundle();
        extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle(c));
        extras.putBundle(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS, out);
        try {
            TelecomManager t = (TelecomManager) c.getSystemService(Context.TELECOM_SERVICE);
            pendingOutId = call.id;
            // the account's own scheme: only Trợ lý gọi can take this call, never a SIM
            t.placeCall(Uri.fromParts("trolygoi", call.number, null), extras);
            return true;
        } catch (Exception e) {
            pendingOutId = 0;
            return false;
        }
    }

    @Override public Connection onCreateOutgoingConnection(PhoneAccountHandle account, ConnectionRequest request) {
        if (!ReaderAccess.enabled(this)) {
            pendingOutId = 0;
            return Connection.createFailedConnection(new DisconnectCause(DisconnectCause.CANCELED));
        }
        Bundle e = request == null ? null : request.getExtras();
        int id = e == null ? 0 : e.getInt(FakeCalls.EXTRA_ID, 0);
        if (id == 0 && e != null && e.getBundle(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS) != null)
            id = e.getBundle(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS).getInt(FakeCalls.EXTRA_ID, 0);
        if (id == 0) id = pendingOutId;
        pendingOutId = 0;
        FakeCalls.Call call = id == 0 ? null : FakeCalls.call(this, id);
        if (call == null && request != null && request.getAddress() != null)
            call = FakeCalls.answering(this, request.getAddress().getSchemeSpecificPart());
        if (call == null || current != null) {
            Connection c = new Connection() {};
            c.setDisconnected(new DisconnectCause(call == null ? DisconnectCause.ERROR : DisconnectCause.BUSY));
            return c;
        }
        FakeCalls.Call copy = call.copy();
        copy.log = true;   // a call you make is in the call log like any other
        FakeConnection f = new FakeConnection(getApplicationContext(), copy, false, true);
        current = f;
        return f;
    }

    @Override public void onCreateOutgoingConnectionFailed(PhoneAccountHandle account, ConnectionRequest request) { pendingOutId = 0; }

    // ---------- one fake call ----------

    static final class FakeConnection extends Connection {
        private final Context ctx;
        private final FakeCalls.Call call;
        private final long ringAt = System.currentTimeMillis();
        private long answeredAt;
        private FakeTalk talk;
        private boolean over, muted;
        private final boolean outgoing;
        private ToneGenerator ringback;
        private final Runnable missedTimer = this::missed;
        private final Runnable stopReaderWatch;

        FakeConnection(Context ctx, FakeCalls.Call call, boolean redial) { this(ctx, call, redial, false); }

        FakeConnection(Context ctx, FakeCalls.Call call, boolean redial, boolean outgoing) {
            this.outgoing = outgoing;
            this.ctx = ctx;
            this.call = call;
            stopReaderWatch = ReaderAccess.watch(ctx, this::readerOff);
            setAudioModeIsVoip(true);
            setConnectionCapabilities(CAPABILITY_MUTE);
            setAddress(address(call), call.number.isEmpty() ? TelecomManager.PRESENTATION_RESTRICTED : TelecomManager.PRESENTATION_ALLOWED);
            if (!call.name.isEmpty()) setCallerDisplayName(call.name, TelecomManager.PRESENTATION_ALLOWED);
            Bundle x = new Bundle();
            x.putInt(EXTRA_SIM, call.sim);
            x.putString(EXTRA_NETWORK, call.network());
            x.putString(EXTRA_NAME, call.name);
            if (android.os.Build.VERSION.SDK_INT >= 25) putExtras(x); else setExtras(x);
            if (outgoing) {
                setDialing();
                // the ringback you hear while it rings at the other end, then they pick up after a few rings
                main.postDelayed(() -> {
                    if (over) return;
                    try { ringback = new ToneGenerator(android.media.AudioManager.STREAM_VOICE_CALL, 70); ringback.startTone(ToneGenerator.TONE_SUP_RINGTONE); }
                    catch (Exception ignored) {}
                }, 1500);
                main.postDelayed(this::pickUp, 1500 + 5000 + new java.util.Random().nextInt(6000));
                return;
            }
            setRinging();
            main.postDelayed(missedTimer, RING_MS);
        }

        private void stopRingback() {
            if (ringback != null) { try { ringback.stopTone(); ringback.release(); } catch (Exception ignored) {} ringback = null; }
        }

        /** The fake caller picks up your call. */
        private void pickUp() {
            if (over || getState() != STATE_DIALING) return;
            stopRingback();
            setActive();
            begin();
        }

        @Override public void onAnswer() {
            if (over || outgoing || getState() != STATE_RINGING) return;
            main.removeCallbacks(missedTimer);
            setActive();
            begin();
        }

        private void readerOff() {
            if (over) return;
            over = true;
            stopReaderWatch.run();
            main.removeCallbacksAndMessages(null);
            stopRingback();
            if (talk != null) talk.stop();
            setDisconnected(new DisconnectCause(DisconnectCause.CANCELED));
            destroy();
            if (current == this) current = null;
        }

        private void begin() {
            if (!ReaderAccess.enabled(ctx)) { readerOff(); return; }
            answeredAt = System.currentTimeMillis();
            FakeCalls.Call saved = outgoing ? null : FakeCalls.call(ctx, call.id);
            if (saved != null && saved.attempts != 0) { saved.attempts = 0; FakeCalls.put(ctx, saved); }
            talk = new FakeTalk(ctx, call, new FakeTalk.Host() {
                @Override public void remoteHangUp() { FakeConnection.this.remoteHangUp(); }
                @Override public boolean muted() { return muted; }
            });
            talk.start();
            int length = call.length > 0 ? call.length : talk.talks() ? 600 : 0;   // a conversation ends by itself after 10 minutes at most
            if (length > 0) main.postDelayed(this::remoteHangUp, length * 1000L);
        }

        @Override public void onAnswer(int videoState) { onAnswer(); }

        @SuppressWarnings("deprecation")
        @Override public void onCallAudioStateChanged(android.telecom.CallAudioState state) { muted = state != null && state.isMuted(); }

        @Override public void onReject() {
            if (over || outgoing) return;
            end(new DisconnectCause(DisconnectCause.REJECTED), CallLog.Calls.REJECTED_TYPE);
            FakeCallService.planRedial(ctx, call.id);
        }

        @Override public void onReject(String replyMessage) { onReject(); }

        @Override public void onDisconnect() {
            if (over) return;
            if (outgoing) { end(new DisconnectCause(DisconnectCause.LOCAL), CallLog.Calls.OUTGOING_TYPE); return; }
            if (getState() == STATE_RINGING) { onReject(); return; }
            end(new DisconnectCause(DisconnectCause.LOCAL), CallLog.Calls.INCOMING_TYPE);
        }

        @Override public void onAbort() { onDisconnect(); }

        void missed() {
            if (over || outgoing || getState() != STATE_RINGING) return;
            end(new DisconnectCause(DisconnectCause.MISSED), CallLog.Calls.MISSED_TYPE);
            FakeCallService.planRedial(ctx, call.id);
        }

        /** The other side hangs up: the time is up, the sentences are over, or a real call came. */
        void remoteHangUp() {
            if (over || getState() != STATE_ACTIVE) return;
            end(new DisconnectCause(DisconnectCause.REMOTE, null, null, "remote", ToneGenerator.TONE_PROP_PROMPT),
                    outgoing ? CallLog.Calls.OUTGOING_TYPE : CallLog.Calls.INCOMING_TYPE);
        }

        private void end(DisconnectCause cause, int type) {
            stopReaderWatch.run();
            over = true;
            stopRingback();
            main.removeCallbacksAndMessages(null);
            boolean needReminderSnooze = !outgoing && type == CallLog.Calls.INCOMING_TYPE
                    && call != null && call.reminderMode && call.id > 0
                    && (talk == null || (!talk.isReminderConfirmed() && !talk.isReminderSnoozed()));
            if (talk != null) talk.stop();
            setDisconnected(cause);
            if (needReminderSnooze) FakeCallService.planRedial(ctx, call.id);
            destroy();
            if (current == this) current = null;
            // Telecom writes the call log a moment after the call ends; then apply the call's display settings
            main.postDelayed(() -> new Thread(() -> afterLog(type)).start(), 2500);
        }

        /**
         * The system logged this call like any call. Keep or remove the line as the call is set up, show it on the
         * chosen SIM with the caller's name, and show or hide the missed-call notice.
         */
        private void afterLog(int type) {
            boolean found = false;
            try {
                String component = new ComponentName(ctx, FakeConnectionService.class).flattenToString();
                String where = CallLog.Calls.PHONE_ACCOUNT_COMPONENT_NAME + "=? AND " + CallLog.Calls.DATE + ">=?";
                String[] args = {component, String.valueOf(ringAt - 10_000)};
                List<Long> ids = new java.util.ArrayList<>();
                try (Cursor cur = ctx.getContentResolver().query(CallLog.Calls.CONTENT_URI, new String[]{CallLog.Calls._ID}, where, args, null)) {
                    while (cur != null && cur.moveToNext()) ids.add(cur.getLong(0));
                }
                found = !ids.isEmpty();
                for (long id : ids) {
                    Uri u = android.content.ContentUris.withAppendedId(CallLog.Calls.CONTENT_URI, id);
                    if (!call.log) { ctx.getContentResolver().delete(u, null, null); continue; }
                    ContentValues v = new ContentValues();
                    if (!call.name.isEmpty()) v.put(CallLog.Calls.CACHED_NAME, call.name);
                    if (outgoing && !call.number.isEmpty()) v.put(CallLog.Calls.NUMBER, call.number);
                    if (!call.missedNotice || outgoing) { v.put(CallLog.Calls.NEW, 0); v.put(CallLog.Calls.IS_READ, 1); }
                    SimCards.Sim sim = chosenSim();
                    if (sim != null) {
                        v.put(CallLog.Calls.PHONE_ACCOUNT_COMPONENT_NAME, sim.handle.getComponentName().flattenToString());
                        v.put(CallLog.Calls.PHONE_ACCOUNT_ID, sim.handle.getId());
                    }
                    ctx.getContentResolver().update(u, v, null, null);
                }
                if (call.log && call.id > 0 && !ids.isEmpty()) {
                    FakeCalls.Call saved = FakeCalls.call(ctx, call.id);
                    if (saved != null) { saved.logIds.addAll(ids); FakeCalls.put(ctx, saved); }
                }
            } catch (Exception ignored) {}
            if (call.log && !found) FakeCalls.writeLog(ctx, call, type, answeredAt > 0 ? answeredAt : ringAt,
                    answeredAt > 0 ? (System.currentTimeMillis() - 2500 - answeredAt) / 1000 : 0);
            MissedCalls.update(ctx);
            if (type == CallLog.Calls.MISSED_TYPE && call.missedNotice && !call.log)
                main.post(() -> FakeCallService.missedNotice(ctx, call, ringAt));
        }

        private SimCards.Sim chosenSim() {
            List<SimCards.Sim> sims = SimCards.list(ctx);
            if (sims.isEmpty()) return null;
            for (SimCards.Sim s : sims) if (s.slot == call.sim) return s;
            return sims.get(0);
        }
    }
}
