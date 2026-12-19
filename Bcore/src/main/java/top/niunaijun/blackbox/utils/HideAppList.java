package top.niunaijun.blackbox.utils;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.core.env.BEnvironment;

/**
 * Sembunyikan Aplikasi (mirip Hide My Applist) untuk ruang kloning.
 *
 * Untuk tiap salinan aplikasi, pengguna memilih aplikasi LAIN di ruang yang sama yang tidak
 * boleh terlihat olehnya (PackageManager pura-pura aplikasi itu tidak terpasang). Berguna
 * untuk privasi: aplikasi toko/dompet tidak perlu tahu aplikasi lain apa yang Anda kloning.
 *
 * Batasan sengaja: hanya aplikasi yang ada di dalam ruang kloning yang bisa dipilih. Daftar
 * ini tidak menyembunyikan Cloner itu sendiri maupun komponen sistem.
 */
public final class HideAppList {
    private static final long RECHECK_MS = 1500;

    private static volatile Set<String> sCache = Collections.emptySet();
    private static volatile long sCheckedAt;
    private static volatile long sFileStamp = -1;
    private static volatile String sCacheKey = "";

    private HideAppList() {
    }

    private static File file(int userId, String pkg) {
        File dir = new File(BEnvironment.getUserDir(userId), ".hma");
        dir.mkdirs();
        return new File(dir, String.valueOf(pkg));
    }

    // ---------- dipanggil dari aplikasi utama (layar pengaturan) ----------

    /** Paket yang disembunyikan dari salinan [pkg] di ruang [userId]. */
    public static Set<String> get(int userId, String pkg) {
        Set<String> out = new HashSet<>();
        File f = file(userId, pkg);
        if (!f.exists()) return out;
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (!line.isEmpty()) out.add(line);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    public static void set(int userId, String pkg, Set<String> hidden) {
        File f = file(userId, pkg);
        try {
            if (hidden == null || hidden.isEmpty()) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
                return;
            }
            StringBuilder sb = new StringBuilder();
            for (String s : hidden) {
                if (s != null && !s.trim().isEmpty()) sb.append(s.trim()).append('\n');
            }
            try (FileOutputStream out = new FileOutputStream(f, false)) {
                out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {
        }
    }

    // ---------- sembunyikan dari DAFTAR RUANG (tampilan aplikasi utama) ----------

    private static final String GRID_FILE = "_grid";

    /** Paket yang disembunyikan dari daftar/tampilan ruang [userId]. */
    public static Set<String> getGridHidden(int userId) {
        return get(userId, GRID_FILE);
    }

    public static void setGridHidden(int userId, Set<String> hidden) {
        set(userId, GRID_FILE, hidden);
    }

    // ---------- dipanggil di proses aplikasi salinan (hook PackageManager) ----------

    /** true bila [target] harus disembunyikan dari aplikasi yang sedang berjalan. */
    public static boolean isHidden(String target) {
        if (target == null) return false;
        try {
            String self = BActivityThread.getAppPackageName();
            if (self == null || self.equals(target)) return false;
            return load(BActivityThread.getUserId(), self).contains(target);
        } catch (Throwable e) {
            return false;
        }
    }

    private static Set<String> load(int userId, String self) {
        long now = System.currentTimeMillis();
        String key = userId + ":" + self;
        if (key.equals(sCacheKey) && now - sCheckedAt < RECHECK_MS) {
            return sCache;
        }
        File f = file(userId, self);
        long stamp = f.exists() ? f.lastModified() : 0;
        if (!key.equals(sCacheKey) || stamp != sFileStamp) {
            sCache = get(userId, self);
            sFileStamp = stamp;
            sCacheKey = key;
        }
        sCheckedAt = now;
        return sCache;
    }
}
