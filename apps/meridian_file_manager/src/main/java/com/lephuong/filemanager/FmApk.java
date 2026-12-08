package com.lephuong.filemanager;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.os.Environment;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * APK PHÂN MẢNH
 *  1. Cài thẳng: .apks, .xapk, hoặc nhiều tệp .apk đã chọn, cài cùng một lần như ứng dụng SAI.
 *     Không cần thư viện ngoài. Tệp .xapk có dữ liệu trò chơi (OBB) thì chép vào Android/obb nếu máy cho phép.
 *  2. Hợp nhất thành một tệp .apk: cần thêm thư viện APKEditor và apksig trong gói plugin.
 *     Tệp hợp nhất được ký bằng khoá riêng tạo trên máy này.
 * Tệp .apkm của APKMirror bị mã hoá nên không làm được.
 */
public class FmApk {

    public static final String ACTION_STATUS = "com.lephuong.filemanager.INSTALL_STATUS";

    public static boolean isSplitPackage(String name) {
        String e = Fm.ext(name);
        return "apks".equals(e) || "xapk".equals(e) || "apkm".equals(e);
    }

    // =====================================================================
    //  CÀI THẲNG
    // =====================================================================

    /** Chạy ở luồng nền. Trả về thông báo lỗi, hoặc null nếu đã gửi yêu cầu cài. */
    static String install(Activity a, List<File> sources) {
        if (Build.VERSION.SDK_INT < 21) return "Máy này chưa hỗ trợ cài APK phân mảnh";
        PackageInstaller.Session session = null;
        try {
            PackageInstaller pi = a.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            int id = pi.createSession(params);
            session = pi.openSession(id);
            int count = 0;
            String obbNote = "";
            for (File src : sources) {
                if ("apkm".equals(Fm.ext(src.getName()))) {
                    session.abandon();
                    return "Tệp .apkm của APKMirror bị mã hoá, không cài được. Hãy dùng ứng dụng APKMirror Installer";
                }
                if ("apk".equals(Fm.ext(src.getName()))) {
                    write(session, "base" + (count++) + ".apk", new FileInputStream(src), src.length());
                    continue;
                }
                // .apks hoặc .xapk: là tệp ZIP chứa các mảnh .apk
                ZipFile z = new ZipFile(src);
                try {
                    List<ZipEntry> apks = new ArrayList<>();
                    boolean hasSplitsDir = false;
                    for (Enumeration<? extends ZipEntry> en = z.entries(); en.hasMoreElements(); ) {
                        ZipEntry e = en.nextElement();
                        if (e.isDirectory()) continue;
                        String n = e.getName();
                        if (n.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                            apks.add(e);
                            if (n.startsWith("splits/")) hasSplitsDir = true;
                        }
                    }
                    for (ZipEntry e : apks) {
                        String n = e.getName();
                        // Tệp .apks của bundletool: chỉ cài thư mục splits, bỏ bản đầy đủ và universal
                        if (hasSplitsDir && !n.startsWith("splits/")) continue;
                        write(session, "part" + (count++) + ".apk", z.getInputStream(e), e.getSize());
                    }
                    String obb = copyObb(z);
                    if (obb != null) obbNote = obb;
                } finally {
                    z.close();
                }
            }
            if (count == 0) {
                session.abandon();
                return "Không thấy tệp APK nào bên trong";
            }
            Intent back = FmUri.launcherIntent(a, null, null).setAction(ACTION_STATUS).putExtra("note", obbNote);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? 0x02000000 /* MUTABLE */ : 0);
            PendingIntent p = PendingIntent.getActivity(a, id, back, flags);
            session.commit(p.getIntentSender());
            session.close();
            return null;
        } catch (Exception e) {
            if (session != null) {
                try {
                    session.abandon();
                } catch (Exception ignored) {
                }
            }
            FmLog.log(a, "Cài APK phân mảnh", FmLog.stack(e), false);
            return "Không cài được: " + e.getMessage();
        }
    }

    private static void write(PackageInstaller.Session s, String name, InputStream in, long size) throws IOException {
        OutputStream out = s.openWrite(name, 0, size > 0 ? size : -1);
        try {
            InputStream bin = new BufferedInputStream(in, 262144);
            byte[] buf = new byte[262144];
            int n;
            while ((n = bin.read(buf)) > 0) out.write(buf, 0, n);
            s.fsync(out);
        } finally {
            in.close();
            out.close();
        }
    }

    /** Chép dữ liệu trò chơi (OBB) trong .xapk. Trả về ghi chú nếu không chép được. */
    private static String copyObb(ZipFile z) {
        int ok = 0, fail = 0;
        for (Enumeration<? extends ZipEntry> en = z.entries(); en.hasMoreElements(); ) {
            ZipEntry e = en.nextElement();
            String n = e.getName();
            if (e.isDirectory() || !n.startsWith("Android/obb/")) continue;
            File obbRoot = new File(Environment.getExternalStorageDirectory(), "Android/obb");
            File out = new File(Environment.getExternalStorageDirectory(), n);
            if (!Fm.canon(out).startsWith(Fm.canon(obbRoot) + "/")) continue;
            try {
                File parent = out.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) throw new IOException();
                InputStream in = z.getInputStream(e);
                OutputStream os = new FileOutputStream(out);
                try {
                    byte[] buf = new byte[262144];
                    int r;
                    while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
                } finally {
                    in.close();
                    os.close();
                }
                ok++;
            } catch (Exception ex) {
                fail++;
            }
        }
        if (fail > 0) return "Không chép được " + fail + " tệp dữ liệu trò chơi vào Android/obb. Máy không cho phép, có thể trò chơi sẽ tự tải lại dữ liệu";
        if (ok > 0) return "Đã chép " + ok + " tệp dữ liệu trò chơi";
        return null;
    }

    // =====================================================================
    //  HỢP NHẤT THÀNH MỘT TỆP APK
    // =====================================================================

    public static String mergeMissing() {
        if (!FmArchive.hasClass("com.reandroid.apkeditor.Main")) return "APKEditor";
        if (!FmArchive.hasClass("com.android.apksig.ApkSigner")) return "apksig";
        return null;
    }

    /** j.sources[0]: tệp .apks hoặc .xapk; j.dest: tệp .apk kết quả. Chạy trong FileOps. */
    static void merge(Context c, FileOps.Job j) throws Exception {
        String miss = mergeMissing();
        if (miss != null) throw new IOException("Gói này chưa tích hợp thư viện " + miss + " để hợp nhất APK");
        File src = j.sources.get(0);
        if ("apkm".equals(Fm.ext(src.getName()))) throw new IOException("Tệp .apkm bị mã hoá, không hợp nhất được");
        File work = new File(c.getCacheDir(), "hop_nhat_" + System.currentTimeMillis());
        work.mkdirs();
        try {
            File unsigned = new File(work, "chua_ky.apk");
            j.current = "Đang ghép các mảnh";
            j.totalItems = 3;
            // APKEditor: tương đương lệnh "m -i <vào> -o <ra>"
            Class<?> main = Class.forName("com.reandroid.apkeditor.Main");
            java.lang.reflect.Method exec;
            try {
                exec = main.getMethod("execute", String[].class);
            } catch (NoSuchMethodException e) {
                throw new IOException("Bản APKEditor này không dùng được. Hãy dùng bản 1.3 trở lên");
            }
            Object r;
            try {
                r = exec.invoke(null, (Object) new String[]{"m", "-i", src.getAbsolutePath(), "-o", unsigned.getAbsolutePath(), "-f"});
            } catch (java.lang.reflect.InvocationTargetException e) {
                throw new IOException("Ghép không được: " + e.getCause());
            }
            if (!unsigned.isFile() || unsigned.length() == 0) throw new IOException("Ghép không được" + (r != null ? ", mã " + r : ""));
            j.doneItems = 1;
            if (j.cancelled) throw new InterruptedException("Đã huỷ");
            j.current = "Đang ký ứng dụng";
            sign(unsigned, j.dest);
            j.doneItems = 3;
            j.created.add(j.dest.getAbsolutePath());
        } finally {
            FmViewers.deleteQuiet(work);
        }
    }

    /** Ký bằng khoá riêng của máy (tạo một lần, cất trong kho khoá an toàn của Android). */
    private static void sign(File in, File out) throws Exception {
        if (Build.VERSION.SDK_INT < 23) throw new IOException("Cần Android 6 trở lên để ký ứng dụng");
        String alias = "quanlytep_ky_apk";
        java.security.KeyStore ks = java.security.KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (!ks.containsAlias(alias)) {
            java.util.Calendar from = java.util.Calendar.getInstance(), to = java.util.Calendar.getInstance();
            to.add(java.util.Calendar.YEAR, 30);
            java.security.KeyPairGenerator g = java.security.KeyPairGenerator.getInstance("RSA", "AndroidKeyStore");
            g.initialize(new android.security.keystore.KeyGenParameterSpec.Builder(alias,
                    android.security.keystore.KeyProperties.PURPOSE_SIGN | android.security.keystore.KeyProperties.PURPOSE_VERIFY)
                    .setKeySize(2048)
                    .setDigests(android.security.keystore.KeyProperties.DIGEST_SHA256,
                            android.security.keystore.KeyProperties.DIGEST_SHA512,
                            android.security.keystore.KeyProperties.DIGEST_NONE)
                    .setSignaturePaddings(android.security.keystore.KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                    .setCertificateSubject(new javax.security.auth.x500.X500Principal("CN=Quan ly tep"))
                    .setCertificateSerialNumber(java.math.BigInteger.ONE)
                    .setCertificateNotBefore(from.getTime())
                    .setCertificateNotAfter(to.getTime())
                    .build());
            g.generateKeyPair();
        }
        java.security.PrivateKey key = (java.security.PrivateKey) ks.getKey(alias, null);
        java.security.cert.X509Certificate cert = (java.security.cert.X509Certificate) ks.getCertificate(alias);
        Class<?> scb = Class.forName("com.android.apksig.ApkSigner$SignerConfig$Builder");
        Object sc = scb.getMethod("build").invoke(scb.getConstructor(String.class, java.security.PrivateKey.class, List.class)
                .newInstance("QLT", key, Collections.singletonList(cert)));
        Class<?> bc = Class.forName("com.android.apksig.ApkSigner$Builder");
        Object b = bc.getConstructor(List.class).newInstance(Collections.singletonList(sc));
        bc.getMethod("setInputApk", File.class).invoke(b, in);
        bc.getMethod("setOutputApk", File.class).invoke(b, out);
        Object signer = bc.getMethod("build").invoke(b);
        try {
            signer.getClass().getMethod("sign").invoke(signer);
        } catch (java.lang.reflect.InvocationTargetException e) {
            out.delete();
            throw new IOException("Ký không được: " + e.getCause());
        }
    }
}
