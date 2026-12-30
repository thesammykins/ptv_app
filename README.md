# Connie

Connie plans public transport trips in Victoria on the phone. There's an app for Android and one for iPhone and iPad. They open on a map of every train and tram line with what's running on them, and the lines leaving near you, with the next half hour of each on a strip that says which ones you can still walk to. Tap a train, tram or bus on the map to see its trip and get on it. They find trips between any two stops, stations or addresses, and follow the trip stop by stop and on a map while you travel, on the lock screen too. On a walk the map turns to face the way you do. They can tell you out loud when to get off, each step of the way or every turn of a walk, only in your headphones unless you say otherwise. There are three widgets for the home screen: the lines near you, one line that you pick, and when to leave for home or work.

Nobody needs a server. A timetable comes inside the app, so it works offline from the start, apart from the streets on the map, which come from [OpenFreeMap](https://openfreemap.org). For live delays and cancellations, people add their own free Transport Victoria Open Data key. A second free key, for PTV's Timetable API, adds notices about buses and V/Line.

Someone who does run a server, with [`ptv server`](https://github.com/thesammykins/ptv_cli/blob/main/docs/server.md), can invite other phones to it. It has one set of keys for all of them, sends only the bus lines that a phone asks about, and has the timetable ready made, which is 6 MB instead of 100. When it's down, each phone carries on by itself. A server can also tell a phone about trouble on its rider's lines within about a minute, instead of every 15. On Android that takes the free [ntfy](https://ntfy.sh) app as well.

PTV publishes a new timetable about once a week. The apps look for one each day while the phone is charging on Wi-Fi, fetch the 100 MB they need of PTV's 290 MB file, and make their own timetable from that. In a timetable's last two weeks any Wi-Fi will do. If it ends before the phone has had either, opening the app fetches a new one straight away on Wi-Fi, and asks before using mobile data.

| Folder | What it is |
| --- | --- |
| `android/` | The Android app, in Kotlin and Compose |
| `ios/` | The app for iPhone and iPad, in Swift and SwiftUI |
| `blood/bridge/` | The planner every app shares, with no platform code in it |
| `blood/android/` | What connects the planner to Kotlin |
| `blood/apple/` | What connects the planner to Swift |
| `blood/pack/` | Makes the timetable that comes inside an app |

The planner is written in Blood and comes from the [`ptv` command](https://github.com/thesammykins/ptv_cli), so the apps and `ptv plan` choose the same trips.

The iPhone app is newer and does less. It has the lines near you, trips, saved places, and following a trip on the lock screen with a buzz before your stop. It tells you the evening before when buses will replace trains on a line you follow. It also looks for sudden trouble while you travel, but only when iOS lets it, which can be hours apart. A server can make those alerts come within about a minute, in this app or in ntfy. In this app they come through a relay that isn't running yet, because it needs a push key from Apple. It hasn't been tried on a real iPhone. Its map comes from Apple instead of OpenFreeMap, and so do addresses and the walks at either end of a trip, turn by turn.

## Build the Android app

In an Amp orb, `.agents/setup` installs everything. Elsewhere you need JDK 21, the Android SDK with NDK 29.0.14206865, and the Blood compiler that `tools/install-blood.sh` installs.

```sh
cd android
./gradlew :app:assembleDebug
```

The first build downloads PTV's timetable. Later ones reuse it until you run `./gradlew :app:buildTimetable --rerun`, which gets the newest.

It needs a 64-bit ARM phone with Android 12 or later. Blood can't build for x86-64 emulators yet.

## Build the iPhone app

You need a Mac with Xcode 27 or later, and the Blood compiler.

```sh
tools/install-blood.sh
(cd blood && ~/.blood/bin/blood pkg fetch)
open ios/Ptv.xcodeproj
```

Xcode builds the planner itself. The first build also downloads PTV's timetable. Later ones reuse it until you delete `ios/build/timetable`.

It needs iOS 26 or later.
