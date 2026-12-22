## Zygisk Detach module

Stops Play Store from updating the apps you choose. Based on [j-hc/zygisk-detach](https://github.com/j-hc/zygisk-detach) (Apache-2.0); it has the same module id and list format, so it installs over the original and keeps the list.

### How it works

The library loads into Play Store only and hooks `IPCThreadState::transact` in `libbinder.so`. When Play Store asks PackageManager about an app on the list (`getApplicationEnabledSetting`), the package name in the request is blanked, and the answer is that there is no such app.

The hook is written straight into libbinder's GOT rather than placed through the Zygisk API, because some Zygisk versions take their hooks back or fail to place them without saying so.

### Files in `/data/adb/zygisk-detach`

- `detach.bin`: the list
- `status/<user>-<process>`: what each Play Store process last reported: `pid`, `time` (seconds since the epoch), `packages`, `state` and `error`. `active` means that a call went through the hook at least 2 seconds after it was placed, `loaded` that none has yet, `failed` that it couldn't be placed.

### Command line

```
su -c /data/adb/modules/zygisk-detach/detach [list | detach <apps> | reattach <app> | detachall <apps> | reset]
```

Without arguments it opens a menu.

### Building

`ANDROID_NDK_HOME=<ndk> module/build.sh` makes `module/out/zygisk-detach-module-<version>.zip`; it needs Rust with the four Android targets and `zip`. `module/tests/run.sh` and `cargo test` in `module/cli` run on a computer.

To release, change `version` and `versionCode` in `template/module.prop` and `update.json` and add a `## <version>` section to `CHANGELOG.md`: it becomes the release notes, and root managers show the whole file. A push to `main` publishes `module-v<version>`; it is never marked as the latest release, because the app looks for its own updates there.
