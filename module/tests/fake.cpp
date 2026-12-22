extern "C" __attribute__((visibility("default"), noinline)) int target(int x) { return x + 1; }
extern "C" __attribute__((visibility("default"))) int callTarget(int x) { return target(x); }
