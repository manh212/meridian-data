package com.lephuong.filemanager;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.json.JSONObject;

/**
 * CHÉP TỆP QUA WI-FI VỚI MÁY TÍNH
 * Mở một trang web nhỏ trên điện thoại. Máy tính cùng mạng Wi-Fi gõ địa chỉ vào trình duyệt
 * để xem thư mục, tải tệp về, tải cả thư mục dạng ZIP, gửi tệp lên điện thoại, tạo thư mục.
 * Trang web viết đơn giản, có tiêu đề và nhãn rõ ràng để trình đọc màn hình máy tính (NVDA, JAWS) đọc tốt.
 * Có mã 6 số trong địa chỉ: người khác cùng mạng không có mã thì không vào được.
 */
public class WifiShareService extends Service {

    public interface Listener {
        void onReceived(File dir, int count);
    }

    private static final String CHANNEL = "wifi_share";
    public static final String ACTION_WIFI_RECEIVED = "com.lephuong.filemanager.WIFI_RECEIVED";
    private static final String STATE_FILE = "fm_wifi_state.json";
    static final int ID = 51;
    private static volatile Service hostService;
    private static volatile Context appCtx;
    private static volatile WifiShareService activeDelegate;
    static volatile WifiShareService instance;
    static Listener listener;
    private static final Handler main = Looper.getMainLooper() != null ? new Handler(Looper.getMainLooper()) : null;

    private ServerSocket server;
    private ExecutorService pool;
    String code;
    int port;
    String ip;
    File startDir;

    private static File stateFile(Context c) {
        Context ctx = c != null ? c : (hostService != null ? hostService : appCtx);
        return ctx == null ? null : new File(ctx.getCacheDir(), STATE_FILE);
    }

    private static void writeState(Context c, WifiShareService s) {
        File f = stateFile(c);
        if (f == null) return;
        try {
            if (s == null || s.server == null || s.server.isClosed() || s.ip == null || s.port == 0) {
                f.delete();
                return;
            }
            JSONObject o = new JSONObject()
                    .put("running", true)
                    .put("pid", android.os.Process.myPid())
                    .put("ip", s.ip)
                    .put("port", s.port)
                    .put("code", s.code)
                    .put("url", "http://" + s.ip + ":" + s.port + "/?k=" + s.code)
                    .put("spoken", s.ip.replace(".", " chấm ") + ", hai chấm " + s.port + ", mã " + s.code.replaceAll("(.)", "$1 ").trim());
            FmViewers.writeTextAtomic(f, o.toString());
        } catch (Exception ignored) {
        }
    }

    private static JSONObject readState(Context c) {
        File f = stateFile(c);
        if (f == null || !f.isFile()) return null;
        try {
            JSONObject o = new JSONObject(FmViewers.readText(f, 8192));
            if (!o.optBoolean("running", false)) return null;
            int pid = o.optInt("pid", -1);
            if (pid > 0 && !new File("/proc/" + pid).exists()) {
                f.delete();
                return null;
            }
            return o;
        } catch (Exception ignored) {
            return null;
        }
    }

    public static boolean running() {
        return running(appCtx);
    }

    public static boolean running(Context c) {
        if (c != null) appCtx = c.getApplicationContext();
        WifiShareService s = activeDelegate != null ? activeDelegate : instance;
        if (s != null && s.server != null && !s.server.isClosed()) return true;
        return readState(c) != null;
    }

    public static String url() {
        return url(appCtx);
    }

    public static String url(Context c) {
        if (c != null) appCtx = c.getApplicationContext();
        WifiShareService s = activeDelegate != null ? activeDelegate : instance;
        if (s != null && s.ip != null && s.port != 0) return "http://" + s.ip + ":" + s.port + "/?k=" + s.code;
        JSONObject o = readState(c);
        return o == null ? null : o.optString("url", null);
    }

    static void attachHost(Service host) {
        hostService = host;
        if (host != null) appCtx = host.getApplicationContext();
    }

    static void detachHost(Service host) {
        if (hostService == host) hostService = null;
    }

