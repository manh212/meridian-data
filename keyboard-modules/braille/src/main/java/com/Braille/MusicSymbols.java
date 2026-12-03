package com.Braille;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;

public final class MusicSymbols {
    private static String[] includePersonal(Context context, String[] strArr) {
        ArrayList arrayList = new ArrayList();
        HashSet hashSet = new HashSet();
        for (String str : strArr) {
            arrayList.add(str);
            hashSet.add(SymbolRowStore.key(str));
        }
        for (Map.Entry<String, ?> entry : prefs(context).getAll().entrySet()) {
            String key = entry.getKey();
            if (!hashSet.contains(key)) {
                Object value = entry.getValue();
                if (value instanceof String) {
                    String str2 = (String) value;
                    if (!str2.isEmpty()) {
                        arrayList.add(str2.concat(" — ").concat(key));
                    }
                }
            }
        }
        return (String[]) arrayList.toArray(new String[arrayList.size()]);
    }

    public static String lookup(Context context, String str) {
        String string = prefs(context).getString(str, null);
        if (string != null) {
            return string;
        }
        if ("2".equals(str)) {
            return "𝅝";
        }
        if ("3".equals(str)) {
            return "𝅗𝅥";
        }
        if ("1".equals(str)) {
            return "♩";
        }
        if ("12".equals(str)) {
            return "♪";
        }
        if ("4".equals(str)) {
            return "𝅘𝅥𝅯";
        }
        if ("5".equals(str)) {
            return "𝅘𝅥𝅰";
        }
        if ("6".equals(str)) {
            return "𝅘𝅥𝅱";
        }
        if ("16".equals(str)) {
            return "𝅘𝅥𝅲";
        }
        if ("14".equals(str)) {
            return "♫";
        }
        if ("145".equals(str)) {
            return "♬";
        }
        if ("23".equals(str)) {
            return "𝄻";
        }
        if ("25".equals(str)) {
            return "𝄼";
        }
        if ("245".equals(str)) {
            return "𝄽";
        }
        if ("13".equals(str)) {
            return "𝄾";
        }
        if ("26".equals(str)) {
            return "𝄿";
        }
        if ("34".equals(str)) {
            return "𝅀";
        }
        if ("35".equals(str)) {
            return "𝅁";
        }
        if ("36".equals(str)) {
            return "𝅂";
        }
        if ("45".equals(str)) {
            return "𝄺";
        }
        if ("46".equals(str)) {
            return "Đô";
        }
        if ("56".equals(str)) {
            return "Rê";
        }
        if ("126".equals(str)) {
            return "Mi";
        }
        if ("136".equals(str)) {
            return "Fa";
        }
        if ("146".equals(str)) {
            return "Sol";
        }
        if ("156".equals(str)) {
            return "La";
        }
        if ("234".equals(str)) {
            return "Si";
        }
        if ("235".equals(str)) {
            return "I";
        }
        if ("236".equals(str)) {
            return "II";
        }
        if ("246".equals(str)) {
            return "III";
        }
        if ("256".equals(str)) {
            return "IV";
        }
        if ("345".equals(str)) {
            return "V";
        }
        if ("346".equals(str)) {
            return "VI";
        }
        if ("356".equals(str)) {
            return "VII";
        }
        if ("135".equals(str)) {
            return "𝄀";
        }
        if ("456".equals(str)) {
            return "𝄁";
        }
        if ("1234".equals(str)) {
            return "𝄂";
        }
        if ("134".equals(str)) {
            return "𝄆";
        }
        if ("1345".equals(str)) {
            return "𝄇";
        }
        if ("125".equals(str)) {
            return "𝄞";
        }
        if ("24".equals(str)) {
            return "𝄢";
        }
        if ("1235".equals(str)) {
            return "𝄡";
        }
        if ("15".equals(str)) {
            return "♭";
        }
        if ("124".equals(str)) {
            return "♮";
        }
        if ("1245".equals(str)) {
            return "♯";
        }
        if ("1236".equals(str)) {
            return "𝄫";
        }
        if ("1246".equals(str)) {
            return "𝄪";
        }
        if ("1256".equals(str)) {
            return "𝅭";
        }
        if ("123".equals(str)) {
            return "𝄐";
        }
        if ("1346".equals(str)) {
            return "𝄒";
        }
        if ("1356".equals(str)) {
            return "𝄓";
        }
        if ("1456".equals(str)) {
            return "𝄋";
        }
        if ("2345".equals(str)) {
            return "𝄌";
        }
        if ("2346".equals(str)) {
            return "𝄊";
        }
        if ("7".equals(str)) {
            return "2/4";
        }
        if ("8".equals(str)) {
            return "3/4";
        }
        if ("78".equals(str)) {
            return "4/4";
        }
        if ("17".equals(str)) {
            return "6/8";
        }
        if ("18".equals(str)) {
            return "pp";
        }
        if ("27".equals(str)) {
            return "p";
        }
        if ("28".equals(str)) {
            return "mp";
        }
        if ("37".equals(str)) {
            return "mf";
        }
        if ("38".equals(str)) {
            return "f";
        }
        if ("47".equals(str)) {
            return "ff";
        }
        return null;
    }

