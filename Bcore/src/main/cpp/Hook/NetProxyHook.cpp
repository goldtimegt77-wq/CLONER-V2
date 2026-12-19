#include "NetProxyHook.h"

#include <arpa/inet.h>
#include <errno.h>
#include <fcntl.h>
#include <netinet/in.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <sys/types.h>
#include <unistd.h>

#include <atomic>
#include <mutex>
#include <string>

#ifdef NETPROXY_HOST_TEST
#define NP_LOG(...) fprintf(stderr, __VA_ARGS__)
#include <stdio.h>
#else
#include "Log.h"
#include "xdl.h"
#include "Dobby/dobby.h"
#define NP_LOG(...) ALOGD(__VA_ARGS__)
#endif

namespace {

struct ProxyCfg {
    int type = 0;  // 0 SOCKS5, 1 HTTP
    sockaddr_storage addr;
    socklen_t addrLen = 0;
    int family = AF_INET;
    std::string user;
    std::string pass;
};

ProxyCfg g_cfg;
std::atomic<bool> g_on{false};
std::once_flag g_hookOnce;
bool g_hookOk = false;

int (*orig_connect)(int, const sockaddr *, socklen_t) = nullptr;

int realConnect(int fd, const sockaddr *a, socklen_t l) {
    return orig_connect ? orig_connect(fd, a, l) : ::connect(fd, a, l);
}

bool sendAll(int fd, const void *buf, size_t n) {
    const char *p = static_cast<const char *>(buf);
    while (n > 0) {
        ssize_t w = ::send(fd, p, n, MSG_NOSIGNAL);
        if (w < 0) {
            if (errno == EINTR) continue;
            return false;
        }
        p += w;
        n -= static_cast<size_t>(w);
    }
    return true;
}

bool recvAll(int fd, void *buf, size_t n) {
    char *p = static_cast<char *>(buf);
    while (n > 0) {
        ssize_t r = ::recv(fd, p, n, 0);
        if (r < 0) {
            if (errno == EINTR) continue;
            return false;
        }
        if (r == 0) return false;
        p += r;
        n -= static_cast<size_t>(r);
    }
    return true;
}

std::string b64(const std::string &in) {
    static const char *T = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    std::string out;
    size_t i = 0;
    while (i + 2 < in.size()) {
        unsigned v = ((unsigned char) in[i] << 16) | ((unsigned char) in[i + 1] << 8) |
                     (unsigned char) in[i + 2];
        out += T[v >> 18];
        out += T[(v >> 12) & 63];
        out += T[(v >> 6) & 63];
        out += T[v & 63];
        i += 3;
    }
    if (i + 1 == in.size()) {
        unsigned v = (unsigned char) in[i] << 16;
        out += T[v >> 18];
        out += T[(v >> 12) & 63];
        out += "==";
    } else if (i + 2 == in.size()) {
        unsigned v = ((unsigned char) in[i] << 16) | ((unsigned char) in[i + 1] << 8);
        out += T[v >> 18];
        out += T[(v >> 12) & 63];
        out += T[(v >> 6) & 63];
        out += '=';
    }
    return out;
}

// Tujuan sebagai (atyp, bytes, port). v4-mapped diubah menjadi IPv4.
struct Dest {
    int atyp = 1;  // 1 = IPv4, 4 = IPv6
    unsigned char ip[16];
    int ipLen = 4;
    unsigned short port = 0;  // host order
};

bool parseDest(const sockaddr *sa, Dest &d) {
    if (sa->sa_family == AF_INET) {
        const sockaddr_in *s = reinterpret_cast<const sockaddr_in *>(sa);
        d.atyp = 1;
        d.ipLen = 4;
        memcpy(d.ip, &s->sin_addr, 4);
        d.port = ntohs(s->sin_port);
        return true;
    }
    if (sa->sa_family == AF_INET6) {
        const sockaddr_in6 *s = reinterpret_cast<const sockaddr_in6 *>(sa);
        d.port = ntohs(s->sin6_port);
        if (IN6_IS_ADDR_V4MAPPED(&s->sin6_addr)) {
            d.atyp = 1;
            d.ipLen = 4;
            memcpy(d.ip, &s->sin6_addr.s6_addr[12], 4);
        } else {
            d.atyp = 4;
            d.ipLen = 16;
            memcpy(d.ip, &s->sin6_addr, 16);
        }
        return true;
    }
    return false;
}

bool socks5(int fd, const Dest &d) {
    const bool auth = !g_cfg.user.empty();
    unsigned char hello[4] = {5, 1, 0, 0};
    size_t helloLen = 3;
    if (auth) {
        hello[1] = 2;
        hello[2] = 0;
        hello[3] = 2;
        helloLen = 4;
    }
    if (!sendAll(fd, hello, helloLen)) return false;
    unsigned char rep[2];
    if (!recvAll(fd, rep, 2) || rep[0] != 5) return false;
    if (rep[1] == 2) {
        if (!auth) return false;
        std::string msg;
        msg += (char) 1;
        msg += (char) g_cfg.user.size();
        msg += g_cfg.user;
        msg += (char) g_cfg.pass.size();
        msg += g_cfg.pass;
        if (g_cfg.user.size() > 255 || g_cfg.pass.size() > 255) return false;
        if (!sendAll(fd, msg.data(), msg.size())) return false;
        unsigned char ar[2];
        if (!recvAll(fd, ar, 2) || ar[1] != 0) return false;
    } else if (rep[1] != 0) {
        return false;
    }
    unsigned char req[4 + 16 + 2];
    size_t n = 0;
    req[n++] = 5;
    req[n++] = 1;
    req[n++] = 0;
    req[n++] = (unsigned char) d.atyp;
    memcpy(req + n, d.ip, d.ipLen);
    n += d.ipLen;
    req[n++] = (unsigned char) (d.port >> 8);
    req[n++] = (unsigned char) (d.port & 0xff);
    if (!sendAll(fd, req, n)) return false;
    unsigned char head[4];
    if (!recvAll(fd, head, 4) || head[0] != 5 || head[1] != 0) return false;
    size_t rest = 0;
    if (head[3] == 1) rest = 4 + 2;
    else if (head[3] == 4) rest = 16 + 2;
    else if (head[3] == 3) {
        unsigned char l;
        if (!recvAll(fd, &l, 1)) return false;
        rest = l + 2;
    } else return false;
    unsigned char sink[300];
    if (rest > sizeof(sink)) return false;
    return recvAll(fd, sink, rest);
}

bool httpConnect(int fd, const Dest &d) {
    char ipStr[INET6_ADDRSTRLEN] = {0};
    inet_ntop(d.atyp == 1 ? AF_INET : AF_INET6, d.ip, ipStr, sizeof(ipStr));
    std::string host = d.atyp == 1 ? std::string(ipStr) : "[" + std::string(ipStr) + "]";
    std::string target = host + ":" + std::to_string(d.port);
    std::string req = "CONNECT " + target + " HTTP/1.1\r\nHost: " + target + "\r\n";
    if (!g_cfg.user.empty()) {
        req += "Proxy-Authorization: Basic " + b64(g_cfg.user + ":" + g_cfg.pass) + "\r\n";
    }
    req += "\r\n";
    if (!sendAll(fd, req.data(), req.size())) return false;
    // Baca byte demi byte sampai CRLFCRLF supaya tidak menelan data tujuan.
    std::string resp;
    char c;
    while (resp.size() < 8192) {
        if (!recvAll(fd, &c, 1)) return false;
        resp += c;
        size_t n = resp.size();
        if (n >= 4 && resp.compare(n - 4, 4, "\r\n\r\n") == 0) break;
    }
    // "HTTP/1.x 200 ..."
    return resp.size() > 12 && resp.compare(0, 5, "HTTP/") == 0 && resp.compare(9, 3, "200") == 0;
}

bool isPrivateOrLoopback(const Dest &d) {
    if (d.atyp == 1) {
        unsigned a = d.ip[0], b = d.ip[1];
        if (a == 127 || a == 10 || a == 0) return true;
        if (a == 192 && b == 168) return true;
        if (a == 172 && b >= 16 && b <= 31) return true;
        if (a == 169 && b == 254) return true;
        return false;
    }
    static const unsigned char lo[16] = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1};
    if (memcmp(d.ip, lo, 16) == 0) return true;
    if ((d.ip[0] & 0xfe) == 0xfc) return true;                       // fc00::/7
    if (d.ip[0] == 0xfe && (d.ip[1] & 0xc0) == 0x80) return true;    // fe80::/10
    return false;
}