    static boolean handleStart(Service host, Intent intent) {
        if (!ReaderAccess.enabled(host)) {
            WifiShareService current = activeDelegate;
            return current != null && current.server != null && !current.server.isClosed();
        }
        hostService = host;
        if (host != null) appCtx = host.getApplicationContext();
        WifiShareService s = activeDelegate;
        if (s == null) {
            s = new WifiShareService();
            s.attachBaseContext(host);
            s.initServer();
            activeDelegate = s;
        }
        String d = intent == null ? null : intent.getStringExtra("dir");
        if (d != null) s.startDir = new File(d);
        if (s.startDir == null) s.startDir = Fm.internalRoot();
        boolean ok = s.server != null && !s.server.isClosed();
        writeState(host, ok ? s : null);
        return ok;
    }

    static void stopServer() {
        stopServer(hostService != null ? hostService : appCtx);
    }

    static void stopServer(Context c) {
        WifiShareService s = activeDelegate;
        activeDelegate = null;
        if (s != null) s.shutdownServer();
        writeState(c, null);
    }

    static Notification buildNotification(Context c) {
        WifiShareService s = activeDelegate;
        if (s != null) {
            s.channel();
            return s.build();
        }
        return null;
    }

    public static void start(Context c, File dir) {
        if (!ReaderAccess.enabled(c)) return;
        if (c != null) appCtx = c.getApplicationContext();
        Intent i = FileManagerServiceHost.buildIntent(c, FileManagerServiceHost.MODULE_WIFI, null)
                .putExtra("dir", dir.getAbsolutePath());
        FileManagerServiceHost.startModule(c, i);
    }

    public static void stop(Context c) {
        if (c != null) appCtx = c.getApplicationContext();
        writeState(c, null);
        Intent i = FileManagerServiceHost.buildIntent(c, FileManagerServiceHost.MODULE_WIFI, "stop");
        try {
            c.startService(i);
        } catch (Exception ignored) {
            stopServer(c);
            FileManagerServiceHost.stopModule(FileManagerServiceHost.MODULE_WIFI);
        }
    }

    private void initServer() {
        if (!ReaderAccess.enabled(this)) return;
        ip = localIp();
        code = String.format(Locale.US, "%06d", new SecureRandom().nextInt(1000000));
        for (int p = 8080; p <= 8090 && server == null; p++) {
            try {
                server = new ServerSocket(p);
                port = p;
            } catch (IOException ignored) {
            }
        }
        if (server != null) {
            pool = Executors.newFixedThreadPool(8);
            new Thread(new Runnable() {
                public void run() { acceptLoop(); }
            }, "WifiShare").start();
        }
    }

    private void shutdownServer() {
        try {
            if (server != null) server.close();
        } catch (Exception ignored) {
        }
        server = null;
        if (pool != null) {
            pool.shutdownNow();
            pool = null;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        initServer();
        channel();
        Notification n = build();
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, 1 /* DATA_SYNC */);
        else startForeground(ID, n);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "stop".equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        String d = intent == null ? null : intent.getStringExtra("dir");
        if (d != null) startDir = new File(d);
        if (startDir == null) startDir = Fm.internalRoot();
        return START_NOT_STICKY;
    }

    @Override
    public void onTimeout(int startId, int fgsType) {
        stopSelf();
    }

    @Override
    public void onDestroy() {
        try {
            if (server != null) server.close();
        } catch (Exception ignored) {
        }
        server = null;
        if (pool != null) {
            pool.shutdownNow();
            pool = null;
        }
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    // ----- Địa chỉ mạng -----

    static String localIp() {
        String best = null;
        try {
            for (Enumeration<NetworkInterface> en = NetworkInterface.getNetworkInterfaces(); en.hasMoreElements(); ) {
                NetworkInterface ni = en.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                String nm = ni.getName().toLowerCase(Locale.ROOT);
                for (Enumeration<InetAddress> ad = ni.getInetAddresses(); ad.hasMoreElements(); ) {
                    InetAddress a = ad.nextElement();
                    if (!(a instanceof Inet4Address) || !a.isSiteLocalAddress()) continue;
                    // Ưu tiên Wi-Fi (wlan) và điểm phát sóng (ap, swlan)
                    if (nm.startsWith("wlan") || nm.startsWith("ap") || nm.startsWith("swlan")) return a.getHostAddress();
                    if (best == null) best = a.getHostAddress();
                }
            }
        } catch (Exception ignored) {
        }
        return best;
    }

    /** "192 chấm 168 chấm 1 chấm 5, cổng 8080, mã 482913" để trình đọc đọc rõ từng phần. */
    public static String spoken() {
        return spoken(appCtx);
    }

    public static String spoken(Context c) {
        if (c != null) appCtx = c.getApplicationContext();
        WifiShareService s = activeDelegate != null ? activeDelegate : instance;
        if (s != null && s.ip != null) {
            return s.ip.replace(".", " chấm ") + ", hai chấm " + s.port + ", mã " + s.code.replaceAll("(.)", "$1 ").trim();
        }
        JSONObject o = readState(c);
        return o == null ? "" : o.optString("spoken", "");
    }

    // ----- Thông báo -----

    private void channel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Chép tệp qua Wi-Fi", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
    }

