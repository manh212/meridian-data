package com.khiemthi.dienthoai;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.ContactsContract;
import android.telecom.Call;
import android.telecom.CallAudioState;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import android.telecom.VideoProfile;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The calls the system hands to this app once it is the default phone app.
 * Everything here runs on the main thread.
 */
final class CallManager {
    private CallManager() {}

    interface Listener { void onCallsChanged(); }

    static PhoneService service;
    private static Context app;
    private static final List<Call> calls = new ArrayList<>();
    private static final Map<Call, Long> connectedAt = new HashMap<>();
    private static final Map<Call, String> names = new HashMap<>();
    private static final Set<Call> incoming = new HashSet<>();
    private static final Set<String> speakerDone = new HashSet<>();
    private static final List<Listener> listeners = new ArrayList<>();
    private static final PhoneHost.Repeater announcer = new PhoneHost.Repeater();
    private static ShakeDetector shake;
    private static Call speakerOwner;
    private static final android.content.SharedPreferences.OnSharedPreferenceChangeListener recorderRoute =
            (prefs, key) -> {
                if (!"recording_speaker_request".equals(key) || service == null) return;
                String token = prefs.getString(key, "");
                Call call = active();
                if (token.isEmpty()) {
                    if (speakerOwner != null && speakerOwner == call && speakerOn()) setSpeaker(false);
                    speakerOwner = null;
                    return;
                }
                prefs.edit().putString("recording_speaker_handled", token).apply();
                if (call == null || isFake(call) || calls.size() != 1
                        || !service.isEarpieceRoute()
                        || !service.canSelectSpeaker()
                        || prefs.getInt("auto_call_speaker", 0) != 1) return;
                setSpeaker(true);
                speakerOwner = call;
            };
    static boolean screenResumed;
    static long screenPausedAt;

    private static final Call.Callback callback = new Call.Callback() {
        @Override public void onStateChanged(Call call, int state) { stateChanged(call, state); }
        @Override public void onDetailsChanged(Call call, Call.Details details) { notifyChanged(); }
    };

    // ---------- events from PhoneService ----------

    static void added(PhoneService s, Call call) {
        service = s;
        app = s.getApplicationContext();
        boolean fake = isFake(call);
        if (!fake && refuse(call)) return;
        if (!fake && !Forwarding.isCode(number(call))) FakeCallService.yieldToRealCall();
        boolean alreadyInCall = currentInCall() != null;
        if (calls.isEmpty()) app.getSharedPreferences("recorder", 0)
                .registerOnSharedPreferenceChangeListener(recorderRoute);
        calls.add(call);
        call.registerCallback(callback);
        if (state(call) == Call.STATE_RINGING || (Build.VERSION.SDK_INT >= 29 && call.getDetails().getCallDirection() == Call.Details.DIRECTION_INCOMING)) incoming.add(call);
        autoSpeaker(call);
        if (state(call) == Call.STATE_ACTIVE) connectedAt.put(call, System.currentTimeMillis());
        if (state(call) == Call.STATE_RINGING) {
            wakeScreen();
            if (alreadyInCall) {
                vibrate(new long[]{0, 140, 100, 140});
                PhoneHost.speakDirect(app,
                        "Có cuộc gọi chờ từ " + title(app, call)
                                + ". Chọn giữ máy này và nghe, cúp máy này và nghe, hoặc từ chối người mới.",
                        true);
            } else {
                startAnnounce(call);
                ContactAlerts.startIncoming(app, number(call), mayMakeSound(app, call));
            }
        }
        startWatchers();
        if (app != null) CallNotifications.update(app);
        if (!Forwarding.isCode(number(call))) showScreen();
        notifyChanged();
    }