    public static void open(MainActivity mainActivity) {
        EditableSymbolRows.open(mainActivity, "Bảng ký hiệu thanh nhạc", includePersonal(mainActivity, "Nốt tròn (𝅝) — 2\nNốt trắng (𝅗𝅥) — 3\nNốt đen (♩) — 1\nNốt móc đơn (♪) — 12\nNốt móc đôi (𝅘𝅥𝅯) — 4\nNốt móc ba (𝅘𝅥𝅰) — 5\nNốt móc tư (𝅘𝅥𝅱) — 6\nNốt móc năm (𝅘𝅥𝅲) — 16\nHai nốt móc đơn (♫) — 14\nHai nốt móc đôi (♬) — 145\nLặng tròn (𝄻) — 23\nLặng trắng (𝄼) — 25\nLặng đen (𝄽) — 245\nLặng móc đơn (𝄾) — 13\nLặng móc đôi (𝄿) — 26\nLặng móc ba (𝅀) — 34\nLặng móc tư (𝅁) — 35\nLặng móc năm (𝅂) — 36\nLặng nhiều ô nhịp (𝄺) — 45\nTên nốt Đô (Đô) — 46\nTên nốt Rê (Rê) — 56\nTên nốt Mi (Mi) — 126\nTên nốt Fa (Fa) — 136\nTên nốt Sol (Sol) — 146\nTên nốt La (La) — 156\nTên nốt Si (Si) — 234\nBậc I (I) — 235\nBậc II (II) — 236\nBậc III (III) — 246\nBậc IV (IV) — 256\nBậc V (V) — 345\nBậc VI (VI) — 346\nBậc VII (VII) — 356\nVạch nhịp (𝄀) — 135\nVạch nhịp kép (𝄁) — 456\nVạch kết thúc (𝄂) — 1234\nBắt đầu lặp (𝄆) — 134\nKết thúc lặp (𝄇) — 1345\nKhóa Sol (𝄞) — 125\nKhóa Fa (𝄢) — 24\nKhóa Đô (𝄡) — 1235\nDấu giáng (♭) — 15\nDấu bình (♮) — 124\nDấu thăng (♯) — 1245\nGiáng kép (𝄫) — 1236\nThăng kép (𝄪) — 1246\nDấu chấm dôi (𝅭) — 1256\nDấu ngân (𝄐) — 123\nDấu lấy hơi (𝄒) — 1346\nDấu ngắt (𝄓) — 1356\nDấu Segno (𝄋) — 1456\nDấu Coda (𝄌) — 2345\nVề đầu bản nhạc (𝄊) — 2346\nNhịp 2 phần 4 (2/4) — 7\nNhịp 3 phần 4 (3/4) — 8\nNhịp 4 phần 4 (4/4) — 78\nNhịp 6 phần 8 (6/8) — 17\nRất nhẹ (pp) — 18\nNhẹ (p) — 27\nVừa nhẹ (mp) — 28\nVừa mạnh (mf) — 37\nMạnh (f) — 38\nRất mạnh (ff) — 47".split("\n")), true);
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("BrailleMusicTable", 0);
    }
}
