// Host tests for module/zygisk/detach.hpp. Run with module/tests/run.sh.
#include "../zygisk/detach.hpp"

#include <stdio.h>
#include <stdlib.h>

#include <string>
#include <vector>

#define CHECK(x) \
    do { \
        if (!(x)) { \
            fprintf(stderr, "%s:%d: %s\n", __FILE__, __LINE__, #x); \
            exit(1); \
        } \
    } while (0)

extern "C" int callTarget(int);  // in libfake.so, calls target() through its PLT
extern "C" int target(int);

static std::vector<uint8_t> entry(const std::string& name) {
    std::vector<uint8_t> out{static_cast<uint8_t>(name.size() * 2 - 1)};
    for (size_t i = 0; i < name.size(); i++) {
        out.push_back(name[i]);
        if (i + 1 < name.size()) out.push_back(0);
    }
    return out;
}

static std::vector<uint8_t> join(std::vector<uint8_t> a, const std::vector<uint8_t>& b) {
    a.insert(a.end(), b.begin(), b.end());
    return a;
}

static void string16(std::vector<uint8_t>& out, const std::u16string& s) {
    uint32_t len = s.size();
    auto* l = reinterpret_cast<uint8_t*>(&len);
    out.insert(out.end(), l, l + 4);
    auto* p = reinterpret_cast<const uint8_t*>(s.c_str());
    out.insert(out.end(), p, p + (len + 1) * 2);
    while (out.size() % 4) out.push_back(0);
}

static std::vector<uint8_t> request(const std::u16string& interface, const std::u16string& pkg, int sdk) {
    std::vector<uint8_t> out(detach::headerWords(sdk) * 4);
    string16(out, interface);
    string16(out, pkg);
    out.insert(out.end(), 4, 0);  // user id
    return out;
}

static bool hides(const std::u16string& pkg, const std::vector<uint8_t>& list, int sdk = 36,
                  const std::u16string& interface = detach::kPackageManager) {
    auto r = request(interface, pkg, sdk);
    auto before = r;
    bool hidden = detach::hide(r.data(), r.size(), sdk, list.data(), list.size());
    CHECK(hidden == (r != before));
    return hidden;
}

static int (*original)(int) = nullptr;
static int replacement(int x) { return original(x) + 1000; }

int main() {
    auto list = join(entry("com.google.android.youtube"), entry("a.b"));
    CHECK(detach::countEntries(list.data(), list.size()) == 2);
    CHECK(detach::countEntries(nullptr, 0) == 0);

    for (int sdk : {26, 29, 30, 36}) CHECK(hides(u"com.google.android.youtube", list, sdk));
    CHECK(hides(u"a.b", list));
    CHECK(!hides(u"com.google.android.youtub", list));
    CHECK(!hides(u"com.google.android.youtube2", list));
    CHECK(!hides(u"", list));
    CHECK(!hides(u"a.\u0162", list));  // same low byte as "a.b"
    CHECK(!hides(u"a.b", list, 36, u"android.app.IActivityManager"));
    CHECK(hides(std::u16string(128, u'x'), entry(std::string(128, 'x'))));
    // 256 characters more used to wrap around to the same length byte
    CHECK(!hides(std::u16string(256, u'x'), entry(std::string(128, 'x'))));

    // a damaged list: the good entries before the damage still work, nothing is read past the end
    auto cut = join(list, {0x50, 1, 2, 3});
    CHECK(detach::countEntries(cut.data(), cut.size()) == -1);
    CHECK(hides(u"a.b", cut));
    CHECK(!hides(u"c.d", cut));

    // requests cut at every length; the sanitizers catch reads past the end
    auto full = request(detach::kPackageManager, u"a.b", 36);
    for (size_t n = 0; n + 4 < full.size(); n++) {
        std::vector<uint8_t> part(full.begin(), full.begin() + n);
        part.shrink_to_fit();
        CHECK(!detach::hide(part.data(), part.size(), 36, list.data(), list.size()));
    }
    CHECK(!detach::hide(nullptr, 0, 36, list.data(), list.size()));

    CHECK(callTarget(1) == target(1));
    detach::Patch missing{"libnone.so", "target", reinterpret_cast<void*>(replacement),
                          reinterpret_cast<void**>(&original)};
    CHECK(!detach::apply(missing) && !missing.libraryFound);
    detach::Patch patch{"libfake.so", "target", reinterpret_cast<void*>(replacement),
                        reinterpret_cast<void**>(&original)};
    CHECK(detach::apply(patch) && patch.slots >= 1);
    CHECK(callTarget(1) == target(1) + 1000);
    // a second pass must not take the replacement for the original
    detach::apply(patch);
    CHECK(callTarget(1) == target(1) + 1000);
    puts("module tests passed");
}
