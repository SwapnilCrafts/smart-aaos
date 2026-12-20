# Smart AAOS

A hands-on **Android Automotive OS** project built to explore where the
app layer ends and the platform layer begins — vehicle data via VHAL,
car audio and media, Car App Library templates, and surface rendering.

Runs natively on the car's head unit (no phone required), with a second
module targeting Android Auto projection.

Companion documents:

- **[AAOS_MASTER.md](AAOS_MASTER.md)** — **start here.** One file, 133
  questions in learning order, from "what is AAOS" to Soong and tombstones.
  Plain language, a memory hook on the hard ideas, a command cheat sheet, and
  an appendix of nine facts that earlier notes got wrong. Supersedes
  INTERVIEW.md.
- **[FINDINGS.md](FINDINGS.md)** — the permission model, real VHAL property
  types and units, and several platform behaviours that contradict what the
  documentation implies.
- **[GUIDE.md](GUIDE.md)** — what each file does, and every command needed to
  build, run and test the app on an emulator.
- **[INTERVIEW.md](INTERVIEW.md)** — the earlier question list, kept for its
  JD analysis. Everything in it is now inside AAOS_MASTER.md.

---

## Screenshots

AAOS API 35 emulator, 1280×720, driver signed in as user 10.

| Drive tab, parked | Drive tab, driving |
|---|---|
| ![Drive tab while parked](docs/screenshots/drive.png) | ![Drive tab while driving](docs/screenshots/drive-driving.png) |
| Climate and Audio first; four rows, so the host never scrolls the list. | Gear D at 60 km/h: the cluster is locked until the car is parked. |

| Climate (VHAL writes) | Audio zones |
|---|---|
| ![Climate grid for the driver seat](docs/screenshots/climate.png) | ![Volume groups for the cabin zone](docs/screenshots/audio.png) |
| One seat at a time. Power and the seat switch sit in the header, so the grid fits one row and a live refresh never moves a tile. | One tile per volume group in the selected audio zone; tap a group for quieter, louder and mute. |

---

## Vehicle data: what is live, and what cannot be

The most useful thing this project taught me. Verified on an AAOS API 35
emulator with `cmd car_service get-carpropertyconfig`.

| Signal | Source | Why |
|---|---|---|
| Gear, ignition, parking brake | **live VHAL** | `CAR_POWERTRAIN` is `protectionLevel:normal` |
| Make, model, year, fuel capacity | **live VHAL** | `CAR_INFO` is `normal` |
| Speed, fuel, battery | **live VHAL** | `CAR_SPEED` / `CAR_ENERGY` are `dangerous` — a runtime request, like location |
| Custom vendor properties | **live VHAL**, platform-signed or privileged | `CAR_VENDOR_EXTENSION`; defined in a JSON config this project installs |
| RPM, odometer, VIN | **live VHAL**, platform-signed or privileged | `CAR_ENGINE_DETAILED` / `CAR_MILEAGE` / `CAR_IDENTIFICATION` are `signature\|privileged`; simulated on a debug-key install |
| Climate writes, car audio zones | **live**, platform-signed or privileged | `CONTROL_CAR_CLIMATE`, `CAR_CONTROL_AUDIO_VOLUME`, `CAR_CONTROL_AUDIO_SETTINGS` |

Since the integration branch both apps are **platform-signed** by default
(`tools/make-platform-keystore.sh` once). On the emulator's test-keys image
that alone grants every `signature|privileged` permission above, even for a
plain `/data` install; no `/system/priv-app` push is needed.

The middle row is the part worth knowing. I assumed for a long time that
everything interesting in the VHAL was privileged, because a missing
permission and an unobtainable one produce the *same* symptom:
`CarPropertyManager` reports the property as unsupported rather than
throwing. Speed and fuel were never blocked — the manifest declared them
and nothing ever called `requestPermissions()`. Only engine internals and
the vehicle's identity truly require a privileged install.

Every getter degrades to a simulated value rather than failing, so the UI
stays usable either way:

