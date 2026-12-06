# App architecture (Kotlin + Jetpack Compose)

One Activity (`app/NativeMainActivity`) hosts a Compose NavHost
(`app/navigation/XsApp.kt`). Every screen is a route in
`app/navigation/Routes.kt`; features navigate only through those builders.

Code lives in `android/app/src/main/java/com/xstreaming/`, one package per
feature:

- `app/`: the Activity, the app shell (tabs, NavHost) and `AppContainer`, the
  manual dependency container (no Hilt). A feature exposes its services
  through its own `XxxModule.get(container)` / `XxxModule.create(container)`.
- `core/`: shared, feature-agnostic code: `core/data` (MMKV key-value store,
  HTTP client, settings repository), `core/ui` (theme, palette, TV focus).
- Feature packages: `auth`, `catalog`, `library`, `chart`, `stream`,
  `xcloud`, `gfn`, `webrtc` (codec factories), `fsr` (upscaling shaders),
  `input`, `gamepad`, `platform` (settings route, updater,
  shortcuts, widget), `settings`.

Rules:

- Each feature's screens are reached through its `XxxEntry` composable; the
  shell never calls a feature's internal screens directly.
- Features depend on each other only through the contract files
  (`CatalogContract.kt`, `StreamContract.kt`, `InputContract.kt`, ...), not
  each other's internals.
- Colours come from `core/ui/Palette`; never write a colour literal in a
  feature.
- Stored data keeps the keys and JSON shapes users already have on their
  devices (MMKV `mmkv.default`): never rename a stored key or field.
