// Zygisk Detach module by skofqq, 2026. Apache-2.0, see module/LICENSE and module/NOTICE.
// Based on j-hc/zygisk-detach.
//
// Loads into Play Store only. When Play Store asks PackageManager about an app on the detach list, the
// request is changed so that the answer is "no such app", and Play Store doesn't offer an update.
//
// The root side (companion) hands over the list and keeps a status file per Play Store process in
// /data/adb/zygisk-detach/status, which the Zygisk Detach app reads:
//   loaded  the hook is in place, but no call has gone through it yet
//   active  a call went through the hook a while after it was placed: it really works
//   failed  with the reason in error=

#include <android/api-level.h>
#include <android/log.h>
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <signal.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <time.h>
#include <unistd.h>

#include "detach.hpp"
#include "zygisk.hpp"

// the app looks for this tag and for "Loaded" and "ERROR"
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, "zygisk-detach", __VA_ARGS__)

namespace {

constexpr char kStore[] = "com.android.vending";
constexpr char kStoreData[] = "/data/user_de/0/com.android.vending";
constexpr char kList[] = "/data/adb/zygisk-detach/detach.bin";
constexpr char kStatusDir[] = "/data/adb/zygisk-detach/status";
constexpr char kTransact[] = "_ZN7android14IPCThreadState8transactEijRKNS_6ParcelEPS1_j";
constexpr uint32_t kMaxList = 1024 * 1024;
// a Zygisk that takes hooks back does it within milliseconds of the start
constexpr int64_t kConfirmAfterMs = 2000;
// how long the companion waits for the confirmation
constexpr int64_t kStatusTimeoutMs = 60000;
constexpr useconds_t kStatusPollUs = 500000;

bool readAll(int fd, void* data, size_t size) {
    auto* p = static_cast<uint8_t*>(data);
    while (size > 0) {
        ssize_t n = TEMP_FAILURE_RETRY(read(fd, p, size));
        if (n <= 0) return false;
        p += n;
        size -= n;
    }
    return true;
}

bool sendAll(int fd, const void* data, size_t size) {
    auto* p = static_cast<const uint8_t*>(data);
    while (size > 0) {
        ssize_t n = TEMP_FAILURE_RETRY(send(fd, p, size, MSG_NOSIGNAL));
        if (n <= 0) return false;
        p += n;
        size -= n;
    }
    return true;
}

int64_t nowMs() {
    timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec * int64_t{1000} + t.tv_nsec / 1000000;
}

// What Play Store's process tells the companion first.
struct Hello {
    int32_t pid;
    int32_t uid;
    char process[32];  // "main", or what follows the colon: "background"
};

// Then the two only share a page of memory: once the process has become Play Store, SELinux doesn't let
// it write to the companion's socket, but a mapping made before that stays.
struct Report {
    uint32_t state;  // one of State; written last
    char error[92];
};
enum State : uint32_t { kNothing, kLoaded, kActive, kFailed };

// Sends [hello], and [fd] with it unless it is -1.
bool sendHello(int socket, Hello* hello, int fd) {
    iovec io = {hello, sizeof(*hello)};
    alignas(cmsghdr) char control[CMSG_SPACE(sizeof(int))] = {};
    msghdr message = {};
    message.msg_iov = &io;
    message.msg_iovlen = 1;
    if (fd >= 0) {
        message.msg_control = control;
        message.msg_controllen = sizeof(control);
        cmsghdr* c = CMSG_FIRSTHDR(&message);
        c->cmsg_level = SOL_SOCKET;
        c->cmsg_type = SCM_RIGHTS;
        c->cmsg_len = CMSG_LEN(sizeof(int));
        memcpy(CMSG_DATA(c), &fd, sizeof(fd));
    }
    return TEMP_FAILURE_RETRY(sendmsg(socket, &message, MSG_NOSIGNAL)) == static_cast<ssize_t>(sizeof(*hello));
}

// [fd] becomes -1 when none came.
bool receiveHello(int socket, Hello* hello, int* fd) {
    *fd = -1;
    iovec io = {hello, sizeof(*hello)};
    alignas(cmsghdr) char control[CMSG_SPACE(sizeof(int))] = {};
    msghdr message = {};
    message.msg_iov = &io;
    message.msg_iovlen = 1;
    message.msg_control = control;
    message.msg_controllen = sizeof(control);
    const ssize_t n = TEMP_FAILURE_RETRY(recvmsg(socket, &message, MSG_CMSG_CLOEXEC | MSG_WAITALL));
    if (n < 0) return false;
    cmsghdr* c = CMSG_FIRSTHDR(&message);
    if (c != nullptr && c->cmsg_level == SOL_SOCKET && c->cmsg_type == SCM_RIGHTS && c->cmsg_len == CMSG_LEN(sizeof(int))) {
        memcpy(fd, CMSG_DATA(c), sizeof(*fd));
    }
    return n == static_cast<ssize_t>(sizeof(*hello));
}

// ---- inside Play Store ----

uint8_t* list = nullptr;
uint32_t listSize = 0;
uint32_t enabledSettingCode = 0;
int sdk = 0;
Report* shared = nullptr;
int64_t placedAt = 0;
bool confirmed = false;

using Transact = int (*)(void*, int32_t, uint32_t, void*, void*, uint32_t);
void* originalTransact = nullptr;

// The leading fields of android::Parcel.
struct Parcel {
    int32_t error;
    uint8_t* data;
    size_t size;
};

void report(State state, const char* error = "") {
    if (shared == nullptr) return;
    strlcpy(shared->error, error, sizeof(shared->error));
    __atomic_store_n(&shared->state, state, __ATOMIC_RELEASE);
}

// Makes the shared page; returns its descriptor, or -1 on kernels without memfd. The log still tells then.
int shareReport() {
    const int fd = static_cast<int>(syscall(__NR_memfd_create, "zygisk-detach", MFD_CLOEXEC));
    if (fd < 0) return -1;
    if (ftruncate(fd, sizeof(Report)) == 0) {
        void* page = mmap(nullptr, sizeof(Report), PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
        if (page != MAP_FAILED) {
            shared = static_cast<Report*>(page);
            return fd;
        }
    }
    close(fd);
    return -1;
}

int hookedTransact(void* self, int32_t handle, uint32_t code, void* data, void* reply, uint32_t flags) {
    if (code == enabledSettingCode && data != nullptr) {
        auto* parcel = static_cast<Parcel*>(data);
        detach::hide(parcel->data, parcel->size, sdk, list, listSize);
    }
    if (!__atomic_load_n(&confirmed, __ATOMIC_RELAXED) && nowMs() - placedAt >= kConfirmAfterMs &&
        !__atomic_exchange_n(&confirmed, true, __ATOMIC_ACQ_REL)) {
        const int saved = errno;
        LOGD("Active in Play Store");
        report(kActive);
        errno = saved;
    }
    auto original = reinterpret_cast<Transact>(__atomic_load_n(&originalTransact, __ATOMIC_ACQUIRE));
    return original(self, handle, code, data, reply, flags);
}

uint32_t transactionCode(JNIEnv* env) {
    jclass stub = env->FindClass("android/content/pm/IPackageManager$Stub");
    if (stub == nullptr) {
        env->ExceptionClear();
        return 0;
    }
    jfieldID field = env->GetStaticFieldID(stub, "TRANSACTION_getApplicationEnabledSetting", "I");
    jint code = 0;
    if (field != nullptr) code = env->GetStaticIntField(stub, field);
    if (env->ExceptionCheck()) env->ExceptionClear();
    env->DeleteLocalRef(stub);
    return code > 0 ? code : 0;
}

class DetachModule : public zygisk::ModuleBase {
   public:
    void onLoad(zygisk::Api* a, JNIEnv* e) override {
        api = a;
        env = e;
    }

    // Still with zygote's rights: the companion is only reachable here.
    void preAppSpecialize(zygisk::AppSpecializeArgs* args) override {
        Hello hello = {};
        if (!isStore(args->nice_name, &hello)) return unload();
        hello.pid = getpid();
        hello.uid = args->uid;

        int fd = api->connectCompanion();
        if (fd < 0) {
            LOGD("ERROR no connection to the root side");
            return unload();
        }
        const int page = shareReport();
        const bool greeted = sendHello(fd, &hello, page);
        if (page >= 0) close(page);
        if (!greeted || !readAll(fd, &listSize, sizeof(listSize)) || listSize > kMaxList) {
            LOGD("ERROR could not read the list");
            close(fd);
            return unload();
        }
        // nothing is detached: Play Store stays untouched
        if (listSize > 0) list = static_cast<uint8_t*>(malloc(listSize));
        const bool complete = list != nullptr && readAll(fd, list, listSize);
        close(fd);
        if (!complete) return unload();
        enabledSettingCode = transactionCode(env);
    }

    void postAppSpecialize(const zygisk::AppSpecializeArgs*) override {
        if (list == nullptr) return;
        sdk = android_get_device_api_level();
        if (enabledSettingCode == 0) return fail("IPackageManager.getApplicationEnabledSetting not found");

        placedAt = nowMs();
        detach::Patch patch{"libbinder.so", kTransact, reinterpret_cast<void*>(hookedTransact), &originalTransact};
        if (!detach::apply(patch)) {
            return fail(patch.libraryFound ? "IPCThreadState::transact not found in libbinder"
                                           : "libbinder.so is not loaded");
        }
        LOGD("Loaded %s", kStore);
        report(kLoaded);
    }

    void preServerSpecialize(zygisk::ServerSpecializeArgs*) override { unload(); }

   private:
    zygisk::Api* api = nullptr;
    JNIEnv* env = nullptr;

    // com.android.vending and com.android.vending:<something>, but not com.android.vendingfoo.
    bool isStore(jstring niceName, Hello* hello) {
        if (niceName == nullptr) return false;
        const char* name = env->GetStringUTFChars(niceName, nullptr);
        if (name == nullptr) return false;
        constexpr size_t len = sizeof(kStore) - 1;
        const bool store = strncmp(name, kStore, len) == 0 && (name[len] == '\0' || name[len] == ':');
        if (store) strlcpy(hello->process, name[len] == ':' ? name + len + 1 : "main", sizeof(hello->process));
        env->ReleaseStringUTFChars(niceName, name);
        return store;
    }

    void fail(const char* error) {
        LOGD("ERROR %s", error);
        report(kFailed, error);
        unload();
    }

    void unload() {
        free(list);
        list = nullptr;
        if (shared != nullptr) munmap(shared, sizeof(Report));
        shared = nullptr;
        api->setOption(zygisk::Option::DLCLOSE_MODULE_LIBRARY);
    }
};

// ---- the root side ----

// Any app may call its process com.android.vending; only the real one gets the list.
bool isStoreUid(int32_t uid) {
    struct stat st;
    if (stat(kStoreData, &st) != 0) return true;
    return uid % 100000 == static_cast<int32_t>(st.st_uid % 100000);
}

void writeStatus(const Hello& hello, int packages, const Report& report) {
    const char* state = report.state == kActive ? "active" : report.state == kLoaded ? "loaded" : "failed";
    char path[128], temp[144], text[256];
    // a separate file for each user (work profile) and process
    snprintf(path, sizeof(path), "%s/%d-%s", kStatusDir, hello.uid / 100000, hello.process);
    snprintf(temp, sizeof(temp), "%s.%d.tmp", path, hello.pid);
    int len = snprintf(text, sizeof(text), "pid=%d\ntime=%lld\npackages=%d\nstate=%s\nerror=%s\n", hello.pid,
                       static_cast<long long>(time(nullptr)), packages, state, report.error);
    mkdir(kStatusDir, 0700);
    int fd = open(temp, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC | O_NOFOLLOW, 0600);
    if (fd < 0) return;
    const bool ok = write(fd, text, len) == len;
    close(fd);
    if (!ok || rename(temp, path) != 0) unlink(temp);
}

// Follows the process until it confirms the hook, fails or goes away.
void watch(const Hello& hello, int packages, int page) {
    struct stat st;
    // read rather than mapped, so that a file cut short by the other side does no harm
    if (fstat(page, &st) != 0 || !S_ISREG(st.st_mode)) return;
    uint32_t last = kNothing;
    const int64_t until = nowMs() + kStatusTimeoutMs;
    while (nowMs() < until) {
        usleep(kStatusPollUs);
        Report now;
        if (pread(page, &now, sizeof(now), 0) != static_cast<ssize_t>(sizeof(now))) return;
        if (now.state != last) {
            last = now.state;
            now.error[sizeof(now.error) - 1] = '\0';
            writeStatus(hello, packages, now);
            if (last != kLoaded) return;
        }
        if (kill(hello.pid, 0) != 0 && errno == ESRCH) return;
    }
}

void companion(int client) {
    Hello hello;
    int page;
    const bool greeted = receiveHello(client, &hello, &page);
    if (!greeted) {
        if (page >= 0) close(page);
        return;
    }
    // it becomes part of a file name
    hello.process[sizeof(hello.process) - 1] = '\0';
    for (char* c = hello.process; *c; c++) {
        if (!((*c >= 'a' && *c <= 'z') || (*c >= 'A' && *c <= 'Z') || (*c >= '0' && *c <= '9') || *c == '_')) *c = '_';
    }

    uint32_t size = 0;
    uint8_t* data = nullptr;
    int fd = isStoreUid(hello.uid) ? open(kList, O_RDONLY | O_CLOEXEC) : -1;
    if (fd >= 0) {
        struct stat st;
        if (fstat(fd, &st) == 0 && st.st_size > 0 && st.st_size <= kMaxList) {
            data = static_cast<uint8_t*>(malloc(st.st_size));
            if (data != nullptr && readAll(fd, data, st.st_size)) size = st.st_size;
        }
        close(fd);
    }
    const bool sent = sendAll(client, &size, sizeof(size)) && (size == 0 || sendAll(client, data, size));
    const int packages = size > 0 ? detach::countEntries(data, size) : 0;
    free(data);
    if (sent && size > 0 && page >= 0) watch(hello, packages, page);
    if (page >= 0) close(page);
}

}  // namespace

REGISTER_ZYGISK_MODULE(DetachModule)
REGISTER_ZYGISK_COMPANION(companion)
