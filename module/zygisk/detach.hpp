// Zygisk Detach module by skofqq, 2026. Apache-2.0, see module/LICENSE and module/NOTICE.
// Based on the technique of j-hc/zygisk-detach.
//
// The parts that don't need Android: the detach list, the binder request and the GOT patch.
// Everything here checks its bounds and is covered by module/tests.
#pragma once

#include <elf.h>
#include <link.h>
#include <stddef.h>
#include <stdint.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>

namespace detach {

// ---- detach.bin: entries of [length byte][name as UTF-16LE without the last zero byte] ----

// The longest name an entry can hold: 2 * 128 - 1 = 255 bytes.
constexpr uint32_t kMaxName = 128;

// Counts the entries, or returns -1 when the list is cut short or malformed.
inline int countEntries(const uint8_t* list, size_t size) {
    int count = 0;
    for (size_t i = 0; i < size;) {
        size_t len = list[i++];
        if (len == 0 || len % 2 == 0 || size - i < len) return -1;
        i += len;
        count++;
    }
    return count;
}

// Whether the list has [name]. A damaged tail is ignored; the entries before it still work.
inline bool contains(const uint8_t* list, size_t size, const char16_t* name, uint32_t len) {
    if (len == 0 || len > kMaxName) return false;
    const size_t bytes = len * 2 - 1;
    // the entry leaves out the last character's high byte, so it is checked here
    if (name[len - 1] > 0xff) return false;
    for (size_t i = 0; i < size;) {
        size_t entry = list[i++];
        if (entry == 0 || size - i < entry) return false;
        if (entry == bytes && memcmp(list + i, name, bytes) == 0) return true;
        i += entry;
    }
    return false;
}

// ---- the binder request ----

constexpr char16_t kPackageManager[] = u"android.content.pm.IPackageManager";
constexpr uint32_t kPackageManagerLen = sizeof(kPackageManager) / sizeof(char16_t) - 1;

// 32-bit words that writeInterfaceToken puts before the interface name.
inline size_t headerWords(int sdk) { return sdk >= 30 ? 3 : sdk == 29 ? 2 : 1; }

class Reader {
   public:
    Reader(uint8_t* data, size_t size) : data_(data), size_(size) {}

    bool skip(size_t n) {
        if (size_ - pos_ < n) return false;
        pos_ += n;
        return true;
    }

    // String16: length, characters, a terminating zero, padding to 4 bytes.
    bool string16(char16_t** out, uint32_t* len) {
        uint32_t l;
        if (size_ - pos_ < sizeof(l)) return false;
        memcpy(&l, data_ + pos_, sizeof(l));
        // also refuses a null string, which has the length -1
        if (l > 1024) return false;
        const size_t bytes = ((l + 1) * sizeof(char16_t) + 3) & ~size_t{3};
        if (size_ - pos_ - sizeof(l) < bytes) return false;
        *out = reinterpret_cast<char16_t*>(data_ + pos_ + sizeof(l));
        *len = l;
        pos_ += sizeof(l) + bytes;
        return true;
    }

