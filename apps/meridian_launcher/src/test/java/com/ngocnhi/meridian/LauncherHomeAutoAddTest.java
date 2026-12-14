package com.ngocnhi.meridian;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class LauncherHomeAutoAddTest {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Home auto-add failed");
    }

    private static LauncherHomeAutoAdd empty() {
        return new LauncherHomeAutoAdd(Collections.emptySet(), Collections.emptySet());
    }

    private static List<String> reconcile(LauncherHomeAutoAdd state, boolean first, long since,
                                           boolean on, boolean locked, long timestamp, String... names) {
        Set<String> installed = new HashSet<>(Arrays.asList(names));
        Map<String,String> visible = new LinkedHashMap<>();
        for (String name : names) {
            if (!"hidden".equals(name)) visible.putIfAbsent(name, name + "/Main");
        }
        return state.plan(visible, installed, new HashSet<>(Arrays.asList("dock", "folder")),
                first, since, on, locked, pkg -> timestamp);
    }

    public static void main(String[] args) {
        check(LauncherHomeAutoAdd.fresh(false,false,false,false));
        check(!LauncherHomeAutoAdd.fresh(true,false,false,false));
        check(!LauncherHomeAutoAdd.fresh(false,true,false,false));
        check(!LauncherHomeAutoAdd.fresh(false,false,true,false));
        check(!LauncherHomeAutoAdd.fresh(false,false,false,true));
        LauncherHomeAutoAdd state = empty();
        check(reconcile(state,true,0,true,false,1,"B","dock","B","A","folder","hidden")
                .equals(Arrays.asList("B/Main","A/Main")));
        // Restarts, user-removed icons and package replacement must not restore an icon.
        state = new LauncherHomeAutoAdd(state.seen, state.pending);
        state.packageEvent("A",true,true,true);
        check(reconcile(state,false,10,true,false,11,"B","A","dock","folder","hidden").isEmpty());
        state = empty();
        check(reconcile(state,false,0,true,false,99,"old").isEmpty());
        check(reconcile(state,false,10,true,false,8,"old","oldAlias").isEmpty());
        check(reconcile(state,false,10,true,false,-1,"missed").isEmpty());
        check(reconcile(state,false,10,true,false,11,"missed").equals(Collections.singletonList("missed/Main")));
        state.packageEvent("new",true,false,true);
        check(reconcile(state,false,10,true,true,11,"new").isEmpty());
        state = new LauncherHomeAutoAdd(state.seen, state.pending);
        check(reconcile(state,false,10,true,false,-1,"new").equals(Collections.singletonList("new/Main")));
        state.packageEvent("new",true,false,true);
        check(reconcile(state,false,10,true,false,11,"new").isEmpty());
        state.packageEvent("new",false,false,true);
        state.packageEvent("new",true,false,true);
        check(reconcile(state,false,10,true,false,-1,"new").size()==1);
        state = empty();
        check(reconcile(state,true,0,false,false,1,"before").isEmpty());
        state.packageEvent("during",true,false,false);
        check(reconcile(state,false,20,true,false,18,"before","during","missedOff").isEmpty());
        check(reconcile(state,false,20,true,false,21,"after").size()==1);
        state.packageEvent("queued",true,false,true);
        check(reconcile(state,false,20,false,true,22,"queued").isEmpty());
        check(reconcile(state,false,30,true,false,22,"queued").isEmpty());
        System.out.println("Native Home auto-add: initial setup, migration, updates, lock, OFF and missed installs passed");
    }
}
