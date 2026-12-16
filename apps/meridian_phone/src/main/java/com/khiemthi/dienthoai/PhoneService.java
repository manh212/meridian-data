package com.khiemthi.dienthoai;

import android.os.Build;
import android.os.OutcomeReceiver;
import android.telecom.Call;
import android.telecom.CallAudioState;
import android.telecom.CallEndpoint;
import android.telecom.CallEndpointException;
import android.telecom.InCallService;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The system binds this once the app is the default phone app: every incoming and outgoing call comes here. */
public class PhoneService extends InCallService {
    private List<CallEndpoint> endpoints = Collections.emptyList();
    private CallEndpoint endpoint;
    private Boolean muted;

    static final class Route {
        final String id, label;
        final Runnable select;

        Route(String id, String label, Runnable select) {
            this.id = id;
            this.label = label;
            this.select = select;
        }
    }

    @Override public void onCallAdded(Call call) { CallManager.added(this, call); }

    @Override public void onCallRemoved(Call call) { CallManager.removed(call); }

    @SuppressWarnings("deprecation")
    @Override public void onCallAudioStateChanged(CallAudioState audioState) { CallManager.notifyChanged(); }

    @Override public void onCallEndpointChanged(CallEndpoint current) {
        endpoint = current;
        CallManager.notifyChanged();
    }

    @Override public void onAvailableCallEndpointsChanged(List<CallEndpoint> available) {
        endpoints = available == null ? Collections.emptyList() : new ArrayList<>(available);
        CallManager.notifyChanged();
    }

    @Override public void onMuteStateChanged(boolean on) {
        muted = on;
        CallManager.notifyChanged();
    }

    @SuppressWarnings("deprecation")
    boolean callMuted() {
        if (muted != null) return muted;
        CallAudioState state = getCallAudioState();
        return state != null && state.isMuted();
    }

    @SuppressWarnings("deprecation")
    boolean speakerOn() {
        if (Build.VERSION.SDK_INT >= 34 && endpoint != null) {
            return endpoint.getEndpointType() == CallEndpoint.TYPE_SPEAKER;
        }
        CallAudioState state = getCallAudioState();
        return state != null && state.getRoute() == CallAudioState.ROUTE_SPEAKER;
    }

    @SuppressWarnings("deprecation")
    boolean isEarpieceRoute() {
        if (Build.VERSION.SDK_INT >= 34 && endpoint != null) {
            return endpoint.getEndpointType() == CallEndpoint.TYPE_EARPIECE;
        }
        CallAudioState state = getCallAudioState();
        return state != null && state.getRoute() == CallAudioState.ROUTE_EARPIECE;
    }

    @SuppressWarnings("deprecation")
    boolean canSelectSpeaker() {
        if (Build.VERSION.SDK_INT >= 34 && !endpoints.isEmpty()) {
            for (CallEndpoint candidate : endpoints) {
                if (candidate.getEndpointType() == CallEndpoint.TYPE_SPEAKER) return true;
            }
            return false;
        }
        CallAudioState state = getCallAudioState();
        return state != null && (state.getSupportedRouteMask() & CallAudioState.ROUTE_SPEAKER) != 0;
    }

    @SuppressWarnings("deprecation")
    void selectSpeaker(boolean on) {
        if (Build.VERSION.SDK_INT >= 34 && !endpoints.isEmpty()) {
            if (on) {
                for (CallEndpoint candidate : endpoints) {
                    if (candidate.getEndpointType() == CallEndpoint.TYPE_SPEAKER) {
                        select(candidate);
                        return;
                    }
                }
                return;
            }
            for (int preferred : new int[]{CallEndpoint.TYPE_BLUETOOTH, CallEndpoint.TYPE_WIRED_HEADSET, CallEndpoint.TYPE_EARPIECE}) {
                for (CallEndpoint candidate : endpoints) {
                    if (candidate.getEndpointType() == preferred) {
                        select(candidate);
                        return;
                    }
                }
            }
            return;
        }
        setAudioRoute(on ? CallAudioState.ROUTE_SPEAKER : CallAudioState.ROUTE_WIRED_OR_EARPIECE);
    }

