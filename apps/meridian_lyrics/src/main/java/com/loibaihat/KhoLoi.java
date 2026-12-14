package com.loibaihat;

import java.util.ArrayList;
import java.util.List;

public final class KhoLoi {
    private static final String DAU_CAU = ".,?!;";
    public static List<String> tachCau(String text) {
        text = text.replace("\r", "");

        text = text.replaceAll("\\.\\.+", ".");

        text = text.replaceAll("([.,?!;])", "$1\n");

        List<String> kq = new ArrayList<String>();
        for (String p : text.split("\\n")) {
            p = p.trim();
            if (!p.isEmpty()) kq.add(p);
        }
        return kq;
    }

    public static boolean coDauCuoi(String s) {
        return s.length() > 0 && DAU_CAU.indexOf(s.charAt(s.length() - 1)) >= 0;
    }

    private static final String SANG_TAC = "Sáng tác ";

    public static String ghepTen(String ten, String caSi, String tacGia) {
        StringBuilder sb = new StringBuilder(ten.trim());
        if (!caSi.trim().isEmpty()) sb.append(" - ").append(caSi.trim());
        if (!tacGia.trim().isEmpty()) sb.append(" - ").append(SANG_TAC).append(tacGia.trim());
        return tenHopLe(sb.toString());
    }

    public static String[] tachTen(String tenLuu) {
        String ten = tenLuu, caSi = "", tacGia = "";
        String[] p = tenLuu.split(" - ");
        int cuoi = p.length;
        if (cuoi > 1 && p[cuoi - 1].startsWith(SANG_TAC)) {
            tacGia = p[cuoi - 1].substring(SANG_TAC.length()).trim();
            cuoi--;
        }
        if (cuoi > 1) {
            ten = p[0];
            StringBuilder cs = new StringBuilder();
            for (int i = 1; i < cuoi; i++) {
                if (cs.length() > 0) cs.append(" - ");
                cs.append(p[i]);
            }
            caSi = cs.toString();
        } else {
            ten = p[0];
        }
        return new String[]{ten.trim(), caSi.trim(), tacGia.trim()};
    }
    public static String tenHopLe(String ten) {
        return ten.replaceAll("[\\\\/:*?\"<>|]", " ").trim();
    }
    public static List<String> tachCauNgan(List<String> cauGoc) {
        List<String> kq = new ArrayList<String>();
        List<String> tuDu = new ArrayList<String>();

        for (String cau : cauGoc) {
            List<String> tu = new ArrayList<String>(tuDu);
            tuDu.clear();
            for (String t : cau.trim().split("\\s+")) {
                if (!t.isEmpty()) tu.add(t);
            }
            if (tu.isEmpty()) continue;
            if (tu.size() == 1) {
                tuDu.addAll(tu);
                continue;
            }
            kq.addAll(chiaDeu(tu));
        }

        if (!tuDu.isEmpty()) {
            if (kq.isEmpty()) {
                kq.add(noiTu(tuDu));
            } else {
                String cuoi = kq.remove(kq.size() - 1);
                List<String> tu = new ArrayList<String>();
                for (String t : cuoi.split("\\s+")) tu.add(t);
                tu.addAll(tuDu);
                kq.addAll(chiaDeu(tu));
            }
        }
        return kq;
    }

    private static List<String> chiaDeu(List<String> tu) {
        List<String> kq = new ArrayList<String>();
        int n = tu.size();
        int soCau = (n + 4) / 5;
        int coBan = n / soCau, du = n % soCau;
        int i = 0;
        for (int c = 0; c < soCau; c++) {
            int dai = coBan + (c < du ? 1 : 0);
            kq.add(noiTu(tu.subList(i, i + dai)));
            i += dai;
        }
        return kq;
    }

    private static String noiTu(List<String> tu) {
        StringBuilder sb = new StringBuilder();
        for (String t : tu) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(t);
        }
        return sb.toString();
    }

    public static String boChamThuaCau(String c) {
        String s = c.replace("\u2026", "...")
                .replaceAll("\\.(\\s*\\.)+", ".")
                .trim();
        return s.equals(".") ? "" : s;
    }

    public static List<String> boChamThua(List<String> cau) {
        List<String> moi = new ArrayList<String>();
        for (String c : cau) {
            String s = boChamThuaCau(c);
            if (!s.isEmpty()) moi.add(s);
        }
        return moi;
    }
    public static boolean gopCauDuoi(List<String> cauHat, int pos) {
        if (pos < 0 || pos >= cauHat.size() - 1) return false;
        String cauCu = cauHat.get(pos);
        String cauDuoi = cauHat.get(pos + 1);
        cauHat.remove(pos + 1);
        cauHat.remove(pos);
        String sach = coDauCuoi(cauCu) ? cauCu.substring(0, cauCu.length() - 1) : cauCu;
        cauHat.addAll(pos, tachCau(sach + " " + cauDuoi));
        return true;
    }

    public static String chuanHoa(String s) {
        String t = java.text.Normalizer.normalize(s.toLowerCase(java.util.Locale.ROOT), java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replace('đ', 'd');
        return t.trim().replaceAll("\\s+", " ");
    }

}