```
getGear (VHAL): P                 <- real
isEngineOn (VHAL): true           <- real
getRpm (simulated): 800.0 RPM     <- privileged, fell back
```

`VehicleHalManager.logAvailability()` prints the live/blocked split per
property at startup.

---

## Architecture

Vehicle data flows **one way, by push** — nothing polls.

```
                VHAL  (vehicle hardware / emulator)
                  |
                  |  property event
                  v
         CarPropertyManager.registerCallback
                  |                                VehicleHalManager
                  v
         VehicleDataService  --- simulated fallback for blocked properties
                  |
                  |  IVehicleDataCallback  (oneway AIDL)
                  v
         VehicleRepository   (VehicleSnapshot + listeners)
                  |
                  v
          VehicleViewModel   (LiveData)
                  |
                  v
   Screens  (Car App Library templates)
            TabTemplate: Drive / Music / Go / Info
            Drive -> Climate, Audio  (see below)

   VehicleDataService is android:singleUser: it runs in user 0 (the headless
   system user) while the UI runs as the driver, user 10.

   Climate and audio, shared by both front-ends via :vehicle-core:

   VHAL HVAC_*  /  CarAudioService
                  |
   CarHvacController / CarAudioServiceController   (one per process)
                  |  StateFlow<HvacState / CarAudioState>
   HvacPresenter / AudioPresenter   (pending targets, UI state; JVM-tested)
          |                                   |
   Smart AAOS: ClimateScreen,          Vehicle (vehicle-hmi): Compose,
   AudioZonesScreen (templates,         HiltViewModel wraps the presenter
   Screen lifecycleScope)

   Media path, independent of the above:

   SmartMusicService (MediaBrowserServiceCompat + MediaSessionCompat)
                  |
                  v
   ExoPlayer / Media3  ->  car speakers
```

Requests still travel the other way as plain AIDL calls — vehicle info
(`getMake`, `getVin`), and the simulation hooks used by the debug harness.


Two modules, same `applicationId`:

| Module | Target | Entry point |
|---|---|---|
| `automotive` | **Smart AAOS**, the main app: native AAOS head unit, platform-signed. Drive / Music / Go / Info, plus Climate and Audio | `SmartCarAppService` -> `SmartSession` -> `HomeScreen` |
| `vehicle-core` | Android library: VHAL climate and car audio controllers, state, presenters. Used by `automotive` and `vehicle-hmi` | no entry point; 32 JVM tests |
| `app` | Phone + Android Auto | `MainActivity` + `PhoneCarAppService` |
| `systemui-overlay` | Car System UI restyling | an RRO — resources only, no code |
| `vehicle-hmi` | OEM-style vehicle app, platform-signed, Compose + Hilt: **Climate** (VHAL writes) and **Audio** (zones, volume groups, mute via `CarAudioManager` system API) | `HvacActivity` (own package `com.swapnil.smart.aaos.hvac`) |

Setup for both platform-signed apps: run `tools/make-platform-keystore.sh`
once; every build is then signed with the AOSP test platform key. Switching an
existing debug-key install to it is a signature change, so uninstall first.
`tools/install-hvac-system-app.sh` (priv-app install, needs a
`-writable-system` AVD) is only needed for a release-keys image.
`vehicle-hmi/Android.bp` shows how the same APK would be integrated into a
system image with `android_app_import`.

---

## What it demonstrates

**Platform / OS level**
- Installed as a privileged system app (`/system/priv-app` + a
  privapp-permissions allowlist) to reach `signature|privileged` properties
- Custom vendor VHAL properties added by JSON config — read, write, subscribe
- Car System UI restyled with a platform-signed RRO, the way an OEM rebrands
  without forking AOSP
- Perfetto profiling: found that a hand-pushed priv-app APK never gets dexopt,
  costing ~40% of main-thread startup work

**Vehicle / platform**
- `CarPropertyManager` reads with correct types and units, config-gated
  availability, and graceful degradation
- Permission protection levels and the privileged-app boundary
- An **AIDL service** boundary (`IVehicleDataService`) with Binder IPC,
  isolating the HAL from the UI