    /**
     * Blocked or filtered numbers: an incoming call is refused without ringing (when the call screening
     * service did not already stop it), and a call out to a blocked number is ended at once.
     */
    private static boolean refuse(Call call) {
        String number = number(call);
        boolean incoming = state(call) == Call.STATE_RINGING
                || (Build.VERSION.SDK_INT >= 29 && call.getDetails().getCallDirection() == Call.Details.DIRECTION_INCOMING);
        try {
            if (incoming) {
                boolean hidden = number.isEmpty();
                if (Build.VERSION.SDK_INT >= 30) {
                    int p = call.getDetails().getHandlePresentation();
                    if (p == TelecomManager.PRESENTATION_RESTRICTED || p == TelecomManager.PRESENTATION_UNKNOWN) hidden = true;
                }
                String reason = BlockList.reason(app, number, hidden);
                if (reason == null) return false;
                call.reject(false, null);
                noteBlocked(app, number, reason);
                return true;
            }
            if (!number.isEmpty() && BlockList.isBlocked(app, number)) {
                call.disconnect();
                PhoneHost.speakDirect(app, "Số " + PhoneNumbers.spoken(number) + " đang bị chặn, không gọi đi được", true);
                return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    static void noteBlocked(Context c, String number, String reason) {
        Context ctx = c.getApplicationContext();
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> MissedCalls.blocked(ctx, BlockList.describe(number, reason)));
    }

    static void removed(Call call) {
        call.unregisterCallback(callback);
        if (!calls.contains(call)) return;   // refused (blocked) call
        if (incoming.contains(call) && !connectedAt.containsKey(call) && app != null && !isFake(call)) {
            Context ctx = app;
            // the call log is written a moment after the call ends
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> new Thread(() -> MissedCalls.update(ctx)).start(), 2500);
            // a relative of the SOS list who keeps calling gets your position
            SosService.missedCall(ctx, number(call));
        }
        boolean fake = isFake(call);
        String endedNumber = number(call);
        String endedName = app != null ? name(app, call) : "";
        Long connAt = connectedAt.remove(call);
        boolean wasConnected = connAt != null;
        long durationSec = wasConnected ? Math.max(0L, (System.currentTimeMillis() - connAt) / 1000L) : 0L;
        stopTimer(call);
        calls.remove(call);
        names.remove(call);
        incoming.remove(call);
        if (speakerOwner == call) speakerOwner = null;
        if (calls.isEmpty()) {
            speakerDone.clear();
            app.getSharedPreferences("recorder", 0).unregisterOnSharedPreferenceChangeListener(recorderRoute);
        }
        if (calls.isEmpty()) MeridianRecorderBridge.stopIfStarted(app);
        if (wasConnected && app != null && Prefs.bool(app, Prefs.VIBRATE_END)) vibrate(new long[]{0, 120, 120, 120});
        if (ringing() == null) stopAnnounce();
        if (calls.isEmpty()) {
            stopWatchers();
            if (!fake && app != null && !endedNumber.isEmpty() && !Forwarding.isCode(endedNumber)
                    && Prefs.bool(app, Prefs.AFTER_CALL)) {
                AfterCall.onCallEnded(app, endedNumber, endedName, wasConnected, durationSec);
            }
        }
        notifyChanged();
    }

    private static void stateChanged(Call call, int state) {
        if (state == Call.STATE_ACTIVE && !connectedAt.containsKey(call)) {
            connectedAt.put(call, System.currentTimeMillis());
            startTimer(call);
            if (Prefs.bool(app, Prefs.VIBRATE_CONNECT)) vibrate(new long[]{0, 250});
        }
        autoSpeaker(call);
        if (ringing() == null) stopAnnounce();
        notifyChanged();
    }

    static void notifyChanged() {
        if (app != null) CallNotifications.update(app);
        for (Listener l : new ArrayList<>(listeners)) l.onCallsChanged();
    }

    /** notifyChanged from any thread. */
    static void postChanged() { new android.os.Handler(android.os.Looper.getMainLooper()).post(CallManager::notifyChanged); }

    static void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }
    static void removeListener(Listener l) { listeners.remove(l); }

    static void clearNameCache() { names.clear(); }

    // ---------- what is going on ----------

    @SuppressWarnings("deprecation")
    static int state(Call call) {
        if (Build.VERSION.SDK_INT >= 31) return call.getDetails().getState();
        return call.getState();
    }

    static boolean hasCalls() { return !calls.isEmpty(); }

    static List<Call> all() { return new ArrayList<>(calls); }

    /** A call of Trợ lý gọi, coming through the app's own calling account. */
    static boolean isFake(Call c) {
        if (c == null || app == null) return false;
        return FakeConnectionService.isOurs(app, c.getDetails().getAccountHandle());
    }