    @SuppressWarnings("deprecation")
    private Notification build() {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        int f = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        Intent stopI = FileManagerServiceHost.buildIntent(this, FileManagerServiceHost.MODULE_WIFI, "stop");
        PendingIntent stop = PendingIntent.getService(this, 5, stopI, f | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent open = PendingIntent.getActivity(this, 6, FmUri.launcherIntent(this, null, "wifi"), f | PendingIntent.FLAG_UPDATE_CURRENT);
        b.setSmallIcon(android.R.drawable.stat_sys_upload).setOngoing(true).setContentIntent(open)
                .setContentTitle("Đang mở chép tệp qua Wi-Fi")
                .setContentText(ip == null ? "Chưa kết nối Wi-Fi" : "Trên máy tính, mở: " + url())
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Dừng", stop);
        return b.build();
    }

    // =====================================================================
    //  MÁY CHỦ WEB NHỎ
    // =====================================================================

    private void acceptLoop() {
        ServerSocket ss = server;
        while (ss != null && !ss.isClosed()) {
            try {
                final Socket s = ss.accept();
                ExecutorService exec = pool;
                if (exec == null || exec.isShutdown()) {
                    try { s.close(); } catch (Exception ignored) {}
                    return;
                }
                try {
                    exec.execute(new Runnable() {
                        public void run() { handle(s); }
                    });
                } catch (Exception rejected) {
                    try { s.close(); } catch (Exception ignored) {}
                }
            } catch (IOException e) {
                return;
            }
        }
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') b.write(c);
            if (b.size() > 16384) throw new IOException("Dòng quá dài");
        }
        if (c == -1 && b.size() == 0) return null;
        return b.toString("UTF-8");
    }

