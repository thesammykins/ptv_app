# PTV for Android

An app for Victorian public transport that plans trips on the phone. It has no server: it downloads PTV's timetable as one 5 MB file and works offline after that. For live delays, people add their own free Transport Victoria Open Data key.

The planner is written in Blood and shared with the [`ptv` command](https://github.com/thesammykins/ptv_cli). The screens are Kotlin. Nothing opens yet: so far this repo holds the planner and the Kotlin code that talks to it.

## Build it

In an Amp orb, `.agents/setup` installs everything. Elsewhere you need JDK 21, the Android SDK with NDK 29.0.14206865, and the Blood compiler that `tools/install-blood.sh` installs.

```sh
./gradlew :app:assembleDebug
```

The app needs a 64-bit ARM phone with Android 12 or later. Blood can't build for x86-64 emulators yet.
