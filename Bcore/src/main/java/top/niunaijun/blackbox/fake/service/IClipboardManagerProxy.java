package top.niunaijun.blackbox.fake.service;

import android.content.ClipData;
import android.content.Context;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import black.android.content.BRIClipboardStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;

/**
 * Mengaitkan ClipboardManager (salin-tempel) supaya terpisah per ruang. Tanpa ini, teks
 * yang disalin di satu ruang bisa tertempel ke ruang lain atau ke HP utama, karena
 * clipboard Android aslinya satu untuk seluruh HP.
 *
 * Catatan batasan: hanya teks biasa yang disimpan persisten per ruang (kasus yang paling
 * sering dipakai, misal nomor pesanan atau alamat). Isi salin-tempel berupa gambar/berkas
 * tetap berjalan tapi hanya tersimpan selama aplikasi itu berjalan di proses yang sama.
 */
public class IClipboardManagerProxy extends BinderInvocationStub {

    // Clip tersimpan per ruang (userId), supaya tidak ada yang bocor ke ruang lain.
    private static final Map<Integer, ClipData> sClipByUser = new ConcurrentHashMap<>();

    public IClipboardManagerProxy() {
        super(BRServiceManager.get().getService(Context.CLIPBOARD_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRIClipboardStub.get().asInterface(BRServiceManager.get().getService(Context.CLIPBOARD_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.CLIPBOARD_SERVICE);
    }

    private static int currentUserId() {
        return BActivityThread.getUserId();
    }

    private static ClipData findClipData(Object[] args) {
        if (args == null) return null;
        for (Object arg : args) {
            if (arg instanceof ClipData) return (ClipData) arg;
        }
        return null;
    }

    @ProxyMethod("setPrimaryClip")
    public static class SetPrimaryClip extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            ClipData clip = findClipData(args);
            if (clip == null) {
                sClipByUser.remove(currentUserId());
            } else {
                sClipByUser.put(currentUserId(), clip);
            }
            return null;
        }
    }

    @ProxyMethod("getPrimaryClip")
    public static class GetPrimaryClip extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return sClipByUser.get(currentUserId());
        }
    }

    @ProxyMethod("getPrimaryClipDescription")
    public static class GetPrimaryClipDescription extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            ClipData clip = sClipByUser.get(currentUserId());
            return clip == null ? null : clip.getDescription();
        }
    }

    @ProxyMethod("hasPrimaryClip")
    public static class HasPrimaryClip extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return sClipByUser.get(currentUserId()) != null;
        }
    }

    @ProxyMethod("hasClipboardText")
    public static class HasClipboardText extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            ClipData clip = sClipByUser.get(currentUserId());
            if (clip == null || clip.getItemCount() == 0) return false;
            CharSequence text = clip.getItemAt(0).getText();
            return text != null && text.length() > 0;
        }
    }

    @ProxyMethod("clearPrimaryClip")
    public static class ClearPrimaryClip extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            sClipByUser.remove(currentUserId());
            return null;
        }
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }
}