   private:
    uint8_t* data_;
    size_t size_;
    size_t pos_ = 0;
};

// Blanks the package name when the request asks PackageManager about a listed app, so the answer is
// "no such app". Returns whether it did.
inline bool hide(uint8_t* request, size_t size, int sdk, const uint8_t* list, size_t listSize) {
    if (request == nullptr) return false;
    Reader reader(request, size);
    if (!reader.skip(headerWords(sdk) * sizeof(uint32_t))) return false;
    char16_t* text;
    uint32_t len;
    if (!reader.string16(&text, &len) || len != kPackageManagerLen ||
        memcmp(text, kPackageManager, len * sizeof(char16_t)) != 0) {
        return false;
    }
    if (!reader.string16(&text, &len) || !contains(list, listSize, text, len)) return false;
    text[0] = 0;
    return true;
}

// ---- the GOT patch ----
//
// Done here rather than through the Zygisk API: some Zygisk versions take back the hooks they placed
// when they unload (ReZygisk 1.0.0) or silently fail to place them, and still report success.

#if defined(__LP64__)
using Rel = ElfW(Rela);
constexpr ElfW(Sxword) kRelTag = DT_RELA, kRelSizeTag = DT_RELASZ;
#define DETACH_SYM(info) ELF64_R_SYM(info)
#define DETACH_TYPE(info) ELF64_R_TYPE(info)
#else
using Rel = ElfW(Rel);
constexpr ElfW(Sword) kRelTag = DT_REL, kRelSizeTag = DT_RELSZ;
#define DETACH_SYM(info) ELF32_R_SYM(info)
#define DETACH_TYPE(info) ELF32_R_TYPE(info)
#endif

#if defined(__aarch64__)
constexpr uint32_t kJumpSlot = 1026, kGlobDat = 1025;
#elif defined(__arm__)
constexpr uint32_t kJumpSlot = 22, kGlobDat = 21;
#else  // x86 and x86_64
constexpr uint32_t kJumpSlot = 7, kGlobDat = 6;
#endif

struct Patch {
    const char* library;  // file name, "libbinder.so"
    const char* symbol;
    void* replacement;
    void** original;
    // results
    bool libraryFound = false;
    int slots = 0;
    void** slot = nullptr;
};

inline bool patchSlot(Patch& patch, uintptr_t base, const dl_phdr_info* info, void** slot) {
    if (*slot == patch.replacement) return true;
    const uintptr_t page = static_cast<uintptr_t>(sysconf(_SC_PAGESIZE));
    const uintptr_t address = reinterpret_cast<uintptr_t>(slot);
    // the linker makes the GOT read-only once it is filled; leave it as it was
    bool relro = false;
    for (int i = 0; i < info->dlpi_phnum; i++) {
        const auto& ph = info->dlpi_phdr[i];
        if (ph.p_type == PT_GNU_RELRO && address >= base + ph.p_vaddr && address < base + ph.p_vaddr + ph.p_memsz) {
            relro = true;
        }
    }
    void* start = reinterpret_cast<void*>(address & ~(page - 1));
    if (mprotect(start, page, PROT_READ | PROT_WRITE) != 0) return false;
    // the original goes first: another thread may call through the slot right after the write
    if (*patch.original == nullptr) __atomic_store_n(patch.original, *slot, __ATOMIC_RELEASE);
    __atomic_store_n(slot, patch.replacement, __ATOMIC_RELEASE);
    if (relro) mprotect(start, page, PROT_READ);
    patch.slot = slot;
    patch.slots++;
    return true;
}

inline int patchLibrary(dl_phdr_info* info, size_t, void* data) {
    auto& patch = *static_cast<Patch*>(data);
    if (info->dlpi_name == nullptr) return 0;
    const char* name = strrchr(info->dlpi_name, '/');
    if (strcmp(name ? name + 1 : info->dlpi_name, patch.library) != 0) return 0;

    const uintptr_t base = info->dlpi_addr;
    const ElfW(Dyn)* dynamic = nullptr;
    for (int i = 0; i < info->dlpi_phnum; i++) {
        if (info->dlpi_phdr[i].p_type == PT_DYNAMIC) {
            dynamic = reinterpret_cast<const ElfW(Dyn)*>(base + info->dlpi_phdr[i].p_vaddr);
        }
    }
    if (dynamic == nullptr) return 0;
    patch.libraryFound = true;

    uintptr_t symbols = 0, strings = 0, tables[2] = {};
    size_t sizes[2] = {};
    for (auto* d = dynamic; d->d_tag != DT_NULL; d++) {
        if (d->d_tag == DT_SYMTAB) symbols = d->d_un.d_ptr;
        else if (d->d_tag == DT_STRTAB) strings = d->d_un.d_ptr;
        else if (d->d_tag == DT_JMPREL) tables[0] = d->d_un.d_ptr;
        else if (d->d_tag == DT_PLTRELSZ) sizes[0] = d->d_un.d_val;
        else if (d->d_tag == kRelTag) tables[1] = d->d_un.d_ptr;
        else if (d->d_tag == kRelSizeTag) sizes[1] = d->d_un.d_val;
    }
    // bionic keeps file offsets here, glibc (the tests) has already added the base
    auto absolute = [base](uintptr_t p) { return p != 0 && p < base ? base + p : p; };
    symbols = absolute(symbols);
    strings = absolute(strings);
    if (symbols == 0 || strings == 0) return 1;

    for (int t = 0; t < 2; t++) {
        if (tables[t] == 0) continue;
        auto* rel = reinterpret_cast<const Rel*>(absolute(tables[t]));
        for (size_t i = 0; i < sizes[t] / sizeof(Rel); i++) {
            const uint32_t type = DETACH_TYPE(rel[i].r_info);
            if (type != kJumpSlot && type != kGlobDat) continue;
            const auto& symbol = reinterpret_cast<const ElfW(Sym)*>(symbols)[DETACH_SYM(rel[i].r_info)];
            if (strcmp(reinterpret_cast<const char*>(strings) + symbol.st_name, patch.symbol) != 0) continue;
            patchSlot(patch, base, info, reinterpret_cast<void**>(base + rel[i].r_offset));
        }
    }
    return 1;
}

inline bool apply(Patch& patch) {
    dl_iterate_phdr(patchLibrary, &patch);
    return patch.slots > 0;
}

}  // namespace detach