    /** The network shown under the number: the fake call's own choice, or guessed from the number. */
    static String network(Call c) {
        if (isFake(c)) {
            Bundle e = c.getDetails().getExtras();
            return e == null ? "" : e.getString(FakeConnectionService.EXTRA_NETWORK, "");
        }
        return PhoneNumbers.origin(number(c));
    }

    static Call ringing() {
        for (Call c : calls) if (state(c) == Call.STATE_RINGING) return c;
        return null;
    }

    /** Cuộc gọi đang nói chuyện hoặc đang giữ máy (khác cuộc gọi đang đổ chuông). */
    static Call currentInCall() {
        Call a = active();
        if (a != null) return a;
        return held();
    }

    /** Cuộc gọi chờ: có người thứ 2 gọi đến khi đang có cuộc gọi đang hoạt động hoặc đang giữ máy. */
    static Call waiting() {
        Call r = ringing();
        if (r == null) return null;
        return currentInCall() != null ? r : null;
    }

    /** The call the screen is about: a ringing call first, then the one in conversation. */
    static Call primary() {
        Call r = ringing();
        if (r != null) return r;
        int[] order = {Call.STATE_ACTIVE, Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_SELECT_PHONE_ACCOUNT, Call.STATE_HOLDING, Call.STATE_DISCONNECTING};
        for (int st : order) for (int i = calls.size() - 1; i >= 0; i--) {
            Call c = calls.get(i);
            if (state(c) == st && c.getParent() == null) return c;
        }
        return calls.isEmpty() ? null : calls.get(calls.size() - 1);
    }

    static long connectedAt(Call c) { Long t = connectedAt.get(c); return t == null ? 0 : t; }

    static String number(Call c) {
        Uri handle = c.getDetails().getHandle();
        return handle == null || handle.getSchemeSpecificPart() == null ? "" : handle.getSchemeSpecificPart();
    }

    /** Contact name or quick caller note, or "" when unknown. */
    static String name(Context ctx, Call c) {
        String cached = names.get(c);
        if (cached != null) return cached;
        String n = "";
        if (isFake(c) && c.getDetails().getCallerDisplayName() != null) n = c.getDetails().getCallerDisplayName().trim();
        if (n.isEmpty()) n = lookupName(ctx, number(c));
        if (n.isEmpty() && !isFake(c)) n = CallerNotes.get(ctx, number(c));
        if (n.isEmpty() && c.getDetails().getCallerDisplayName() != null) n = c.getDetails().getCallerDisplayName().trim();
        names.put(c, n);
        return n;
    }

