package com.lephuong.filemanager;

import java.util.ArrayDeque;
import java.util.Deque;

final class FmPageHistory<T> {
    private final Deque<T> pages = new ArrayDeque<>();

    boolean shouldTrackDirectory(boolean fromOtherTab, boolean fromResults) {
        return fromOtherTab || fromResults || hasReturnPage();
    }

    boolean hasReturnPage() {
        return !pages.isEmpty();
    }

    void push(T page) {
        pages.push(page);
        if (pages.size() > 100) pages.removeLast();
    }

    T pop() {
        return pages.pollFirst();
    }

    void clear() {
        pages.clear();
    }
}
