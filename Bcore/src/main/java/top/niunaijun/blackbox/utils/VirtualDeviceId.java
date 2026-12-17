package top.niunaijun.blackbox.utils;

import android.os.Build;
import android.os.Bundle;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.core.env.BEnvironment;

/** ID virtual yang tetap, berbeda untuk tiap kombinasi ruang + aplikasi. */
public final class VirtualDeviceId {
    private static final String TAG = "VirtualDeviceId";
    private static Info sInfo;

    /** Kumpulan ID satu salinan aplikasi, dipakai layar "Info Perangkat Virtual". */
    public static final class Info {
        public final String imei1;
        public final String imei2;
        public final String meid;
        public final String imsi;
        public final String serial;
        public final String androidId;
        /** false = pemalsuan ID dimatikan, aplikasi melihat ID asli HP. */
        public final boolean enabled;
        /** Model dan merek buatan sendiri; null bila tidak diubah. */
        public final String model;
        public final String brand;

        Info(String seed, Properties cfg) {
            imei1 = pick(cfg, "imei1", deriveImei(seed, 0));
            imei2 = pick(cfg, "imei2", deriveImei(seed, 1));
            meid = pick(cfg, "meid", hex(seed, "meid", 14));
            imsi = pick(cfg, "imsi", digits(seed, "imsi", 15));
            serial = pick(cfg, "serial", hex(seed, "serial", 16));
            androidId = pick(cfg, "android_id", hex(seed, "android_id", 16));
            enabled = !"false".equals(cfg.getProperty("enabled"));
            model = pick(cfg, "model", null);
            brand = pick(cfg, "brand", null);
        }
    }

    private static String pick(Properties cfg, String key, String fallback) {
        String v = cfg.getProperty(key);
        return (v == null || v.trim().isEmpty()) ? fallback : v.trim();
    }

    // ---------- berkas benih & pengaturan ----------

    private static File seedFile(int userId, String pkg) {
        File dir = new File(BEnvironment.getUserDir(userId), ".vdevice");
        dir.mkdirs();
        return new File(dir, String.valueOf(pkg));
    }

    private static File cfgFile(int userId, String pkg) {
        File dir = new File(BEnvironment.getUserDir(userId), ".vdevice/cfg");
        dir.mkdirs();
        return new File(dir, String.valueOf(pkg));
    }

    /** Baca benih ID dari berkas; buat baru dan simpan jika belum ada. */
    private static String readSeed(int userId, String pkg) {
        // Kunci file supaya beberapa proses aplikasi tidak membuat ID berbeda
        try (RandomAccessFile file = new RandomAccessFile(seedFile(userId, pkg), "rw")) {
            file.getChannel().lock();
            String value = file.readLine();
            if (value == null || value.length() != 32) {
                value = UUID.randomUUID().toString().replace("-", "");
                file.setLength(0);
                file.seek(0);
                file.writeBytes(value);
            }
            return value;
        } catch (Exception e) {
            Slog.w(TAG, "Gagal menyimpan ID: " + e.getMessage());
            return userId + ":" + pkg; // cadangan, tetap berbeda per salinan
        }
    }

    private static Properties readCfg(int userId, String pkg) {
        Properties p = new Properties();
        File f = cfgFile(userId, pkg);
        if (f.exists()) {
            try (FileInputStream in = new FileInputStream(f)) {
                p.load(in);
            } catch (Exception e) {
                Slog.w(TAG, "Gagal membaca pengaturan ID: " + e.getMessage());
            }
        }
        return p;
    }

    private static void writeCfg(int userId, String pkg, Properties p) {
        try (FileOutputStream out = new FileOutputStream(cfgFile(userId, pkg))) {
            p.store(out, null);
        } catch (Exception e) {
            Slog.w(TAG, "Gagal menyimpan pengaturan ID: " + e.getMessage());
        }
    }

    private static void putOrRemove(Properties p, String key, String value) {
        if (value == null || value.trim().isEmpty()) {
            p.remove(key);
        } else {
            p.setProperty(key, value.trim());
        }
    }

    /** Dipakai di dalam proses aplikasi salinan; dimuat sekali per proses. */
    private static synchronized Info current() {
        if (sInfo == null) {
            sInfo = infoFor(BActivityThread.getUserId(), BActivityThread.getAppPackageName());
        }
        return sInfo;
    }

    // ---------- dipanggil dari aplikasi utama (layar Info Perangkat) ----------

    /** ID yang berlaku untuk salinan [pkg] di ruang [userId]. */
    public static Info infoFor(int userId, String pkg) {
        return new Info(readSeed(userId, pkg), readCfg(userId, pkg));
    }

    /** Isi IMEI sendiri. Aplikasi salinan harus dihentikan agar proses barunya membacanya. */
    public static void setImei(int userId, String pkg, String imei1, String imei2) {
        Properties p = readCfg(userId, pkg);
        putOrRemove(p, "imei1", imei1);
        putOrRemove(p, "imei2", imei2);
        writeCfg(userId, pkg, p);
    }

    /** Matikan/nyalakan pemalsuan ID. Bila mati, aplikasi melihat ID asli HP. */
    public static void setEnabled(int userId, String pkg, boolean enabled) {
        Properties p = readCfg(userId, pkg);
        p.setProperty("enabled", enabled ? "true" : "false");
        writeCfg(userId, pkg, p);
    }

    /** Ubah model dan merek HP yang dilihat aplikasi. Kosong/null = kembali ke asli. */
    public static void setBuild(int userId, String pkg, String model, String brand) {
        Properties p = readCfg(userId, pkg);
        putOrRemove(p, "model", model);
        putOrRemove(p, "brand", model == null || model.trim().isEmpty() ? null : brand);
        writeCfg(userId, pkg, p);
    }