    static String lookupName(Context ctx, String number) {
        if (number == null || number.isEmpty()) return "";
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return "";
        Uri uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number));
        try (Cursor cur = ctx.getContentResolver().query(uri, new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME}, null, null, null)) {
            if (cur != null && cur.moveToFirst() && cur.getString(0) != null) return cur.getString(0).trim();
        } catch (Exception ignored) {
        }
        return "";
    }

    /** Name, or the grouped number, or "Số ẩn". */
    static boolean isGroup(Call c) { return c.getDetails().hasProperty(Call.Details.PROPERTY_CONFERENCE); }

    static String title(Context ctx, Call c) {
        if (isGroup(c)) {
            StringBuilder t = new StringBuilder("Cuộc gọi nhóm");
            List<Call> kids = c.getChildren();
            if (!kids.isEmpty()) {
                t.append(" ").append(kids.size() + 1).append(" người: ");
                for (int i = 0; i < kids.size(); i++) t.append(i > 0 ? ", " : "").append(memberTitle(ctx, kids.get(i)));
            }
            return t.toString();
        }
        return memberTitle(ctx, c);
    }

    private static String memberTitle(Context ctx, Call c) {
        String name = name(ctx, c);
        if (!name.isEmpty()) return name;
        String n = number(c);
        return n.isEmpty() ? "Số ẩn" : PhoneNumbers.pretty(n);
    }

    /** "SIM 1 Viettel" for the SIM this call goes through, or "" when unknown. */
    static String simName(Context ctx, Call c) {
        if (isFake(c)) return FakeConnectionService.simName(ctx, c.getDetails().getExtras());
        List<SimCards.Sim> sims = SimCards.list(ctx);
        SimCards.Sim sim = SimCards.forHandle(ctx, c.getDetails().getAccountHandle());
        return sim == null ? "" : sim.name(sims.size() >= 2);
    }

    // ---------- actions ----------

    static void answer(Call c) { if (c != null) { stopAnnounce(); c.answer(VideoProfile.STATE_AUDIO_ONLY); } }

    static void reject(Call c) { if (c != null) { stopAnnounce(); c.reject(false, null); } }

    static void holdAndAnswerWaiting() {
        Call w = waiting();
        if (w == null) return;
        stopAnnounce();
        Call cur = active();
        if (cur != null) {
            try { cur.hold(); } catch (Throwable ignored) {}
        }
        w.answer(VideoProfile.STATE_AUDIO_ONLY);
    }

    static void endCurrentAndAnswerWaiting() {
        Call w = waiting();
        if (w == null) return;
        stopAnnounce();
        Call cur = currentInCall();
        if (cur != null) {
            try { cur.disconnect(); } catch (Throwable ignored) {}
            handler.postDelayed(() -> {
                if (calls.contains(w) && state(w) == Call.STATE_RINGING) {
                    w.answer(VideoProfile.STATE_AUDIO_ONLY);
                }
            }, 250L);
        } else {
            w.answer(VideoProfile.STATE_AUDIO_ONLY);
        }
    }

    static void rejectWaiting() {
        Call w = waiting();
        if (w != null) reject(w);
    }

    static void end(Call c) {
        if (c == null) return;
        if (state(c) == Call.STATE_RINGING) reject(c);
        else c.disconnect();
    }

    static boolean speakerOn() {
        return service != null && service.speakerOn();
    }

    static void setSpeaker(boolean on) {
        speakerOwner = null;
        if (service != null) service.selectSpeaker(on);
    }

    static String cycleAudioRoute() {
        speakerOwner = null;
        return service == null ? null : service.cycleRoute();
    }

    static boolean muted() {
        return service != null && service.callMuted();
    }

    static void setMuted(boolean on) { if (service != null) service.setMuted(on); }

    /** Stops the ring for this call without answering. */
    static void silence() {
        stopAnnounce();
        try {
            TelecomManager t = (TelecomManager) app.getSystemService(Context.TELECOM_SERVICE);
            if (t != null) t.silenceRinger();
        } catch (Exception ignored) {
            // only the default phone app may silence the ringer
        }
    }

    // ---------- reading the caller's name aloud ----------

    static String announcement(Context ctx, Call c) {
        String name = name(ctx, c), number = number(c);
        StringBuilder who = new StringBuilder();
        if (!name.isEmpty()) who.append(name);
        else if (number.isEmpty()) who.append("Số ẩn");
        else {
            who.append("số ").append(PhoneNumbers.spoken(number));
            String origin = network(c);
            if (!origin.isEmpty()) who.append(", ").append(origin);
        }
        StringBuilder text = new StringBuilder(Prefs.announceText(Prefs.text(ctx, Prefs.ANNOUNCE_TEXT), who.toString()));
        if (text.length() > 0) text.setCharAt(0, Character.toUpperCase(text.charAt(0)));
        if (SimCards.list(ctx).size() >= 2) {
            String sim = simName(ctx, c);
            if (!sim.isEmpty()) text.append(", vào ").append(sim);
        }
        return text.toString();
    }

    /** The phone is set to ring out loud and Do Not Disturb lets this call through. */
    static boolean mayMakeSound(Context ctx, Call c) {
        android.media.AudioManager am = (android.media.AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am != null && am.getRingerMode() != android.media.AudioManager.RINGER_MODE_NORMAL) return false;
        android.app.NotificationManager nm = (android.app.NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || nm.getCurrentInterruptionFilter() == android.app.NotificationManager.INTERRUPTION_FILTER_ALL) return true;
        if (Build.VERSION.SDK_INT >= 33) {
            Uri handle = c.getDetails().getHandle();
            try { return handle != null && nm.matchesCallFilter(handle); } catch (Exception e) { return false; }
        }
        return false;   // Do Not Disturb is on: stay quiet
    }

    private static void startAnnounce(Call c) {
        if (!Prefs.bool(app, Prefs.ANNOUNCE) || !mayMakeSound(app, c)) return;
        stopAnnounce();
        int repeats = Prefs.integer(app, Prefs.ANNOUNCE_REPEAT);
        announcer.start(app, announcement(app, c), repeats <= 0 ? 30 : repeats);
    }

    static void stopAnnounce() {
        announcer.stop();
        ContactAlerts.stopIncoming();
    }

    // ---------- shake ----------

    private static void startWatchers() {
        if (shake == null && Prefs.bool(app, Prefs.SHAKE)) {
            shake = new ShakeDetector(Prefs.integer(app, Prefs.SHAKE_STRENGTH), CallManager::onShake);
            shake.start(app);
        }
    }

    private static void stopWatchers() {
        if (shake != null) shake.stop();
        shake = null;
    }

    private static void onShake() {
        Call r = ringing();
        if (r != null) {
            int a = Prefs.integer(app, Prefs.SHAKE_RINGING);
            if (a == 1) { vibrate(new long[]{0, 60}); answer(r); }
            else if (a == 2) { vibrate(new long[]{0, 60}); reject(r); }
            return;
        }
        Call p = primary();
        if (p == null) return;
        int a = Prefs.integer(app, Prefs.SHAKE_IN_CALL);
        if (a == 1) { vibrate(new long[]{0, 60}); end(p); }
        else if (a == 2) { vibrate(new long[]{0, 60}); setSpeaker(!speakerOn()); }
    }

    // ---------- helpers ----------

    /** Sáng màn hình khi có cuộc gọi đến lúc màn hình đang tắt (màn hình khóa vẫn giữ nguyên). */
    @SuppressWarnings("deprecation")
    static void wakeScreen() {
        if (app == null) return;
        try {
            android.os.PowerManager pm = (android.os.PowerManager) app.getSystemService(Context.POWER_SERVICE);
            if (pm == null || pm.isInteractive()) return;
            android.os.PowerManager.WakeLock w = pm.newWakeLock(android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                    | android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP | android.os.PowerManager.ON_AFTER_RELEASE, "dienthoai:incoming");
            w.acquire(15000);
        } catch (Exception ignored) {}
    }

    static void showScreen() {
        if (app == null) return;
        try {
            app.startActivity(new Intent(app, CallActivity.class).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP
                            | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_NO_USER_ACTION));
        } catch (Exception ignored) {
            // the full-screen notification still opens it
        }
    }

    /** Loudspeaker on by itself: outgoing calls from the moment they ring, incoming calls once answered. */
    private static void autoSpeaker(Call c) {
        int st = state(c);
        boolean in = incoming.contains(c);
        boolean want = in ? st == Call.STATE_ACTIVE && Prefs.bool(app, Prefs.SPEAKER_IN)
                : (st == Call.STATE_DIALING || st == Call.STATE_ACTIVE) && Prefs.bool(app, Prefs.SPEAKER_OUT);
        // asked again when the call connects: some phones reset the sound route at that moment
        if (want && speakerDone.add(System.identityHashCode(c) + ":" + st)) setSpeaker(true);
    }

    // ---------- hẹn giờ tắt cuộc gọi ----------

    private static final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private static final Map<Call, Runnable[]> timers = new HashMap<>();
    static final Map<Call, Long> endsAt = new HashMap<>();

    private static void startTimer(Call c) {
        if (c.getParent() != null) return;
        int minutes = CallTimer.minutesFor(app, number(c));
        if (minutes <= 0) return;
        Runnable warn = () -> warnTone();
        Runnable end = () -> { if (calls.contains(c)) end(c); };
        long ms = minutes * 60_000L;
        if (minutes > 1) handler.postDelayed(warn, ms - 60_000L);
        handler.postDelayed(end, ms);
        timers.put(c, new Runnable[]{warn, end});
        endsAt.put(c, System.currentTimeMillis() + ms);
    }

    private static void stopTimer(Call c) {
        Runnable[] r = timers.remove(c);
        endsAt.remove(c);
        if (r != null) for (Runnable x : r) handler.removeCallbacks(x);
    }

    /** Three beeps in the earpiece (only you hear them) and a vibration: one minute left. */
    private static void warnTone() {
        vibrate(new long[]{0, 200, 150, 200});
        try {
            android.media.ToneGenerator t = new android.media.ToneGenerator(android.media.AudioManager.STREAM_VOICE_CALL, 90);
            t.startTone(android.media.ToneGenerator.TONE_PROP_BEEP2, 1500);
            handler.postDelayed(t::release, 2000);
        } catch (RuntimeException ignored) {
        }
        for (Listener l : new ArrayList<>(listeners)) if (l instanceof CallActivity) ((CallActivity) l).say("Còn một phút, cuộc gọi sẽ tự kết thúc");
    }

    // ---------- thêm người vào cuộc gọi, gọi nhóm ----------

    static Call active() {
        for (Call c : calls) if (state(c) == Call.STATE_ACTIVE && c.getParent() == null) return c;
        return null;
    }

    static Call held() {
        for (Call c : calls) if (state(c) == Call.STATE_HOLDING && c.getParent() == null) return c;
        return null;
    }

    /** Calls another number on the same SIM; the system puts the current call on hold. */
    static void addCall(Context ctx, String number) {
        Call current = primary();
        SimCards.Sim sim = current == null ? null : SimCards.forHandle(ctx, current.getDetails().getAccountHandle());
        SimCards.call(ctx, number, sim);
    }

    static boolean canMerge() {
        Call a = active(), h = held();
        if (a == null || h == null) return false;
        return a.getConferenceableCalls().contains(h) || a.getDetails().can(Call.Details.CAPABILITY_MERGE_CONFERENCE)
                || h.getDetails().can(Call.Details.CAPABILITY_MERGE_CONFERENCE);
    }

    /** Joins the call on hold with the current one into a group call (the network must allow it). */
    static boolean merge() {
        Call a = active(), h = held();
        if (a == null || h == null) return false;
        if (a.getConferenceableCalls().contains(h)) a.conference(h);
        else if (a.getDetails().can(Call.Details.CAPABILITY_MERGE_CONFERENCE)) a.mergeConference();
        else if (h.getDetails().can(Call.Details.CAPABILITY_MERGE_CONFERENCE)) h.mergeConference();
        else a.conference(h);
        return true;
    }

    /** Talks to the person on hold, holding the other one. */
    static void swap() {
        Call a = active(), h = held();
        if (a != null && a.getDetails().can(Call.Details.CAPABILITY_SWAP_CONFERENCE)) { a.swapConference(); return; }
        if (h != null) h.unhold();
    }

    // ---------- choosing the SIM when the phone is set to ask every time ----------

    /** SIMs the system offers for a call waiting in "chọn SIM" state. */
    @SuppressWarnings("deprecation")
    static List<PhoneAccountHandle> accountChoices(Context ctx, Call c) {
        List<PhoneAccountHandle> out = new ArrayList<>();
        for (Bundle b : new Bundle[]{c.getDetails().getIntentExtras(), c.getDetails().getExtras()}) {
            if (b == null || !out.isEmpty()) continue;
            try {
                ArrayList<PhoneAccountHandle> list = b.getParcelableArrayList(Call.AVAILABLE_PHONE_ACCOUNTS);
                if (list != null) out.addAll(list);
            } catch (Exception ignored) {
            }
        }
        if (out.isEmpty()) for (SimCards.Sim s : SimCards.list(ctx)) out.add(s.handle);
        return out;
    }

    static void chooseAccount(Call c, PhoneAccountHandle h) { if (c != null && h != null) c.phoneAccountSelected(h, false); }

    @SuppressWarnings("deprecation")
    static void vibrate(long[] pattern) { vibrate(app, pattern); }

    @SuppressWarnings("deprecation")
    static void vibrate(Context ctx, long[] pattern) {
        if (ctx == null || pattern == null || pattern.length == 0) return;
        if (pattern.length <= 2) {
            long ms = pattern.length == 2 ? pattern[1] : pattern[0];
            if (ms > 0 && PhoneHost.vibrate(ctx, ms, 180)) return;
        }
        Vibrator v = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
        if (v == null || !v.hasVibrator()) return;
        if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(pattern, -1));
        else v.vibrate(pattern, -1);
    }
}
