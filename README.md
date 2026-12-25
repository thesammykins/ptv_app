# PTV for Android

An app for Victorian public transport that plans trips on the phone. It opens on the lines leaving near you, finds trips to any stop or station, and shows the next step on the lock screen while you travel.

It has no server. It downloads PTV's timetable as one 5 MB file and works offline after that. For live delays and cancellations, people add their own free Transport Victoria Open Data key.

The planner is written in Blood and shared with the [`ptv` command](https://github.com/thesammykins/ptv_cli). The screens are Kotlin.

The app hasn't run on a real phone yet. It also needs a timetable file that only the next release of `ptv` will publish, `timetable-6.json`, so until then it stops at "Connect to the internet to get the timetable".

## Build it

In an Amp orb, `.agents/setup` installs everything. Elsewhere you need JDK 21, the Android SDK with NDK 29.0.14206865, and the Blood compiler that `tools/install-blood.sh` installs.

```sh
./gradlew :app:assembleDebug
```

The app needs a 64-bit ARM phone with Android 12 or later. Blood can't build for x86-64 emulators yet.
