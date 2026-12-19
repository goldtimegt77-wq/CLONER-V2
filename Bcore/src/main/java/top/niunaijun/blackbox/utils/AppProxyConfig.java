package top.niunaijun.blackbox.utils;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.Authenticator;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.PasswordAuthentication;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import top.niunaijun.blackbox.core.env.BEnvironment;

/**
 * Proxy per aplikasi kloning (SOCKS5 / HTTP) milik pengguna sendiri.
 *
 * Disimpan per ruang + aplikasi, dan dipasang di proses aplikasi sebelum aplikasi mulai:
 * (1) ProxySelector Java + properti sistem untuk lalu lintas Java, dan
 * (2) hook native connect() (NetProxyHook) untuk soket native seperti Cronet, WebView dan library C/C++.
 * Keterbatasan: UDP (termasuk DNS biasa) tidak ikut diproxy; QUIC/HTTP3 ditolak agar aplikasi memakai TCP.
 */
public final class AppProxyConfig {
    /** Kunci proxy bawaan satu ruang (nama paket Android tidak bisa diawali garis bawah). */
    public static final String SPACE_KEY = "_space";
    public static final String TYPE_SOCKS5 = "SOCKS5";
    public static final String TYPE_HTTP = "HTTP";

    public static final class Config {
        public String type = TYPE_SOCKS5;
        public String host = "";
        public int port = 0;
        public String user = "";
        public String pass = "";
        /** Alamat IP proxy hasil resolusi (diisi saat apply); dipakai bersama oleh Java dan hook native. */
        volatile String ip;

        public boolean isValid() {
            return host != null && !host.trim().isEmpty() && port > 0 && port < 65536;
        }

        Proxy toProxy() {
            Proxy.Type t = TYPE_HTTP.equals(type) ? Proxy.Type.HTTP : Proxy.Type.SOCKS;
            // Alamat diresolusi bila bisa (dipanggil dari thread jaringan, bukan thread utama);
            // bila gagal, pakai alamat belum-resolusi agar library seperti OkHttp meresolusinya sendiri.
            InetSocketAddress addr = new InetSocketAddress(ip != null ? ip : host.trim(), port);
            if (addr.isUnresolved()) {
                addr = InetSocketAddress.createUnresolved(host.trim(), port);
            }
            return new Proxy(t, addr);
        }
    }

    private AppProxyConfig() {
    }

    private static File file(int userId, String pkg) {
        File dir = new File(BEnvironment.getUserDir(userId), ".proxy");
        dir.mkdirs();
        return new File(dir, String.valueOf(pkg));
    }

    // ---------- aplikasi utama ----------