    @SuppressWarnings("deprecation")
    Route currentRoute() {
        if (Build.VERSION.SDK_INT >= 34 && endpoint != null) return view(endpoint);
        CallAudioState state = getCallAudioState();
        return state == null ? null : legacy(state.getRoute());
    }

    @SuppressWarnings("deprecation")
    List<Route> audioRoutes() {
        List<Route> result = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 34 && !endpoints.isEmpty()) {
            for (CallEndpoint candidate : endpoints) result.add(view(candidate));
        } else {
            CallAudioState state = getCallAudioState();
            if (state != null) {
                for (int route : new int[]{CallAudioState.ROUTE_EARPIECE, CallAudioState.ROUTE_WIRED_HEADSET,
                        CallAudioState.ROUTE_BLUETOOTH, CallAudioState.ROUTE_SPEAKER}) {
                    if ((state.getSupportedRouteMask() & route) != 0) {
                        Route r = legacy(route);
                        if (r != null) result.add(r);
                    }
                }
            }
        }
        return result;
    }

    /** Chuyển vòng sang đầu ra âm thanh tiếp theo (loa thoại, tai nghe, Bluetooth, loa ngoài). */
    String cycleRoute() {
        List<Route> routes = audioRoutes();
        if (routes.size() < 2) return null;
        Route cur = currentRoute();
        int idx = -1;
        if (cur != null) {
            for (int i = 0; i < routes.size(); i++) {
                if (cur.id.equals(routes.get(i).id)) {
                    idx = i;
                    break;
                }
            }
        }
        Route next = routes.get((idx + 1) % routes.size());
        next.select.run();
        return next.label;
    }

    private Route view(CallEndpoint candidate) {
        String name = candidate.getEndpointName() == null ? "" : candidate.getEndpointName().toString();
        String label;
        switch (candidate.getEndpointType()) {
            case CallEndpoint.TYPE_EARPIECE: label = "Loa thoại"; break;
            case CallEndpoint.TYPE_SPEAKER: label = "Loa ngoài"; break;
            case CallEndpoint.TYPE_WIRED_HEADSET: label = "Tai nghe có dây"; break;
            case CallEndpoint.TYPE_BLUETOOTH:
                label = "Bluetooth" + (name.isEmpty() || name.equalsIgnoreCase("Bluetooth") ? "" : " · " + name);
                break;
            default: label = name.isEmpty() ? "Thiết bị âm thanh khác" : name;
        }
        return new Route(candidate.getIdentifier().toString(), label, () -> {
            for (CallEndpoint available : endpoints) {
                if (available.getIdentifier().equals(candidate.getIdentifier())) {
                    select(available);
                    return;
                }
            }
            routeUnavailable();
        });
    }

    private void select(CallEndpoint candidate) {
        requestCallEndpointChange(candidate, getMainExecutor(), new OutcomeReceiver<Void, CallEndpointException>() {
            @Override public void onResult(Void ignored) {}
            @Override public void onError(CallEndpointException error) { routeUnavailable(); }
        });
    }

    @SuppressWarnings("deprecation")
    private Route legacy(int route) {
        String label;
        switch (route) {
            case CallAudioState.ROUTE_EARPIECE: label = "Loa thoại"; break;
            case CallAudioState.ROUTE_SPEAKER: label = "Loa ngoài"; break;
            case CallAudioState.ROUTE_WIRED_HEADSET: label = "Tai nghe có dây"; break;
            case CallAudioState.ROUTE_BLUETOOTH: label = "Tai nghe Bluetooth"; break;
            default: return null;
        }
        return new Route(String.valueOf(route), label, () -> {
            CallAudioState state = getCallAudioState();
            if (state != null && (state.getSupportedRouteMask() & route) != 0) setAudioRoute(route);
            else routeUnavailable();
        });
    }

    private void routeUnavailable() {
        Toast.makeText(this, "Không chuyển được âm thanh sang thiết bị này.", Toast.LENGTH_SHORT).show();
    }

    @Override public void onBringToForeground(boolean showDialpad) { CallManager.showScreen(); }

    @Override public void onDestroy() {
        if (CallManager.service == this) CallManager.service = null;
        super.onDestroy();
    }
}