bool isProxyItself(const Dest &d) {
    Dest p;
    if (!parseDest(reinterpret_cast<const sockaddr *>(&g_cfg.addr), p)) return false;
    return p.atyp == d.atyp && p.port == d.port && memcmp(p.ip, d.ip, d.ipLen) == 0;
}

int tunnelConnect(int fd, const Dest &d) {
    int oldFlags = fcntl(fd, F_GETFL, 0);
    timeval oldSnd{}, oldRcv{};
    socklen_t tl = sizeof(timeval);
    getsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &oldSnd, &tl);
    tl = sizeof(timeval);
    getsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &oldRcv, &tl);

    if (oldFlags >= 0 && (oldFlags & O_NONBLOCK)) fcntl(fd, F_SETFL, oldFlags & ~O_NONBLOCK);
    timeval to{15, 0};
    setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &to, sizeof(to));
    setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &to, sizeof(to));

    int fdFamily = AF_INET;
    {
        int dom = 0;
        socklen_t dl = sizeof(dom);
        if (getsockopt(fd, SOL_SOCKET, SO_DOMAIN, &dom, &dl) == 0) fdFamily = dom;
    }

    int result = -1;
    int savedErrno = ECONNREFUSED;
    do {
        sockaddr_storage target;
        socklen_t targetLen = g_cfg.addrLen;
        memcpy(&target, &g_cfg.addr, sizeof(target));
        if (g_cfg.family == AF_INET && fdFamily == AF_INET6) {
            sockaddr_in6 m;
            memset(&m, 0, sizeof(m));
            m.sin6_family = AF_INET6;
            m.sin6_port = reinterpret_cast<sockaddr_in *>(&g_cfg.addr)->sin_port;
            m.sin6_addr.s6_addr[10] = 0xff;
            m.sin6_addr.s6_addr[11] = 0xff;
            memcpy(&m.sin6_addr.s6_addr[12], &reinterpret_cast<sockaddr_in *>(&g_cfg.addr)->sin_addr, 4);
            memcpy(&target, &m, sizeof(m));
            targetLen = sizeof(m);
        } else if (g_cfg.family == AF_INET6 && fdFamily == AF_INET) {
            savedErrno = ENETUNREACH;
            break;
        }
        if (realConnect(fd, reinterpret_cast<sockaddr *>(&target), targetLen) != 0) {
            savedErrno = errno;
            break;
        }
        bool ok = g_cfg.type == 1 ? httpConnect(fd, d) : socks5(fd, d);
        if (!ok) {
            savedErrno = ECONNREFUSED;
            break;
        }
        result = 0;
    } while (false);

    setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &oldSnd, sizeof(oldSnd));
    setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &oldRcv, sizeof(oldRcv));
    if (oldFlags >= 0 && (oldFlags & O_NONBLOCK)) fcntl(fd, F_SETFL, oldFlags);
    if (result != 0) errno = savedErrno;
    return result;
}

