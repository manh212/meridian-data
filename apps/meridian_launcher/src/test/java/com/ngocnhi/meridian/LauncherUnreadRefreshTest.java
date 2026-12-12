package com.ngocnhi.meridian;

public final class LauncherUnreadRefreshTest {
    public static void main(String[] args) {
        restoreAtFirstReadyFrame();
        refreshDuringRequest();
        refreshBeforeDebounceRuns();
        returnWhileRequestIsPending();
        timeoutRejectsLateResponse();
        failedRequestRetriesPromptly();
        correctFocusedUnreadCount();
        coalesceUnreadCorrections();
        cancelAfterFocusOrScreenChanges();
        respectReturnWindow();
        System.out.println("Launcher unread refresh regression checks passed: 10 scenarios");
    }

    private static void restoreAtFirstReadyFrame() {
        equal(LauncherRuntimeRefresh.RESTORE, LauncherRuntimeRefresh.restoreDecision(true, true, false, 0, 0), "ready");
        equal(LauncherRuntimeRefresh.WAIT, LauncherRuntimeRefresh.restoreDecision(true, false, false, 0, 4), "layout");
        equal(LauncherRuntimeRefresh.RESTORE, LauncherRuntimeRefresh.restoreDecision(true, true, false, 1, 16), "next frame");
        equal(LauncherRuntimeRefresh.SKIP, LauncherRuntimeRefresh.restoreDecision(true, true, true, 1, 16), "already focused");
        equal(LauncherRuntimeRefresh.SKIP, LauncherRuntimeRefresh.restoreDecision(false, true, false, 1, 16), "background");
        equal(LauncherRuntimeRefresh.SKIP, LauncherRuntimeRefresh.restoreDecision(true, false, false, 8, 125), "bounded");
        equal(LauncherRuntimeRefresh.SKIP, LauncherRuntimeRefresh.restoreDecision(true, true, false, 1, 181), "too late");
    }

    private static void refreshDuringRequest() {
        LauncherRuntimeRefresh refresh = new LauncherRuntimeRefresh();
        int beforeReading = refresh.begin();
        refresh.request();
        equal(0, refresh.begin(), "A notification change must not start a parallel request");
        check(refresh.hasQueuedRefresh(), "Do not apply the snapshot taken before reading a message");
        equal(100, refresh.complete(beforeReading, true), "Fetch the two remaining messages promptly");
        int afterReading = refresh.begin();
        check(afterReading != beforeReading && !refresh.hasQueuedRefresh(), "The next snapshot must be fresh");
        equal(5000, refresh.complete(afterReading, true), "Resume normal polling after catching up");
    }

    private static void refreshBeforeDebounceRuns() {
        LauncherRuntimeRefresh refresh = new LauncherRuntimeRefresh();
        int request = refresh.begin();
        refresh.request();
        refresh.request();
        refresh.request();
        equal(100, refresh.complete(request, true), "Keep events received before their delayed callback runs");
        int next = refresh.begin();
        check(!refresh.hasQueuedRefresh(), "One fresh snapshot should consume the notification burst");
        equal(5000, refresh.complete(next, true), "A burst must not leave duplicate refreshes queued");
    }

    private static void returnWhileRequestIsPending() {
        LauncherRuntimeRefresh refresh = new LauncherRuntimeRefresh();
        int previousVisit = refresh.begin();
        refresh.request();
        equal(0, refresh.begin(), "Returning home must preserve the outstanding request");
        equal(100, refresh.complete(previousVisit, true), "Re-read notifications for the new home visit");
        int currentVisit = refresh.begin();
        check(refresh.accepts(currentVisit) && !refresh.accepts(previousVisit), "Reject the previous visit's late result");
    }

    private static void timeoutRejectsLateResponse() {
        LauncherRuntimeRefresh refresh = new LauncherRuntimeRefresh();
        int expired = refresh.begin();
        equal(500, refresh.complete(expired, false), "A timeout must release the request and retry");
        int current = refresh.begin();
        check(!refresh.accepts(expired), "Do not overwrite the fresh state with a timed-out result");
        equal(-1, refresh.complete(expired, true), "A late result cannot finish the current request");
        check(refresh.accepts(current), "The current request must remain pending");
        equal(5000, refresh.complete(current, true), "The current request can still finish normally");
    }

