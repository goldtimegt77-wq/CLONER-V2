package top.niunaijun.blackbox.utils;

/**
 * Dulu kelas ini memasang UncaughtExceptionHandler yang hanya mengubah stack trace lalu
 * MENELAN exception (tidak meneruskan ke handler asli). Akibatnya error di thread utama
 * membuat aplikasi membeku tanpa force close dan saling menimpa handler lain.
 * Sekarang sengaja tidak melakukan apa-apa; penanganan crash ada di CrashMonitor.
 */
public class StackTraceFilter {
    public static void install() {
        // sengaja kosong
    }
}