- `CarUxRestrictions` / driving-state awareness and driver-distraction
  gating

**Media**
- `MediaBrowserServiceCompat` + `MediaSessionCompat` + Media3 ExoPlayer
- Full **audio focus** handling: GAIN, LOSS, LOSS_TRANSIENT and
  LOSS_TRANSIENT_CAN_DUCK (ducks to 20% instead of pausing)
- Foreground service with a MediaStyle notification and media buttons
- `playFromSearch` for Assistant voice control
- Local library via MediaStore, with `READ_MEDIA_AUDIO` requested through
  the car host (the automotive module has no `Activity`)

**Car App Library / UI**
- `TabTemplate`, `ListTemplate`, `PaneTemplate`, `GridTemplate`,
  `PlaceListMapTemplate`, `MapTemplate`
- Custom **`SurfaceCallback`** rendering with pan/zoom, honouring the
  host's `onStableAreaChanged` safe area
- Correct back handling via `CarContext.getOnBackPressedDispatcher()`
- Navigation **handed off** to the platform maps app via a `geo:` intent
  rather than reimplemented

---

## Features

- Music: song list, playback, play/pause/next/previous, progress,
  background playback, voice search, local device library
- Drive: live climate summary, gear and ignition from VHAL, drawn gauges,
  odometer
- Climate: temperature, fan and A/C per seat (driver, passenger), cabin
  power; writes go to the VHAL and the screen follows its echo
- Audio: volume and mute per volume group, per audio zone (cabin, rear seats)
- Driving restrictions: the Music list trims to the host's
  `ConstraintManager` list limit while moving, and the parked-only tools
  (Vendor Properties, Simulation, Dashboard) lock with an explanation
- Go: destination picker on the host's real map, drawn route preview on
  an app-rendered surface, hand-off to the installed navigation app
- Info: diagnostics with live vehicle info, dashboard, and a simulation
  harness for driving faults and alerts

---

## Running it

Requires Android Studio and an AAOS emulator with API 35+ and a test-keys
(userdebug) image. The automotive module's minSdk is 35, because
`:vehicle-core` uses the Android 15 `CarPropertyManager` API.

```bash
git clone https://github.com/SwapnilCrafts/smart-aaos.git
# open in Android Studio, sync, select the `automotive` run configuration
```

Useful checks once it is running:

```bash
# which properties are genuinely live
adb logcat -s SmartAAOS_VHAL:D | grep Availability

# voice search (note: service lives in the .media package)
adb shell am start-foreground-service \
  -a android.media.action.MEDIA_PLAY_FROM_SEARCH \
  -n com.swapnil.smart.aaos/.media.SmartMusicService \
  --es query 'Kesariya'

# media buttons
adb shell input keyevent 85   # play/pause
adb shell input keyevent 87   # next

# set a location for the map (longitude first)
adb shell cmd location set-location-enabled true --user 10
adb emu geo fix 72.8777 19.0760
```

### Real RPM, odometer and VIN

With the platform keystore in place (above) these are live on a normal
install. The user-0 service also needs the runtime speed and energy grants in
user 0, where no dialog can appear:

```bash
adb shell pm grant --user 0 com.swapnil.smart.aaos android.car.permission.CAR_SPEED
adb shell pm grant --user 0 com.swapnil.smart.aaos android.car.permission.CAR_ENERGY
```

The older route, still useful for a release-keys image, is a privileged
system app install. One-time setup per emulator:

```bash
# boot the AVD writable (needs a userdebug image and a few GB free)
emulator -avd <your-aaos-avd> -writable-system -no-snapshot-load

./gradlew :automotive:assembleDebug
./tools/install-as-privileged-app.sh      # pushes to /system/priv-app, reboots
./tools/revert-privileged-app.sh          # to undo
```

Afterwards the normal Android Studio run/install loop keeps working and the
privileged permissions stick. Then feed the VHAL real values:

```bash
# 31 m/s = 111.6 km/h, at 5 Hz for 180 s
adb shell cmd car_service inject-continuous-events 291504647 31 -s 5 -d 180
adb shell cmd car_service inject-continuous-events 291504901 5600 -s 5 -d 180
```

Note that a single `inject-vhal-event` does not stick for CONTINUOUS
properties like speed and RPM — the VHAL's own generator overwrites it.
`inject-continuous-events` is the one that works.

Driving faults and alerts are triggered from **Info -> Simulation**
(overspeed, engine fault, low fuel, manual DTC), since the alert
thresholds are never crossed by normal simulated driving.

Every command, with a description of what it does and why, is collected in
[GUIDE.md](GUIDE.md). The reasoning behind each finding is in
[FINDINGS.md](FINDINGS.md).

---

## Honest notes

- **This is a learning demo, not a shippable product.** It deliberately
  spans several car app categories (media *and* navigation *and* a
  dashboard). A real app declares exactly one category, and a dashboard
  is not a third-party category at all. Kept combined on purpose, to
  cover more of the platform surface in one project.
- **RPM, odometer, VIN, climate and audio need platform signing** (the
  default build, with the keystore) or a privileged install
  (`tools/install-as-privileged-app.sh`). With a debug key they fall back to
  simulated values or an "unavailable" screen: a permission boundary, not a
  missing feature. The platform key is the public AOSP test key, so this only
  works on test-keys images like the emulator.
  Usefully, the privileged install is one-time: an ordinary
  `installDebug` afterwards keeps the privileged permissions, because the
  package counts as an updated system app.
- **The empty band below list screens is a host reserve** of 121 dp,
  measured density-invariant, and cannot be removed from the app. Only
  surface-based templates use the full screen height.
- **Gauges are hard to read in list rows.** `Row.setImage()` is an icon
  slot, so a 360x360 bitmap is scaled to a thumbnail. `GridTemplate` with
  `IMAGE_TYPE_LARGE` is the fix.
- **The Android Auto module is untested** — that needs a physical phone
  with the Desktop Head Unit.

---

## Roadmap

- [x] Media playback, audio focus, voice search, background playback
- [x] Local device library via MediaStore
- [x] Real VHAL reads with correct types, units and graceful fallback
- [x] AIDL vehicle service boundary
- [x] Surface-rendered map with safe-area insets and back handling
- [x] Navigation hand-off to the platform maps app
- [x] `CarUxRestrictions` listener (diagnostics only — reports another display)
- [x] Simulation harness for faults and alerts
- [x] `CarPropertyManager.registerCallback` subscriptions instead of polling
- [x] Car audio: explicit `AudioAttributes` routing + capability report
      (zones and volume groups are `signature|privileged` — see FINDINGS.md)
- [x] Gauges on `GridTemplate` for legibility
- [x] Runtime car permissions requested properly, making speed / fuel /
      battery live on a normal install
- [x] Privileged system app install for RPM / odometer / VIN, scripted in
      `tools/` — all 14 properties now read live VHAL
- [x] Custom vendor VHAL properties (read, write, subscribe) via JSON config —
      no C++ or AOSP build required, see `tools/install-vendor-properties.sh`
- [ ] Custom vendor property implemented in C++ inside the VHAL. The C++ can
      be written anywhere; only *building* it needs Linux, since it depends on
      Soong and AOSP's headers and AOSP does not build on macOS.
- [x] Perfetto startup profiling; found and fixed a 40% startup regression
      caused by the privileged install skipping dexopt
- [x] Car System UI customised with a platform-signed RRO — no AOSP build
- [ ] Car System UI *behaviour* changes, which do need a platform build
- [ ] Android Auto verification via DHU

---

## Tech

Kotlin · Android Automotive OS · Car App Library 1.7.0 · `android.car` /
`CarPropertyManager` · AIDL · MediaBrowserServiceCompat ·
MediaSessionCompat · Media3 ExoPlayer · AGP 8.13.2 · minSdk 29 ·
compileSdk 36

## Developer

**Swapnil Patil** — [@SwapnilCrafts](https://github.com/SwapnilCrafts)

## License

MIT