    private static Map<String, String> query(String q) {
        Map<String, String> m = new HashMap<>();
        if (q == null) return m;
        for (String part : q.split("&")) {
            int i = part.indexOf('=');
            try {
                if (i > 0) m.put(URLDecoder.decode(part.substring(0, i), "UTF-8"), URLDecoder.decode(part.substring(i + 1), "UTF-8"));
            } catch (Exception ignored) {
            }
        }
        return m;
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    /** Chỉ cho phép đường dẫn nằm trong các ổ lưu trữ của máy. */
    private File allowed(String p) {
        if (p == null || p.length() == 0) return startDir != null ? startDir : Fm.internalRoot();
        File f = new File(p);
        for (Fm.Volume v : Fm.volumes(this)) if (Fm.inside(f, v.root)) return f;
        return null;
    }

    private void handle(Socket s) {
        try {
            s.setSoTimeout(60000);
            InputStream in = new BufferedInputStream(s.getInputStream(), 65536);
            OutputStream out = new BufferedOutputStream(s.getOutputStream(), 65536);
            String req = readLine(in);
            if (req == null) return;
            String[] parts = req.split(" ");
            if (parts.length < 2) return;
            String method = parts[0], target = parts[1];
            Map<String, String> headers = new HashMap<>();
            String line;
            while ((line = readLine(in)) != null && line.length() > 0) {
                int i = line.indexOf(':');
                if (i > 0) headers.put(line.substring(0, i).trim().toLowerCase(Locale.ROOT), line.substring(i + 1).trim());
            }
            String path = target, qs = null;
            int qi = target.indexOf('?');
            if (qi >= 0) {
                path = target.substring(0, qi);
                qs = target.substring(qi + 1);
            }
            Map<String, String> q = query(qs);
            if (!code.equals(q.get("k"))) {
                html(out, 403, "Cần mã", "<h1>Cần mã truy cập</h1><p>Hãy gõ đúng địa chỉ hiện trên điện thoại, gồm cả phần ?k= và mã 6 số.</p>");
                return;
            }
            File f = allowed(q.get("p"));
            if (f == null) {
                html(out, 403, "Không được phép", "<h1>Không được phép xem đường dẫn này</h1>");
                return;
            }
            if ("100-continue".equalsIgnoreCase(headers.get("expect"))) {
                out.write("HTTP/1.1 100 Continue\r\n\r\n".getBytes("UTF-8"));
                out.flush();
            }
            if ("POST".equals(method) && "/up".equals(path)) upload(in, out, headers, f);
            else if ("POST".equals(method) && "/mkdir".equals(path)) mkdir(in, out, headers, f);
            else if ("/dl".equals(path)) download(out, f);
            else if ("/zip".equals(path)) zipDir(out, f);
            else if (f.isDirectory()) listing(out, f, null);
            else download(out, f);
        } catch (Exception ignored) {
        } finally {
            try {
                s.close();
            } catch (Exception ignored) {
            }
        }
    }

    private void html(OutputStream out, int status, String title, String body) throws IOException {
        String page = "<!DOCTYPE html><html lang=\"vi\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><title>" + esc(title) + "</title>"
                + "<style>body{font-family:sans-serif;font-size:18px;max-width:900px;margin:20px auto;padding:0 12px}"
                + "li{margin:6px 0}a{color:#0645ad}.m{color:#555}form{margin:8px 0 16px}</style></head><body>"
                + body + "</body></html>";
        byte[] b = page.getBytes("UTF-8");
        String reason = status == 200 ? "OK" : status == 403 ? "Forbidden" : "Error";
        out.write(("HTTP/1.1 " + status + " " + reason + "\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: "
                + b.length + "\r\nConnection: close\r\nCache-Control: no-store\r\n\r\n").getBytes("UTF-8"));
        out.write(b);
        out.flush();
    }

    private String link(String route, File f) {
        return route + "?k=" + code + "&amp;p=" + enc(f.getAbsolutePath());
    }

    private void listing(OutputStream out, File dir, String msg) throws IOException {
        File[] l = dir.listFiles();
        if (l == null) l = new File[0];
        java.util.List<File> vis = new java.util.ArrayList<>();
        for (File x : l) if (!x.getName().startsWith(".")) vis.add(x);
        l = vis.toArray(new File[0]);
        final java.text.Collator col = java.text.Collator.getInstance(new Locale("vi"));
        Arrays.sort(l, new Comparator<File>() {
            public int compare(File a, File b) {
                if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                return col.compare(a.getName(), b.getName());
            }
        });
        String title = Fm.folderTitle(this, dir);
        StringBuilder b = new StringBuilder();
        b.append("<h1>").append(esc(title)).append("</h1>");
        if (msg != null) b.append("<p role=\"status\"><strong>").append(esc(msg)).append("</strong></p>");
        // Đường dẫn: từng cấp là một liên kết
        b.append("<nav aria-label=\"Đường dẫn\"><p>Đường dẫn: ");
        java.util.List<File> chain = new java.util.ArrayList<>();
        Fm.Volume v = Fm.volumeOf(this, dir);
        for (File x = dir; x != null; x = x.getParentFile()) {
            chain.add(x);
            if (v != null && Fm.canon(x).equals(Fm.canon(v.root))) break;
        }
        Collections.reverse(chain);
        for (int i = 0; i < chain.size(); i++) {
            File x = chain.get(i);
            if (i > 0) b.append(" › ");
            b.append("<a href=\"").append(link("/", x)).append("\">").append(esc(Fm.folderTitle(this, x))).append("</a>");
        }
        b.append("</p></nav>");
        b.append("<h2>Gửi tệp từ máy tính vào thư mục này</h2>")
                .append("<form method=\"post\" enctype=\"multipart/form-data\" action=\"").append(link("/up", dir)).append("\">")
                .append("<label>Chọn tệp (chọn được nhiều tệp) <input type=\"file\" name=\"f\" multiple></label> ")
                .append("<button type=\"submit\">Gửi lên điện thoại</button></form>");
        b.append("<h2>Tạo thư mục mới ở đây</h2>")
                .append("<form method=\"post\" action=\"").append(link("/mkdir", dir)).append("\">")
                .append("<label>Tên thư mục <input name=\"name\"></label> <button type=\"submit\">Tạo thư mục</button></form>");
        b.append("<p><a href=\"").append(link("/zip", dir)).append("\">Tải cả thư mục ").append(esc(title)).append(" dạng ZIP</a></p>");
        b.append("<h2>Nội dung, ").append(l.length).append(" mục</h2><ul>");
        File parent = dir.getParentFile();
        if (parent != null && allowed(parent.getAbsolutePath()) != null && !Fm.isVolumeRoot(this, dir)) {
            b.append("<li><a href=\"").append(link("/", parent)).append("\">Lên thư mục cha</a></li>");
        }
        for (File x : l) {
            b.append("<li>");
            if (x.isDirectory()) {
                String[] c = x.list();
                b.append("<a href=\"").append(link("/", x)).append("\">Thư mục ").append(esc(x.getName())).append("</a>")
                        .append(" <span class=\"m\">, ").append(c == null ? 0 : c.length).append(" mục</span>");
            } else {
                b.append("<a href=\"").append(link("/dl", x)).append("\" download>").append(esc(x.getName())).append("</a>")
                        .append(" <span class=\"m\">, ").append(esc(Fm.typeName(x))).append(", ").append(Fm.size(x.length()))
                        .append(", sửa ").append(Fm.date(x.lastModified())).append("</span>");
            }
            b.append("</li>");
        }
        b.append("</ul>");
        html(out, 200, title + " - Quản lý tệp", b.toString());
    }

    private void download(OutputStream out, File f) throws IOException {
        if (!f.isFile()) {
            html(out, 404, "Không có tệp", "<h1>Không tìm thấy tệp</h1>");
            return;
        }
        String name = f.getName();
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: " + Fm.mime(name) + "\r\nContent-Length: " + f.length()
                + "\r\nContent-Disposition: attachment; filename*=UTF-8''" + enc(name).replace("+", "%20")
                + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
        InputStream in = new FileInputStream(f);
        try {
            byte[] buf = new byte[262144];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } finally {
            in.close();
        }
        out.flush();
    }

    private void zipDir(OutputStream out, File dir) throws IOException {
        if (!dir.isDirectory()) {
            download(out, dir);
            return;
        }
        String name = Fm.folderTitle(this, dir) + ".zip";
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/zip\r\nContent-Disposition: attachment; filename*=UTF-8''"
                + enc(name).replace("+", "%20") + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
        ZipOutputStream zo = new ZipOutputStream(out);
        zipRec(zo, dir, dir.getName(), 0);
        zo.finish();
        out.flush();
    }

    private void zipRec(ZipOutputStream zo, File f, String name, int depth) throws IOException {
        if (depth > 64 || Fm.isSymlink(f)) return;
        if (f.isDirectory()) {
            zo.putNextEntry(new ZipEntry(name + "/"));
            zo.closeEntry();
            File[] l = f.listFiles();
            if (l != null) for (File c : l) zipRec(zo, c, name + "/" + c.getName(), depth + 1);
            return;
        }
        ZipEntry e = new ZipEntry(name);
        e.setTime(f.lastModified());
        zo.putNextEntry(e);
        InputStream in = new FileInputStream(f);
        try {
            byte[] buf = new byte[262144];
            int n;
            while ((n = in.read(buf)) > 0) zo.write(buf, 0, n);
        } finally {
            in.close();
        }
        zo.closeEntry();
    }

    private void mkdir(InputStream in, OutputStream out, Map<String, String> headers, File dir) throws IOException {
        int len = 0;
        try {
            len = Integer.parseInt(headers.get("content-length"));
        } catch (Exception ignored) {
        }
        byte[] body = new byte[Math.min(Math.max(len, 0), 4096)];
        int got = 0;
        while (got < body.length) {
            int n = in.read(body, got, body.length - got);
            if (n < 0) break;
            got += n;
        }
        String name = query(new String(body, 0, got, "UTF-8")).get("name");
        String msg;
        if (name == null || !Fm.validName(name.trim())) msg = "Tên thư mục không hợp lệ";
        else {
            File d = new File(dir, name.trim());
            msg = d.exists() ? "Đã có mục tên " + name : (d.mkdir() ? "Đã tạo thư mục " + name : "Không tạo được thư mục");
            if (d.isDirectory()) notifyApp(dir, 0);
        }
        listing(out, dir, msg);
    }

    /** Nhận tệp gửi lên (multipart/form-data), ghi thẳng ra đĩa, không giữ cả tệp trong bộ nhớ. */
    private void upload(InputStream in, OutputStream out, Map<String, String> headers, File dir) throws IOException {
        String ct = headers.get("content-type");
        int bi = ct == null ? -1 : ct.indexOf("boundary=");
        if (bi < 0 || !dir.isDirectory()) {
            listing(out, dir, "Không nhận được tệp");
            return;
        }
        String boundary = ct.substring(bi + 9).trim();
        int semi = boundary.indexOf(';');
        if (semi >= 0) boundary = boundary.substring(0, semi).trim();
        boundary = boundary.replace("\"", "").trim();
        if (boundary.isEmpty()) { listing(out, dir, "Dữ liệu gửi lên không hợp lệ"); return; }
        try {
            long len = Long.parseLong(headers.get("content-length"));
            if (dir.getUsableSpace() < len) {
                listing(out, dir, "Điện thoại không đủ chỗ trống");
                return;
            }
        } catch (Exception ignored) {
        }
        byte[] delim = ("\r\n--" + boundary).getBytes("UTF-8");
        String first = readLine(in);
        if (first == null || !first.startsWith("--" + boundary)) {
            listing(out, dir, "Dữ liệu gửi lên không hợp lệ");
            return;
        }
        int count = 0;
        StringBuilder names = new StringBuilder();
        while (true) {
            String fname = null, h;
            while ((h = readLine(in)) != null && h.length() > 0) {
                String low = h.toLowerCase(Locale.ROOT);
                int fi = low.indexOf("filename=\"");
                if (low.startsWith("content-disposition") && fi >= 0) {
                    int end = h.indexOf('"', fi + 10);
                    fname = end > fi ? h.substring(fi + 10, end) : null;
                }
            }
            if (h == null) break;
            OutputStream fo = null;
            File target = null, tmp = null;
            if (fname != null && fname.length() > 0) {
                fname = fname.substring(Math.max(fname.lastIndexOf('/'), fname.lastIndexOf('\\')) + 1);
                if (Fm.validName(fname)) {
                    target = Fm.unique(dir, fname);
                    tmp = new File(dir, "." + target.getName() + ".dangnhan");
                    fo = new BufferedOutputStream(new FileOutputStream(tmp), 262144);
                }
            }
            // Chép đến khi gặp ranh giới bằng bảng tiền tố KMP (không bỏ sót boundary trùng tiền tố)
            int[] lps = buildLps(delim);
            int m = 0, b;
            boolean found = false;
            boolean saved = false;
            try {
                while ((b = in.read()) != -1) {
                    while (m > 0 && b != (delim[m] & 0xff)) {
                        int next = lps[m - 1];
                        if (fo != null) fo.write(delim, 0, m - next);
                        m = next;
                    }
                    if (b == (delim[m] & 0xff)) {
                        if (++m == delim.length) {
                            found = true;
                            break;
                        }
                    } else {
                        if (fo != null) fo.write(b);
                    }
                }
                if (fo != null) {
                    fo.close();
                    fo = null;
                    if (found && tmp.renameTo(target)) {
                        saved = true;
                        count++;
                        if (names.length() < 300) names.append(names.length() > 0 ? ", " : "").append(target.getName());
                    }
                }
            } finally {
                if (fo != null) {
                    try { fo.close(); } catch (Exception ignored) {}
                }
                if (!saved && tmp != null && tmp.exists()) tmp.delete();
            }
            if (!found) break;
            int c1 = in.read(), c2 = in.read();
            if (c1 == '-' && c2 == '-') break; // hết
        }
        if (count > 0) {
            notifyApp(dir, count);
            try {
                android.media.MediaScannerConnection.scanFile(this, new String[]{dir.getAbsolutePath()}, null, null);
            } catch (Exception ignored) {
            }
        }
        listing(out, dir, count > 0 ? "Đã gửi " + count + " tệp lên điện thoại: " + names : "Chưa chọn tệp nào");
    }

    private static int[] buildLps(byte[] pat) {
        int[] lps = new int[pat.length];
        int len = 0;
        for (int i = 1; i < pat.length; i++) {
            while (len > 0 && pat[i] != pat[len]) len = lps[len - 1];
            if (pat[i] == pat[len]) len++;
            lps[i] = len;
        }
        return lps;
    }

    private void notifyApp(final File dir, final int count) {
        try {
            Context c = hostService != null ? hostService : this;
            Intent b = new Intent(ACTION_WIFI_RECEIVED);
            b.setPackage(c.getPackageName());
            b.putExtra("dir", dir.getAbsolutePath());
            b.putExtra("count", count);
            c.sendBroadcast(b);
        } catch (Exception ignored) {
        }
        main.post(new Runnable() {
            public void run() {
                if (listener != null) listener.onReceived(dir, count);
            }
        });
    }
}
