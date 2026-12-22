## Zygisk Detach

Material 3 Expressive app and Magisk / KernelSU / APatch module: pick the apps that Play Store should stop updating. The module is in [module/](module), based on [j-hc/zygisk-detach](https://github.com/j-hc/zygisk-detach); the app works with the original too.

Based on [j-hc/zygisk-detach-app](https://github.com/j-hc/zygisk-detach-app) by j-hc (Apache-2.0); modified by skofqq.

### Changes from the original

- Fixed system bar insets (status bar no longer covers the search field, list clears the gesture bar)
- Material 3 Expressive redesign: flexible top bar, pill search, filter chips, Google Photos style bottom bar with All / User / System sections, segmented list with switches
- Detached apps listed first as their own group; Detach button shown only for unsaved changes
- App list loads off the main thread; snackbars instead of toasts
- Renamed to Zygisk Detach; new vector adaptive launcher icon (split Play triangle) with themed icon support
- Animated splash screen
- Settings: light / dark / system theme, Material You colors toggle, built-in updater (checks GitHub releases, downloads and installs the APK through root, then deletes it), one-tap Add to Obtainium
- Work profile (and private space) apps are listed with a badge, a label and their own filter, no second install needed
- Predictive back gesture in settings
- Translations: ru, uk, be, kk, de, es, it
- The updater shows the release notes (from [CHANGELOG.md](CHANGELOG.md)) before installing
- GitHub Actions builds and releases; every pull request gets a debug APK
- Presets: built-in lists by category and country, apps patched by root modules found automatically, your own presets with JSON export/import
- Preset subscriptions: follow a preset list by link; it updates by itself

### Preset lists for subscriptions

A subscription is a JSON file in the same format as "Export my presets", reachable over https: a file on GitHub (`github.com/<owner>/<repo>/blob/...` links are turned into raw links), a raw link or a Gist (`gist.github.com/<user>/<id>`). The top-level `name` and `description` and each preset's `description` are optional. A plain text detach list (one package per line) works too. See [presets/example.json](presets/example.json).

```json
{
  "format": "zygisk-detach-presets",
  "version": 1,
  "name": "My list",
  "presets": [
    { "name": "Music", "description": "optional", "packages": ["com.spotify.music"] }
  ]
}
```

The app fetches a list again when it is older than 12 hours and the presets screen is opened, or when you tap Update. Files over 1 MB are refused.

### Releasing

Bump `versionName`/`versionCode` in `app/build.gradle.kts` and add a `## <version>` section to [CHANGELOG.md](CHANGELOG.md). Pushing to `main` builds the signed APK and publishes release `v<version>` with that section as its notes.

### License

Apache License 2.0, see [LICENSE](LICENSE). Original work © j-hc.

Store logos in `app/src/main/res/drawable/store_*.xml` are glyphs from [Simple Icons](https://simpleicons.org) (CC0-1.0); the F-Droid logo is © F-Droid, CC-BY-SA-3.0. They are trademarks of their owners and are used only to name the store an app came from. A store that is installed shows its own launcher icon instead.

### Download

Get the APK from [Releases](../../releases). Requires root and Zygisk. The app installs the module itself; it is also in the releases named `module-v…`.

### Signing

Release builds are signed with the key from the `SIGNING_KEYSTORE_BASE64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` and `SIGNING_KEY_PASSWORD` repository secrets. Releases from v1.6 on are signed with this permanent key, so the built-in updater can install them over each other; coming from v1.5 or a self-built copy needs a one-time reinstall. Without the secrets CI falls back to a throwaway debug key.
