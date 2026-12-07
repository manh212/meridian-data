package com.ngocnhi.meridian;

public final class LauncherUnreadAnnouncement {
    private long returnedAt = -1;
    private Object focused;
    private int spokenCount;
    private int latestCount;

    public void returnedHome(long now) {
        returnedAt = now;
        focus(null, 0);
    }

    public void focus(Object item, int count) {
        focused = item;
        spokenCount = latestCount = count;
    }

    private boolean withinReturn(long now) {
        return returnedAt >= 0 && now - returnedAt >= 300 && now - returnedAt < 8000;
    }

    public boolean update(Object item, int count, long now) {
        if (item == null || focused != item) return false;
        latestCount = count;
        if (now - returnedAt < 300) spokenCount = count;
        return withinReturn(now) && latestCount != spokenCount;
    }

    public boolean take(Object item, long now) {
        if (item == null || focused != item || !withinReturn(now) || latestCount == spokenCount) {
            return false;
        }
        spokenCount = latestCount;
        return true;
    }
}