    /**
     * Menyamakan IMEI/MEID/IMSI/nomor seri/Android ID untuk SEMUA aplikasi di satu ruang,
     * seolah-olah satu ruang itu benar-benar satu HP (satu set ID untuk semua aplikasi di
     * dalamnya), bukan beda-beda tiap aplikasi seperti bawaan aplikasi ini. Model dan merek
     * HP, serta status aktif/mati pemalsuan ID tiap aplikasi, tidak ikut diubah di sini.
     */
    public static void applyRoomIdentity(int userId, List<String> packages) {
        String seed = UUID.randomUUID().toString().replace("-", "");
        String imei1 = deriveImei(seed, 0);
        String imei2 = deriveImei(seed, 1);
        String meid = hex(seed, "meid", 14);
        String imsi = digits(seed, "imsi", 15);
        String serial = hex(seed, "serial", 16);
        String androidId = hex(seed, "android_id", 16);
        for (String pkg : packages) {
            Properties p = readCfg(userId, pkg);
            p.setProperty("imei1", imei1);
            p.setProperty("imei2", imei2);
            p.setProperty("meid", meid);
            p.setProperty("imsi", imsi);
            p.setProperty("serial", serial);
            p.setProperty("android_id", androidId);
            writeCfg(userId, pkg, p);
        }
    }

    /** Buang ID lama dan IMEI buatan sendiri; ID baru dibuat otomatis saat dibaca berikutnya. */
    public static void regenerate(int userId, String pkg) {
        File file = seedFile(userId, pkg);
        if (file.exists() && !file.delete()) {
            Slog.w(TAG, "Gagal menghapus ID lama: " + file);
        }
        Properties p = readCfg(userId, pkg);
        for (String key : new String[]{"imei1", "imei2", "meid", "imsi", "serial", "android_id"}) {
            p.remove(key);
        }
        writeCfg(userId, pkg, p);
    }

    /** 15 digit angka dan lolos pemeriksaan Luhn. */
    public static boolean isValidImei(String imei) {
        if (imei == null || !imei.matches("\\d{15}")) return false;
        int sum = 0;
        for (int i = 0; i < 15; i++) {
            int d = imei.charAt(14 - i) - '0';
            if (i % 2 == 1) d = d * 2 > 9 ? d * 2 - 9 : d * 2;
            sum += d;
        }
        return sum % 10 == 0;
    }

    // ---------- dipakai di dalam proses aplikasi salinan ----------

    public static boolean isEnabled() { return current().enabled; }

    public static String androidId() { return current().androidId; }

    public static String serial() { return current().serial; }

    public static String meid() { return current().meid; }

    public static String subscriberId() { return current().imsi; }

    /** Slot 0 = IMEI 1, slot lain = IMEI 2. */
    public static String imei(int slot) { return slot <= 0 ? current().imei1 : current().imei2; }

    /** Mengganti hasil Settings.Secure.ANDROID_ID di dalam aplikasi salinan. */
    public static Object patchSettingsResult(Object[] args, Object result) {
        if (args == null || !(result instanceof Bundle)
                || BActivityThread.getAppPackageName() == null || !isEnabled()) {
            return result;
        }
        // Posisi parameter "call" di IContentProvider berbeda-beda antar versi Android
        // (ada tidaknya callingPkg/attributionTag), jadi cukup cari kunci "android_id"
        // di mana pun posisinya, tanpa bergantung pada parameter yang mendahuluinya.
        for (Object arg : args) {
            if ("android_id".equals(arg)) {
                Bundle copy = new Bundle((Bundle) result);
                copy.putString("value", androidId());
                return copy;
            }
        }
        return result;
    }

    /**
     * Ganti Build.MODEL/BRAND/MANUFACTURER di proses aplikasi salinan bila pengguna
     * mengaturnya. Dipanggil sebelum aplikasi dibuat. Tidak semua aplikasi terpengaruh
     * (sebagian membaca sifat sistem langsung).
     */
    public static void applyBuildSpoof(int userId, String pkg) {
        Properties p = readCfg(userId, pkg);
        String model = pick(p, "model", null);
        if (model == null) return;
        String brand = pick(p, "brand", null);
        setBuildField("MODEL", model);
        if (brand != null) {
            setBuildField("BRAND", brand);
            setBuildField("MANUFACTURER", brand);
        }
    }

    private static void setBuildField(String name, String value) {
        try {
            Field f = Build.class.getDeclaredField(name);
            f.setAccessible(true);
            f.set(null, value);
        } catch (Throwable t) {
            Slog.w(TAG, "Gagal mengubah Build." + name + ": " + t.getMessage());
        }
    }

    // ---------- pembuatan ID dari benih ----------

    private static byte[] hash(String seed, String kind) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest((seed + ":" + kind).getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(String seed, String kind, int length) {
        StringBuilder sb = new StringBuilder();
        for (byte b : hash(seed, kind)) sb.append(String.format("%02x", b & 0xff));
        return sb.substring(0, length);
    }

    private static String digits(String seed, String kind, int length) {
        byte[] h = hash(seed, kind);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < length; i++) sb.append((h[i] & 0xff) % 10);
        return sb.toString();
    }

    /** 15 digit dengan digit pemeriksa Luhn. */
    private static String deriveImei(String seed, int slot) {
        String body = digits(seed, "imei" + slot, 14);
        int sum = 0;
        for (int i = 0; i < 14; i++) {
            int d = body.charAt(i) - '0';
            if (i % 2 == 1) d = d * 2 > 9 ? d * 2 - 9 : d * 2;
            sum += d;
        }
        return body + (10 - sum % 10) % 10;
    }
}
