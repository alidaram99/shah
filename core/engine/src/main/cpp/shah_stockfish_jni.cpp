// JNI adapter for the private :stockfish process (adapted from chesskey Build 58). Stockfish's UCI loop reads std::cin and writes
// std::cout; both stream buffers are redirected to anonymous pipes owned by this adapter, so the
// engine never touches the process's real stdio and no executable file is written to disk.
#include <jni.h>
#include <unistd.h>
#include <fcntl.h>
#include <cerrno>
#include <cstring>
#include <iostream>
#include <mutex>
#include <streambuf>
#include <string>
#include <thread>
#include <android/log.h>

extern int shah_stockfish_main(int, char**);

namespace {

constexpr const char* kTag = "ShahStockfish";

class FdOutBuf : public std::streambuf {
public:
    explicit FdOutBuf(int fd) : fd_(fd) { setp(buf_, buf_ + sizeof(buf_) - 1); }
protected:
    int_type overflow(int_type ch) override {
        if (ch != traits_type::eof()) { *pptr() = traits_type::to_char_type(ch); pbump(1); }
        return flushBuffer() ? traits_type::not_eof(ch) : traits_type::eof();
    }
    int sync() override { return flushBuffer() ? 0 : -1; }
private:
    bool flushBuffer() {
        const char* p = pbase();
        std::ptrdiff_t n = pptr() - pbase();
        while (n > 0) {
            ssize_t w = ::write(fd_, p, static_cast<size_t>(n));
            if (w < 0) { if (errno == EINTR) continue; return false; }
            p += w; n -= w;
        }
        setp(buf_, buf_ + sizeof(buf_) - 1);
        return true;
    }
    int fd_;
    char buf_[4096];
};

class FdInBuf : public std::streambuf {
public:
    explicit FdInBuf(int fd) : fd_(fd) { setg(buf_, buf_, buf_); }
protected:
    int_type underflow() override {
        if (gptr() < egptr()) return traits_type::to_int_type(*gptr());
        ssize_t r;
        do { r = ::read(fd_, buf_, sizeof(buf_)); } while (r < 0 && errno == EINTR);
        if (r <= 0) return traits_type::eof();
        setg(buf_, buf_, buf_ + r);
        return traits_type::to_int_type(*gptr());
    }
private:
    int fd_;
    char buf_[1024];
};

std::mutex gLock;
bool gStarted = false;
int gToEngine = -1;     // write end of the engine's stdin pipe
int gFromEngine = -1;   // read end of the engine's stdout pipe
int gEngineOut = -1;    // write end of the engine's stdout pipe (closed when the UCI loop returns)
FdInBuf* gIn = nullptr;
FdOutBuf* gOut = nullptr;
std::string gPending;   // bytes read from the engine that do not yet form a complete line

}  // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_io_miro_shah_core_engine_android_NativeStockfish_nativeStart(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> guard(gLock);
    if (gStarted) return JNI_TRUE;
    int toEngine[2], fromEngine[2];
    if (pipe2(toEngine, O_CLOEXEC) != 0) return JNI_FALSE;
    if (pipe2(fromEngine, O_CLOEXEC) != 0) { close(toEngine[0]); close(toEngine[1]); return JNI_FALSE; }
    gToEngine = toEngine[1];
    gFromEngine = fromEngine[0];
    gIn = new FdInBuf(toEngine[0]);
    gEngineOut = fromEngine[1];
    gOut = new FdOutBuf(fromEngine[1]);
    std::cin.rdbuf(gIn);
    std::cout.rdbuf(gOut);
    std::thread([] {
        static char name[] = "shah-stockfish";
        char* argv[] = {name, nullptr};
        __android_log_print(ANDROID_LOG_INFO, kTag, "UCI loop starting");
        shah_stockfish_main(1, argv);
        __android_log_print(ANDROID_LOG_INFO, kTag, "UCI loop returned");
        std::cout.flush();
        // Signal end-of-output to the reader (nativeReadLine returns null) after `quit`.
        ::close(gEngineOut);
    }).detach();
    gStarted = true;
    return JNI_TRUE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_io_miro_shah_core_engine_android_NativeStockfish_nativeSend(JNIEnv* env, jclass, jstring command) {
    if (gToEngine < 0 || command == nullptr) return JNI_FALSE;
    const char* chars = env->GetStringUTFChars(command, nullptr);
    std::string line(chars);
    env->ReleaseStringUTFChars(command, chars);
    line.push_back('\n');
    const char* p = line.data();
    size_t n = line.size();
    while (n > 0) {
        ssize_t w = ::write(gToEngine, p, n);
        if (w < 0) { if (errno == EINTR) continue; return JNI_FALSE; }
        p += w; n -= static_cast<size_t>(w);
    }
    return JNI_TRUE;
}

// Blocks until the engine prints a complete line. Returns null when the engine output closes.
extern "C" JNIEXPORT jstring JNICALL
Java_io_miro_shah_core_engine_android_NativeStockfish_nativeReadLine(JNIEnv* env, jclass) {
    if (gFromEngine < 0) return nullptr;
    for (;;) {
        size_t nl = gPending.find('\n');
        if (nl != std::string::npos) {
            std::string line = gPending.substr(0, nl);
            gPending.erase(0, nl + 1);
            if (!line.empty() && line.back() == '\r') line.pop_back();
            return env->NewStringUTF(line.c_str());
        }
        char chunk[2048];
        ssize_t r = ::read(gFromEngine, chunk, sizeof(chunk));
        if (r < 0 && errno == EINTR) continue;
        if (r <= 0) return nullptr;
        gPending.append(chunk, static_cast<size_t>(r));
    }
}
