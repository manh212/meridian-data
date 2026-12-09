package com.lephuong.filemanager;

import java.util.List;

final class FmSharePolicy {
    private FmSharePolicy() {}

    static String commonMime(List<String> types) {
        if (types == null || types.isEmpty()) return "*/*";
        String first = normalize(types.get(0));
        String family = first.substring(0, first.indexOf('/'));
        boolean identical = true;
        for (String type : types) {
            String mime = normalize(type);
            if (!mime.equals(first)) identical = false;
            if (!mime.startsWith(family + "/")) return "*/*";
        }
        return identical ? first : family + "/*";
    }

    private static String normalize(String mime) {
        return mime == null || mime.indexOf('/') <= 0 ? "*/*" : mime;
    }
}
