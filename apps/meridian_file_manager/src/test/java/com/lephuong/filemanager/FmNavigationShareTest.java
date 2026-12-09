package com.lephuong.filemanager;

import java.util.List;
import java.util.Arrays;

public final class FmNavigationShareTest {
    public static void main(String[] args) {
        FmPageHistory<String> pages = new FmPageHistory<>();
        check(!pages.shouldTrackDirectory(false, false));
        check(pages.shouldTrackDirectory(true, false));
        check(pages.shouldTrackDirectory(false, true));
        pages.push("home:images");
        pages.push("images:/DCIM/a.jpg");
        pages.push("DCIM");
        check(pages.shouldTrackDirectory(false, false));
        check("DCIM".equals(pages.pop()));
        check("images:/DCIM/a.jpg".equals(pages.pop()));
        check("home:images".equals(pages.pop()));
        check(pages.pop() == null);
        pages.push("tools:cleanup");
        check("tools:cleanup".equals(pages.pop()));
        pages.push("folder:Downloads");
        pages.clear();
        check(!pages.hasReturnPage());
        for (int i = 0; i < 101; i++) pages.push("page:" + i);
        for (int i = 100; i > 0; i--) check(("page:" + i).equals(pages.pop()));
        check(pages.pop() == null);

        check("image/jpeg".equals(FmSharePolicy.commonMime(List.of("image/jpeg"))));
        check("video/mp4".equals(FmSharePolicy.commonMime(List.of("video/mp4", "video/mp4"))));
        check("image/*".equals(FmSharePolicy.commonMime(List.of("image/jpeg", "image/png"))));
        check("audio/*".equals(FmSharePolicy.commonMime(List.of("audio/mpeg", "audio/wav"))));
        check("*/*".equals(FmSharePolicy.commonMime(List.of("image/jpeg", "video/mp4"))));
        check("*/*".equals(FmSharePolicy.commonMime(Arrays.asList(null, "image/jpeg"))));
        check("*/*".equals(FmSharePolicy.commonMime(List.of())));
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Unexpected file manager navigation or share policy");
    }
}
