package com.Braille;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;
import java.util.Arrays;
import java.util.LinkedHashSet;

public final class SymbolRowStore {
    public static String display(Context context, String str, boolean z) {
        if (!z) {
            return labelPrefs(context).getString(str, str);
        }
        String key = key(str);
        String string = MusicSymbols.prefs(context).getString(key, null);
        return string != null ? format(string, key) : str;
    }

    private static String format(String str, String str2) {
        return !str.isEmpty() ? str.concat(" — ").concat(str2) : str;
    }

    public static String key(String str) {
        int lastIndexOf = str.lastIndexOf(" — ");
        if (lastIndexOf < 0) {
            return "";
        }
        String substring = str.substring(lastIndexOf + 3);
        return substring.startsWith("chấm ") ? substring.substring(5) : substring;
    }

    public static String label(String str) {
        int lastIndexOf = str.lastIndexOf(" — ");
        if (lastIndexOf >= 0) {
            str = str.substring(0, lastIndexOf);
        }
        return str.replaceFirst("^(Vần |Phụ âm đầu |Nhóm nguyên âm )", "");
    }

    private static SharedPreferences labelPrefs(Context context) {
        return context.getSharedPreferences("BrailleGrade2RowEdits", 0);
    }

    public static String save(Context context, String str, String str2, String str3, boolean z) {
        SharedPreferences prefs;
        String key = key(str);
        String format = format(str3, key);
        if (z) {
            prefs = MusicSymbols.prefs(context);
        } else {
            String lookup = Grade2Buffer.lookup(context, key);
            String label = label(str2);
            LinkedHashSet linkedHashSet = new LinkedHashSet();
            if (lookup != null && !lookup.isEmpty()) {
                linkedHashSet.addAll(Arrays.asList(lookup.split("\\|")));
                linkedHashSet.remove(label);
            }
            if (!str3.isEmpty()) {
                linkedHashSet.add(str3);
            }
            str3 = TextUtils.join("|", linkedHashSet);
            SharedPreferences.Editor edit = labelPrefs(context).edit();
            edit.putString(str, format);
            edit.apply();
            prefs = Grade2Editor.prefs(context);
        }
        SharedPreferences.Editor edit2 = prefs.edit();
        edit2.putString(key, str3);
        edit2.apply();
        return format;
    }
}