int new_connect(int fd, const sockaddr *addr, socklen_t len) {
    if (!g_on.load(std::memory_order_acquire) || addr == nullptr) return realConnect(fd, addr, len);
    Dest d;
    if (!parseDest(addr, d)) return realConnect(fd, addr, len);  // AF_UNIX dll.
    if (isProxyItself(d)) return realConnect(fd, addr, len);
#ifndef NETPROXY_HOST_TEST
    if (isPrivateOrLoopback(d)) return realConnect(fd, addr, len);
#endif
    int type = 0;
    socklen_t tl = sizeof(type);
    if (getsockopt(fd, SOL_SOCKET, SO_TYPE, &type, &tl) != 0) return realConnect(fd, addr, len);
    if (type == SOCK_STREAM) return tunnelConnect(fd, d);
    if (type == SOCK_DGRAM && d.port == 443) {
        // QUIC/HTTP3 lewat UDP tidak bisa diproxy; tolak agar aplikasi jatuh ke TCP (yang diproxy).
        errno = ENETUNREACH;
        return -1;
    }
    return realConnect(fd, addr, len);
}

bool parseIp(const char *ip, ProxyCfg &c) {
    memset(&c.addr, 0, sizeof(c.addr));
    sockaddr_in *a4 = reinterpret_cast<sockaddr_in *>(&c.addr);
    if (inet_pton(AF_INET, ip, &a4->sin_addr) == 1) {
        a4->sin_family = AF_INET;
        c.family = AF_INET;
        c.addrLen = sizeof(sockaddr_in);
        return true;
    }
    sockaddr_in6 *a6 = reinterpret_cast<sockaddr_in6 *>(&c.addr);
    if (inet_pton(AF_INET6, ip, &a6->sin6_addr) == 1) {
        a6->sin6_family = AF_INET6;
        c.family = AF_INET6;
        c.addrLen = sizeof(sockaddr_in6);
        return true;
    }
    return false;
}

