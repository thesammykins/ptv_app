# PTV app

Apps for Victorian public transport that plan trips on the phone. They open on the lines leaving near you, find trips to any stop, station or address, and follow the trip stop by stop and on a map while you travel, on the lock screen too.

There is no server. An app downloads PTV's timetable as one 6 MB file and works offline after that, apart from the streets on the map, which come from [OpenFreeMap](https://openfreemap.org). For live delays and cancellations, people add their own free Transport Victoria Open Data key. A second free key, for PTV's Timetable API, adds notices about buses and V/Line.

| Folder | What it is |
| --- | --- |
| `android/` | The Android app, in Kotlin and Compose |
| `blood/bridge/` | The planner every app shares, with no platform code in it |
| `blood/android/` | What connects the planner to Kotlin |

The planner is written in Blood and comes from the [`ptv` command](https://github.com/thesammykins/ptv_cli), so the apps and `ptv plan` choose the same trips. Only Android has an app so far. The shared planner also builds for iPhone and iPad, and [AGENTS.md](AGENTS.md#adding-a-platform) says how to add an app for them.

## Build the Android app

In an Amp orb, `.agents/setup` installs everything. Elsewhere you need JDK 21, the Android SDK with NDK 29.0.14206865, and the Blood compiler that `tools/install-blood.sh` installs.

```sh
cd android
./gradlew :app:assembleDebug
```

It needs a 64-bit ARM phone with Android 12 or later. Blood can't build for x86-64 emulators yet.
