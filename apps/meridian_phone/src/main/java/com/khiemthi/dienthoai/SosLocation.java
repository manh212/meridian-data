package com.khiemthi.dienthoai;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.HandlerThread;
import android.telephony.SmsManager;
import android.telephony.SubscriptionManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Your position for SOS messages, and sending them. Call from a background thread: it waits. */
final class SosLocation {
    private SosLocation() {}

    static boolean allowed(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * The best position within `waitMs`: a fresh one from satellites or the network, else the last the phone knew
     * (marked as not fresh, with its time), else null.
     */
    @SuppressWarnings({"MissingPermission", "deprecation"})
    static Sos.Fix fix(Context c, long waitMs) {
        if (!allowed(c)) return remembered(c);
        LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return remembered(c);
        long start = System.currentTimeMillis();
        Location[] best = new Location[1];
        CountDownLatch good = new CountDownLatch(1);
        LocationListener l = new LocationListener() {
            @Override public void onLocationChanged(Location loc) {
                synchronized (best) {
                    if (best[0] == null || loc.getAccuracy() < best[0].getAccuracy()) best[0] = loc;
                    if (loc.hasAccuracy() && loc.getAccuracy() <= 30) good.countDown();
                }
            }
            @Override public void onStatusChanged(String p, int s, Bundle e) {}
            @Override public void onProviderEnabled(String p) {}
            @Override public void onProviderDisabled(String p) {}
        };
        HandlerThread t = new HandlerThread("sos-location");
        t.start();
        try {
            for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                try { if (lm.isProviderEnabled(p)) lm.requestLocationUpdates(p, 1000, 0, l, t.getLooper()); } catch (Exception ignored) {}
            }
            try { good.await(waitMs, TimeUnit.MILLISECONDS); } catch (InterruptedException ignored) {}
        } finally {
            try { lm.removeUpdates(l); } catch (Exception ignored) {}
            t.quitSafely();
        }
        Location loc;
        synchronized (best) { loc = best[0]; }
        if (loc != null) {
            remember(c, loc);
            return new Sos.Fix(loc.getLatitude(), loc.getLongitude(), loc.hasAccuracy() ? loc.getAccuracy() : 0, loc.getTime(), true);
        }
        // nothing new: the most recent position any source has, if recent enough to count as now
        Location last = null;
        for (String p : lm.getAllProviders()) {
            try { Location x = lm.getLastKnownLocation(p); if (x != null && (last == null || x.getTime() > last.getTime())) last = x; } catch (Exception ignored) {}
        }
        if (last != null) {
            remember(c, last);
            boolean fresh = System.currentTimeMillis() - last.getTime() < 2 * 60_000 && last.getTime() >= start - 2 * 60_000;
            return new Sos.Fix(last.getLatitude(), last.getLongitude(), last.hasAccuracy() ? last.getAccuracy() : 0, last.getTime(), fresh);
        }
        return remembered(c);
    }

    private static void remember(Context c, Location l) {
        SharedPreferences p = Sos.state(c);
        if (l.getTime() < p.getLong("time", 0)) return;
        p.edit().putString("lat", String.valueOf(l.getLatitude())).putString("lon", String.valueOf(l.getLongitude()))
                .putFloat("acc", l.hasAccuracy() ? l.getAccuracy() : 0).putLong("time", l.getTime()).apply();
    }

    /** The last position this app saw, kept even when the phone has forgotten it. */
    private static Sos.Fix remembered(Context c) {
        SharedPreferences p = Sos.state(c);
        if (!p.contains("lat")) return null;
        try {
            return new Sos.Fix(Double.parseDouble(p.getString("lat", "0")), Double.parseDouble(p.getString("lon", "0")), p.getFloat("acc", 0), p.getLong("time", 0), false);
        } catch (Exception e) { return null; }
    }

    /** A street address near the position, when there is internet; "" otherwise. */
    @SuppressWarnings("deprecation")
    static String address(Context c, Sos.Fix f) {
        if (f == null || !Geocoder.isPresent()) return "";
        String[] out = {""};
        Thread t = new Thread(() -> {
            try {
                List<Address> a = new Geocoder(c, new Locale("vi", "VN")).getFromLocation(f.lat, f.lon, 1);
                if (a != null && !a.isEmpty()) {
                    Address x = a.get(0);
                    StringBuilder b = new StringBuilder();
                    for (int i = 0; i <= x.getMaxAddressLineIndex(); i++) { if (b.length() > 0) b.append(", "); b.append(x.getAddressLine(i)); }
                    synchronized (out) { out[0] = b.toString(); }
                }
            } catch (Exception ignored) {}
        });
        t.start();
        try { t.join(6000); } catch (InterruptedException ignored) {}
        synchronized (out) { return out[0]; }
    }

    static int battery(Context c) {
        try {
            Intent i = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            int level = i == null ? -1 : i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), scale = i == null ? -1 : i.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            return level < 0 || scale <= 0 ? -1 : level * 100 / scale;
        } catch (Exception e) { return -1; }
    }

    static boolean canSms(Context c) { return c.checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED; }

    /**
     * Sends a text message from the SIM used for messages. Android writes it into the phone's own Messages app,
     * so it shows there like any message you sent.
     */
    @SuppressWarnings("deprecation")
    static boolean sms(Context c, String number, String text) {
        if (!canSms(c) || number == null || number.isEmpty()) return false;
        try {
            SmsManager sm;
            int sub = SubscriptionManager.getDefaultSmsSubscriptionId();
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                SmsManager base = c.getSystemService(SmsManager.class);
                sm = sub != SubscriptionManager.INVALID_SUBSCRIPTION_ID && base != null ? base.createForSubscriptionId(sub) : base;
            } else {
                sm = sub != SubscriptionManager.INVALID_SUBSCRIPTION_ID ? SmsManager.getSmsManagerForSubscriptionId(sub) : SmsManager.getDefault();
            }
            if (sm == null) return false;
            ArrayList<String> parts = sm.divideMessage(text);
            if (parts.size() > 1) sm.sendMultipartTextMessage(number, null, parts, null, null);
            else sm.sendTextMessage(number, null, text, null, null);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Position, address and battery, put into a message by `make`. */
    interface Maker { String make(Sos.Fix fix, String address, int battery, long now); }

    static String compose(Context c, long waitMs, Maker make) {
        Sos.Fix f = fix(c, waitMs);
        String address = f == null ? "" : address(c, f);
        return make.make(f, address, battery(c), System.currentTimeMillis());
    }

}