    private static void failedRequestRetriesPromptly() {
        LauncherRuntimeRefresh refresh = new LauncherRuntimeRefresh();
        int request = refresh.begin();
        equal(500, refresh.complete(request, false), "A busy host should not delay unread updates for five seconds");
        int retry = refresh.begin();
        refresh.request();
        equal(100, refresh.complete(retry, false), "A new notification takes priority over the retry interval");
    }

    private static void correctFocusedUnreadCount() {
        Object telegram = new Object();
        LauncherUnreadAnnouncement speech = focused(telegram, 3);
        check(speech.update(telegram, 2, 1500), "Three to two needs a correction on the first return home");
        check(speech.take(telegram, 1750), "Read the new count without reopening Telegram");
        check(!speech.take(telegram, 1751), "Do not announce the same correction twice");
        check(!speech.update(telegram, 2, 1800), "Identical snapshots must stay silent");
        check(speech.update(telegram, 0, 2000), "Reading the final message must also update speech");
        check(speech.take(telegram, 2250), "Announce that no unread messages remain");
    }

    private static void coalesceUnreadCorrections() {
        Object telegram = new Object();
        LauncherUnreadAnnouncement speech = focused(telegram, 3);
        speech.update(telegram, 2, 1500);
        speech.update(telegram, 1, 1600);
        check(speech.take(telegram, 1850), "Announce only the latest count from a notification burst");
        check(!speech.update(telegram, 1, 1900), "The latest count is already spoken");
        speech.update(telegram, 0, 2000);
        check(!speech.update(telegram, 1, 2100), "Cancel a transient count that returns to the spoken count");
        check(!speech.take(telegram, 2350), "A transient notification change must not produce stale speech");
    }

    private static void cancelAfterFocusOrScreenChanges() {
        Object telegram = new Object();
        Object otherApp = new Object();
        LauncherUnreadAnnouncement speech = focused(telegram, 3);
        speech.update(telegram, 2, 1500);
        speech.focus(otherApp, 0);
        check(!speech.take(telegram, 1750), "Moving focus must cancel Telegram's pending speech");
        check(!speech.update(telegram, 1, 1800), "Background apps must not announce their unread count");
        speech.focus(telegram, 2);
        speech.update(telegram, 1, 2000);
        speech.focus(null, 0);
        check(!speech.take(telegram, 2250), "Leaving the screen must cancel pending speech");
        speech.returnedHome(3000);
        speech.focus(telegram, 1);
        check(!speech.update(telegram, 1, 3500), "A new home visit should not repeat an old correction");
    }

    private static void respectReturnWindow() {
        Object telegram = new Object();
        LauncherUnreadAnnouncement speech = focused(telegram, 3);
        check(speech.update(telegram, 2, 1200), "An early focus with stale count must still announce the fresh count");
        check(speech.take(telegram, 1400), "Speak the fresh count when TalkBack focused early with stale text");
        check(speech.update(telegram, 1, 1500), "A late update inside the return window needs speech");
        check(!speech.take(telegram, 9000), "Do not announce a correction after the return window expires");
        check(!speech.update(telegram, 0, 9500), "Background updates after eight seconds should stay silent");
        speech.returnedHome(10000);
        speech.focus(telegram, 2);
        check(!speech.update(telegram, 1, 9999), "A backwards clock must not open the announcement window");
    }

    private static LauncherUnreadAnnouncement focused(Object item, int count) {
        LauncherUnreadAnnouncement speech = new LauncherUnreadAnnouncement();
        speech.returnedHome(1000);
        speech.focus(item, count);
        return speech;
    }

    private static void equal(long expected, long actual, String message) {
        check(expected == actual, message + ": expected " + expected + ", got " + actual);
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