    /** null bila belum diatur. */
    public static Config get(int userId, String pkg) {
        File f = file(userId, pkg);
        if (!f.exists()) return null;
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line = r.readLine();
            if (line == null) return null;
            String[] p = line.split("\t", -1);
            if (p.length < 5) return null;
            Config c = new Config();
            c.type = p[0];
            c.host = p[1];
            c.port = Integer.parseInt(p[2]);
            c.user = p[3];
            c.pass = p[4];
            return c.isValid() ? c : null;
        } catch (Throwable e) {
            return null;
        }
    }

    public static void set(int userId, String pkg, Config c) {
        File f = file(userId, pkg);
        try {
            if (c == null || !c.isValid()) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
                return;
            }
            String line = clean(c.type) + "\t" + clean(c.host.trim()) + "\t" + c.port + "\t"
                    + clean(c.user) + "\t" + clean(c.pass);
            try (FileOutputStream out = new FileOutputStream(f, false)) {
                out.write(line.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {
        }
    }

    // ---------- daftar proxy (untuk tombol "Ganti IP") ----------

    public static String getPoolText(int userId) {
        File f = file(userId, "_pool");
        if (!f.exists()) return "";
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
            return sb.toString();
        } catch (Throwable e) {
            return "";
        }
    }

    public static void setPoolText(int userId, String text) {
        File f = file(userId, "_pool");
        try {
            if (text == null || text.trim().isEmpty()) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
                return;
            }
            try (FileOutputStream out = new FileOutputStream(f, false)) {
                out.write(text.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {
        }
    }

    public static int getPoolIndex(int userId) {
        File f = file(userId, "_poolidx");
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            return Integer.parseInt(r.readLine().trim());
        } catch (Throwable e) {
            return 0;
        }
    }

    public static void setPoolIndex(int userId, int idx) {
        try (FileOutputStream out = new FileOutputStream(file(userId, "_poolidx"), false)) {
            out.write(String.valueOf(idx).getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
        }
    }

    /**
     * Format per baris: socks5://user:pass@host:port, http://host:port, host:port (SOCKS5),
     * atau host:port:user:pass (SOCKS5). Baris kosong atau diawali # diabaikan.
     */
    public static List<Config> parsePool(String text) {
        List<Config> out = new ArrayList<>();
        if (text == null) return out;
        for (String raw : text.split("\\r?\\n")) {
            String s = raw.trim();
            if (s.isEmpty() || s.startsWith("#")) continue;
            try {
                Config c = new Config();
                c.type = TYPE_SOCKS5;
                String lower = s.toLowerCase();
                int sch = s.indexOf("://");
                if (sch >= 0) {
                    if (lower.startsWith("http://") || lower.startsWith("https://")) c.type = TYPE_HTTP;
                    s = s.substring(sch + 3);
                }
                while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
                int at = s.lastIndexOf('@');
                if (at >= 0) {
                    String cred = s.substring(0, at);
                    s = s.substring(at + 1);
                    int col = cred.indexOf(':');
                    c.user = col >= 0 ? cred.substring(0, col) : cred;
                    c.pass = col >= 0 ? cred.substring(col + 1) : "";
                }
                String[] hp = s.split(":");
                if (hp.length == 2) {
                    c.host = hp[0].trim();
                    c.port = Integer.parseInt(hp[1].trim());
                } else if (hp.length == 4 && at < 0) {
                    c.host = hp[0].trim();
                    c.port = Integer.parseInt(hp[1].trim());
                    c.user = hp[2];
                    c.pass = hp[3];
                } else {
                    continue;
                }
                if (c.isValid()) out.add(c);
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace("\t", " ").replace("\n", " ").replace("\r", " ");
    }

    /** Uji proxy: ambil IP publik lewat proxy. Jalankan di thread latar. */
    public static String testPublicIp(Config c) throws IOException {
        Authenticator.setDefault(authenticatorFor(c));
        HttpURLConnection conn = (HttpURLConnection) new URL("https://api.ipify.org")
                .openConnection(c.toProxy());
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
            String ip = r.readLine();
            return ip == null ? "" : ip.trim();
        } finally {
            conn.disconnect();
        }
    }

    // ---------- proses aplikasi kloning ----------

    /** Dipanggil sebelum aplikasi kloning berjalan. Tanpa konfigurasi: tidak mengubah apa pun. */
    public static void apply(int userId, String pkg) {
        Config own = get(userId, pkg);
        final Config c = own != null ? own : get(userId, SPACE_KEY);
        if (c == null) return;
        // Resolusi sekali di thread terpisah; hasilnya dipakai Java dan hook native agar alamat proxy sama.
        c.ip = resolveIp(c.host);
        try {
            final boolean socks = !TYPE_HTTP.equals(c.type);

            if (socks) {
                System.setProperty("socksProxyHost", c.host.trim());
                System.setProperty("socksProxyPort", String.valueOf(c.port));
            } else {
                System.setProperty("http.proxyHost", c.host.trim());
                System.setProperty("http.proxyPort", String.valueOf(c.port));
                System.setProperty("https.proxyHost", c.host.trim());
                System.setProperty("https.proxyPort", String.valueOf(c.port));
            }
            Authenticator.setDefault(authenticatorFor(c));

            ProxySelector.setDefault(new ProxySelector() {
                private volatile Proxy cached;

                private Proxy proxy() {
                    Proxy p = cached;
                    if (p == null) {
                        p = c.toProxy();
                        cached = p;
                    }
                    return p;
                }

                @Override
                public List<Proxy> select(URI uri) {
                    String host = uri == null ? null : uri.getHost();
                    if (host == null || isLocal(host)) {
                        return Collections.singletonList(Proxy.NO_PROXY);
                    }
                    return Collections.singletonList(proxy());
                }

                @Override
                public void connectFailed(URI uri, SocketAddress sa, IOException ioe) {
                    // Sengaja tidak jatuh ke koneksi langsung agar IP asli tidak bocor.
                }
            });
        } catch (Throwable ignored) {
        }
        applyNative(c);
    }

    /**
     * Pasang hook native connect() supaya soket native (Cronet, WebView, C/C++) ikut lewat proxy.
     * Bila alamat proxy tidak bisa diresolusi, koneksi sengaja diarahkan ke tujuan yang pasti
     * ditolak (127.0.0.1:1) sehingga tidak ada lalu lintas yang keluar dengan IP asli HP.
     */
    private static void applyNative(Config c) {
        try {
            String ip = c.ip;
            int port = c.port;
            if (ip == null) {
                ip = "127.0.0.1";
                port = 1;
            }
            top.niunaijun.blackbox.core.NativeCore.setNetProxy(
                    TYPE_HTTP.equals(c.type) ? 1 : 0, ip, port,
                    c.user == null ? "" : c.user, c.pass == null ? "" : c.pass);
        } catch (Throwable ignored) {
        }
    }

    private static String resolveIp(String host) {
        final String h = host == null ? "" : host.trim();
        if (h.isEmpty()) return null;
        if (h.matches("[0-9.]+") || h.indexOf(':') >= 0) return h;
        final String[] out = new String[1];
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    out[0] = InetAddress.getByName(h).getHostAddress();
                } catch (Throwable ignored) {
                }
            }
        }, "proxy-resolve");
        t.setDaemon(true);
        t.start();
        try {
            t.join(4000);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        return out[0];
    }

    private static boolean isLocal(String host) {
        return "localhost".equalsIgnoreCase(host) || host.startsWith("127.") || "::1".equals(host)
                || "[::1]".equals(host);
    }

    private static Authenticator authenticatorFor(final Config c) {
        if (c.user == null || c.user.isEmpty()) {
            return new Authenticator() {
                @Override
                protected PasswordAuthentication getPasswordAuthentication() {
                    return null;
                }
            };
        }
        return new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(c.user, (c.pass == null ? "" : c.pass).toCharArray());
            }
        };
    }
}
