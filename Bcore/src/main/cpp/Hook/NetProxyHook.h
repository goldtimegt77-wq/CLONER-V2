#ifndef BLACKBOX_NETPROXYHOOK_H
#define BLACKBOX_NETPROXYHOOK_H

#ifndef NETPROXY_HOST_TEST
#include <jni.h>
#endif

// Mengalihkan koneksi TCP keluar (connect) lewat proxy SOCKS5 / HTTP CONNECT di level libc,
// sehingga soket native (Cronet, WebView, library C/C++) ikut memakai proxy.
// Aktif HANYA bila Java memanggil NativeCore.setNetProxy(); tanpa itu tidak ada yang berubah.
namespace NetProxyHook {
// type: 0 = SOCKS5, 1 = HTTP CONNECT. hostIp harus berupa alamat IP (bukan nama host).
bool enable(int type, const char *hostIp, int port, const char *user, const char *pass);
#ifndef NETPROXY_HOST_TEST
void jniSetNetProxy(JNIEnv *env, jclass clazz, jint type, jstring hostIp, jint port, jstring user,
                    jstring pass);
#endif
}

#endif