void installHookOnce() {
#ifdef NETPROXY_HOST_TEST
    g_hookOk = true;
#else
    void *handle = xdl_open("libc.so", XDL_DEFAULT);
    if (!handle) return;
    void *target = xdl_dsym(handle, "connect", nullptr);
    xdl_close(handle);
    if (!target) return;
    g_hookOk = DobbyHook(target, (void *) new_connect, (void **) &orig_connect) == 0;
    if (!g_hookOk) orig_connect = nullptr;
#endif
}

}  // namespace

namespace NetProxyHook {

bool enable(int type, const char *hostIp, int port, const char *user, const char *pass) {
    if (hostIp == nullptr || port <= 0 || port > 65535) return false;
    g_on.store(false, std::memory_order_release);
    ProxyCfg c;
    if (!parseIp(hostIp, c)) return false;
    if (c.family == AF_INET) reinterpret_cast<sockaddr_in *>(&c.addr)->sin_port = htons((uint16_t) port);
    else reinterpret_cast<sockaddr_in6 *>(&c.addr)->sin6_port = htons((uint16_t) port);
    c.type = type;
    c.user = user ? user : "";
    c.pass = pass ? pass : "";
    g_cfg = c;
    std::call_once(g_hookOnce, installHookOnce);
    if (!g_hookOk) return false;
    g_on.store(true, std::memory_order_release);
    NP_LOG("NetProxyHook: aktif, type=%d port=%d", type, port);
    return true;
}

#ifndef NETPROXY_HOST_TEST
void jniSetNetProxy(JNIEnv *env, jclass clazz, jint type, jstring hostIp, jint port, jstring user,
                    jstring pass) {
    const char *h = hostIp ? env->GetStringUTFChars(hostIp, nullptr) : nullptr;
    const char *u = user ? env->GetStringUTFChars(user, nullptr) : nullptr;
    const char *p = pass ? env->GetStringUTFChars(pass, nullptr) : nullptr;
    enable(type, h, port, u, p);
    if (h) env->ReleaseStringUTFChars(hostIp, h);
    if (u) env->ReleaseStringUTFChars(user, u);
    if (p) env->ReleaseStringUTFChars(pass, p);
}
#endif

}  // namespace NetProxyHook

#ifdef NETPROXY_HOST_TEST
extern "C" int np_test_connect(int fd, const sockaddr *a, socklen_t l) { return new_connect(fd, a, l); }
#endif
