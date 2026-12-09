package com.ngocnhi.meridian;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

final class LauncherSettingsNavigation<T> {
    enum Selection { STAY, RETURN, EXIT }

    static final class Page<T> {
        final T value;
        private int position = -1;

        Page(T value) {
            this.value = value;
        }

        void select(int position) {
            this.position = position;
        }

        int selection(int count) {
            return count <= 0 || position < 0 ? -1 : Math.min(position, count - 1);
        }
    }

    private final Deque<Page<T>> pages = new ArrayDeque<>();

    Page<T> open(T value) {
        Page<T> page = new Page<>(value);
        pages.push(page);
        return page;
    }

    Page<T> current() {
        return pages.peek();
    }

    boolean close(Page<T> page) {
        if (pages.peek() != page) return false;
        pages.pop();
        return true;
    }

    List<Page<T>> clear() {
        List<Page<T>> closed = new ArrayList<>(pages);
        pages.clear();
        return closed;
    }
}
