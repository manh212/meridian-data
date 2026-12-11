package com.khiemthi.dienthoai;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.telecom.PhoneAccount;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The SIM cards that can make calls, with their network names, and placing a call on a chosen SIM. */
final class SimCards {
    private SimCards() {}

    static final class Sim {
        final int slot;              // 0 = SIM 1, 1 = SIM 2
        final String carrier;        // "Viettel", "Vinaphone"...
        final PhoneAccountHandle handle;
        Sim(int slot, String carrier, PhoneAccountHandle handle) { this.slot = slot; this.carrier = carrier; this.handle = handle; }
        /** "SIM 1 Viettel" when the phone has several SIMs, "SIM Viettel" otherwise. */
        String name(boolean several) {
            String network = carrier == null || carrier.trim().isEmpty() ? "" : " " + carrier.trim();
            return several ? "SIM " + (slot + 1) + network : "SIM" + network;
        }
        String label(boolean several) { return "Gọi " + name(several); }
    }

    static boolean allowed(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED;
    }

    @SuppressLint("MissingPermission")
    static List<Sim> list(Context c) {
        List<Sim> out = new ArrayList<>();
        if (!allowed(c)) return out;
        try {
            TelecomManager telecom = (TelecomManager) c.getSystemService(Context.TELECOM_SERVICE);
            SubscriptionManager subs = (SubscriptionManager) c.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE);
            TelephonyManager phone = (TelephonyManager) c.getSystemService(Context.TELEPHONY_SERVICE);
            List<SubscriptionInfo> infos = subs == null ? null : subs.getActiveSubscriptionInfoList();
            if (infos == null) infos = new ArrayList<>();
            List<PhoneAccountHandle> handles = telecom == null ? new ArrayList<>() : telecom.getCallCapablePhoneAccounts();
            handles = new ArrayList<>(handles);
            for (int k = handles.size() - 1; k >= 0; k--) if (FakeConnectionService.isOurs(c, handles.get(k))) handles.remove(k);   // Trợ lý gọi is not a SIM
            for (int i = 0; i < handles.size(); i++) {
                PhoneAccountHandle h = handles.get(i);
                SubscriptionInfo info = null;
                if (Build.VERSION.SDK_INT >= 30 && phone != null) {
                    int id = phone.getSubscriptionId(h);
                    for (SubscriptionInfo s : infos) if (s.getSubscriptionId() == id) info = s;
                }
                if (info == null) {
                    for (SubscriptionInfo s : infos) {
                        if (h.getId().equals(String.valueOf(s.getSubscriptionId())) || h.getId().equals(s.getIccId())) info = s;
                    }
                }
                if (info == null && i < infos.size()) info = sorted(infos).get(i);
                int slot = info != null ? info.getSimSlotIndex() : i;
                String carrier = info != null && info.getCarrierName() != null ? info.getCarrierName().toString() : "";
                if (carrier.trim().isEmpty() && telecom != null) {
                    PhoneAccount account = telecom.getPhoneAccount(h);
                    if (account != null && account.getLabel() != null) carrier = account.getLabel().toString();
                }
                out.add(new Sim(Math.max(0, slot), carrier, h));
            }
            out.sort((a, b) -> Integer.compare(a.slot, b.slot));
        } catch (Throwable ignored) {
            // some phones refuse the SIM list; calls still go through the phone's own SIM choice
        }
        return out;
    }

    /** The SIM a call is going through, or null when unknown. */
    static Sim forHandle(Context c, PhoneAccountHandle handle) {
        if (handle == null) return null;
        for (Sim s : list(c)) if (handle.equals(s.handle)) return s;
        return null;
    }

    private static List<SubscriptionInfo> sorted(List<SubscriptionInfo> infos) {
        List<SubscriptionInfo> copy = new ArrayList<>(infos);
        Collections.sort(copy, (a, b) -> Integer.compare(a.getSimSlotIndex(), b.getSimSlotIndex()));
        return copy;
    }

    /** Places the call on the given SIM (null = let the phone choose). */
    @SuppressLint("MissingPermission")
    static final String[] DEFAULT_NAMES = {"Luôn hỏi", "SIM 1", "SIM 2"};

    /**
     * The SIM to call with without asking: the only SIM, or the SIM chosen in Cài đặt cuộc gọi.
     * null when the person must choose (two SIMs and "Luôn hỏi"), or when there is no SIM at all (check sims.isEmpty()).
     */
    static Sim fixed(Context c, List<Sim> sims) {
        if (sims.isEmpty()) return null;
        if (sims.size() == 1) return sims.get(0);
        int choice = Prefs.integer(c, Prefs.DEFAULT_SIM);
        if (choice <= 0) return null;
        for (Sim s : sims) if (s.slot == choice - 1) return s;
        return sims.size() >= choice ? sims.get(choice - 1) : null;
    }

    @SuppressWarnings("deprecation")
    private static boolean emergency(Context c, String number) {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                android.telephony.TelephonyManager tm = (android.telephony.TelephonyManager) c.getSystemService(Context.TELEPHONY_SERVICE);
                if (tm != null) return tm.isEmergencyNumber(number);
            }
            return android.telephony.PhoneNumberUtils.isEmergencyNumber(number);
        } catch (Exception e) {
            return true;   // when in doubt, a real call
        }
    }

    /** A real call, even to a number set up in Trợ lý gọi (SOS khẩn cấp). */
    static void callReal(Context c, String number, Sim sim) { call(c, number, sim, false); }

    static void call(Context c, String number, Sim sim) { call(c, number, sim, true); }

    private static void call(Context c, String number, Sim sim, boolean fakeAllowed) {
        if (BlockList.isBlocked(c, number)) {
            PhoneHost.speakDirect(c, "Số " + PhoneNumbers.spoken(number) + " đang bị chặn, không gọi đi được", true);
            return;
        }
        // a number you set up in Trợ lý gọi: the fake caller answers instead of a real call
        FakeCalls.Call fake = !fakeAllowed || emergency(c, number) ? null : FakeCalls.answering(c, number);
        if (fake != null && FakeConnectionService.callOut(c, fake)) return;
        Uri uri = Uri.fromParts("tel", number, null);
        TelecomManager telecom = (TelecomManager) c.getSystemService(Context.TELECOM_SERVICE);
        if (telecom != null && c.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
            Bundle extras = new Bundle();
            if (sim != null) extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, sim.handle);
            try {
                telecom.placeCall(uri, extras);
                return;
            } catch (SecurityException ignored) {
                // fall through to the call intent below
            }
        }
        Intent intent = new Intent(Intent.ACTION_CALL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (sim != null) {
            intent.putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, sim.handle);
            // extras read by some phone makers' own dialers to pick the SIM slot
            intent.putExtra("com.android.phone.extra.slot", sim.slot);
            intent.putExtra("simSlot", sim.slot);
            intent.putExtra("slot", sim.slot);
        }
        c.startActivity(intent);
    }
}
