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
#include <poll.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/stat.h>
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
constexpr int kStatusTimeoutMs = 60000;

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

// Then one of these for every step.
struct Report {
    char state;  // 'l'oaded, 'a'ctive, 'f'ailed
    char error[95];
};

// ---- inside Play Store ----

uint8_t* list = nullptr;
uint32_t listSize = 0;
uint32_t enabledSettingCode = 0;
int sdk = 0;
int statusFd = -1;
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

void report(char state, const char* error = "") {
    int fd = __atomic_load_n(&statusFd, __ATOMIC_ACQUIRE);
    if (fd < 0) return;
    Report message = {};
    message.state = state;
    strlcpy(message.error, error, sizeof(message.error));
    // never blocks Play Store; if SELinux or a full buffer refuses it, the log line is still there
    (void)TEMP_FAILURE_RETRY(send(fd, &message, sizeof(message), MSG_NOSIGNAL | MSG_DONTWAIT));
}

void closeStatus() {
    int fd = __atomic_exchange_n(&statusFd, -1, __ATOMIC_ACQ_REL);
    if (fd >= 0) close(fd);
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
        report('a');
        closeStatus();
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
        if (!sendAll(fd, &hello, sizeof(hello)) || !readAll(fd, &listSize, sizeof(listSize)) || listSize > kMaxList) {
            LOGD("ERROR could not read the list");
            close(fd);
            return unload();
        }
        // nothing is detached: Play Store stays untouched
        if (listSize > 0) list = static_cast<uint8_t*>(malloc(listSize));
        if (list == nullptr || !readAll(fd, list, listSize)) {
            close(fd);
            return unload();
        }
        // from here on a failure can be reported
        statusFd = fd;
        enabledSettingCode = transactionCode(env);
        // zygote closes descriptors it doesn't know when it becomes the app
        if (!api->exemptFd(fd)) keepFd = false;
    }

    void postAppSpecialize(const zygisk::AppSpecializeArgs*) override {
        if (list == nullptr) return;
        // the descriptor may be closed by now and its number taken by something else
        if (!keepFd) statusFd = -1;
        sdk = android_get_device_api_level();
        if (enabledSettingCode == 0) return fail("IPackageManager.getApplicationEnabledSetting not found");

        placedAt = nowMs();
        detach::Patch patch{"libbinder.so", kTransact, reinterpret_cast<void*>(hookedTransact), &originalTransact};
        if (!detach::apply(patch)) {
            return fail(patch.libraryFound ? "IPCThreadState::transact not found in libbinder"
                                           : "libbinder.so is not loaded");
        }
        LOGD("Loaded %s", kStore);
        report('l');
    }

    void preServerSpecialize(zygisk::ServerSpecializeArgs*) override { unload(); }

   private:
    zygisk::Api* api = nullptr;
    JNIEnv* env = nullptr;
    bool keepFd = true;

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
        report('f', error);
        closeStatus();
        unload();
    }

    void unload() {
        free(list);
        list = nullptr;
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
    const char* state = report.state == 'a' ? "active" : report.state == 'l' ? "loaded" : "failed";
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

void companion(int client) {
    Hello hello;
    if (!readAll(client, &hello, sizeof(hello))) return;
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
    if (!sent || size == 0) return;

    // stays until the process confirms the hook, fails or goes away
    const int64_t until = nowMs() + kStatusTimeoutMs;
    for (;;) {
        const int64_t left = until - nowMs();
        pollfd p = {client, POLLIN, 0};
        if (left <= 0 || TEMP_FAILURE_RETRY(poll(&p, 1, static_cast<int>(left))) <= 0) return;
        Report message;
        if (!readAll(client, &message, sizeof(message))) return;
        message.error[sizeof(message.error) - 1] = '\0';
        writeStatus(hello, packages, message);
        if (message.state != 'l') return;
    }
}

}  // namespace

REGISTER_ZYGISK_MODULE(DetachModule)
REGISTER_ZYGISK_COMPANION(companion)
