package com.ngocnhi.meridian;

import java.util.ArrayList;
import java.util.List;

public final class LauncherLayoutPlacement {
    public static final class Result {
        public final List<List<String>> pages;
        public final String error;
        public final int page;
        public final int position;
        Result(List<List<String>> pages, String error, int page, int position) {
            this.pages = pages; this.error = error; this.page = page; this.position = position;
        }
    }

    public static Result plan(List<List<String>> original, String key, int page, int position,
            int capacity, boolean move, String empty) {
        List<List<String>> pages = new ArrayList<>();
        for (List<String> source : original) pages.add(new ArrayList<>(source));
        if (capacity < 1 || page < 0 || page >= 100 || position < -1 || position >= capacity) {
            return new Result(pages, "Vị trí nằm ngoài bố cục hiện tại", page, position);
        }
        int sourcePage = -1, sourcePosition = -1, copies = 0;
        for (int p = 0; p < pages.size(); p++) for (int i = 0; i < pages.get(p).size(); i++) {
            if (key.equals(pages.get(p).get(i))) { sourcePage = p; sourcePosition = i; copies++; }
        }
        if (!move && copies > 0) return new Result(pages, "Ứng dụng đã có trên màn hình chính", sourcePage, sourcePosition);
        if (copies > 1 && move) return new Result(pages, "Ứng dụng có nhiều bản trên màn hình chính. Hãy chọn mục cần di chuyển", page, position);
        while (pages.size() <= page) pages.add(new ArrayList<>());
        List<String> target = pages.get(page);
        if (position < 0) {
            position = target.indexOf(empty);
            if (position < 0 && target.size() < capacity) position = target.size();
            if (position < 0) return new Result(pages, "Trang đã đầy. Hãy nêu trang khác", page, position);
        }
        while (target.size() <= position) target.add(empty);
        String displaced = target.get(position);
        if (key.equals(displaced)) return new Result(pages, null, page, position);
        if (!empty.equals(displaced) && sourcePage < 0) {
            return new Result(pages, "Ô đã có mục khác. Hãy chọn ô trống", page, position);
        }
        if (sourcePage >= 0) pages.get(sourcePage).set(sourcePosition, displaced);
        target.set(position, key);
        return new Result(pages, null, page, position);
    }
}
