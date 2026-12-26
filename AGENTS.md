# AGENTS.md

Apps that plan public transport trips in Victoria on the phone. Each platform draws its own screens in its own language, and one Blood library answers questions about the timetable for all of them. Android is the only app so far. There is no server, and people supply their own keys for live data.

Sammy approved two designs: the [Android app prototype](https://ampcode.com/artifacts/visuals/android-app-prototype-2d93cf3c-6423-43ed-93d7-461bb3e5e84f) for what the screens do, and "Grouped" in the [Material Expressive pass](https://ampcode.com/artifacts/visuals/material-expressive-pass-c1b10eae-6b42-4112-b062-668ef2f3dcc7) for how they look and move. She then approved three more screens: "Own row" in [Replacement buses](https://ampcode.com/artifacts/visuals/replacement-buses-cdf810d4-9307-4c54-8edf-83b8087d12e4), "On the line" in [Line notices](https://ampcode.com/artifacts/visuals/line-notices-e2609ed3-f4a8-46d0-945d-2cf20f8b854c) and "Switch" in [Missed connection](https://ampcode.com/artifacts/visuals/missed-connection-4606cfe3-f4aa-4bc5-a78d-b98fc4f7972f). Then "Map and list" in [Live stop list](https://ampcode.com/artifacts/visuals/live-stop-list-7287d1c8-2cb2-4c0e-9a95-30fb39a26a08) and "First screen" in [Saved places and Settings](https://ampcode.com/artifacts/visuals/saved-places-and-settings-4bfe0862-399d-4ae2-bd53-e2536047b0ee). Then "Once it ends" in [Mobile data question](https://ampcode.com/artifacts/visuals/mobile-data-question-8ad74c0b-56da-46c2-93fb-b294d8b64041). Then "2 min before" in [Buzz before your stop](https://ampcode.com/artifacts/visuals/buzz-before-your-stop-f3e253d5-e13f-492a-b211-886ba17dd3cf) and "When I travel" in [Line alerts](https://ampcode.com/artifacts/visuals/line-alerts-117fc1e2-1c7f-4f21-a7ba-0e9876f2dfac), with delays buzzing as well as suspensions. The plan is the [Blood rebuild design](https://ampcode.com/artifacts/blood-rebuild-design-9b5f6a59-580e-406d-9a29-14cd71c91b36).

## Layout

- `blood/bridge` is the library that every platform shares: the questions and answers, and the four calls that a platform has to supply (`Phone` in `bridge.blood`). Nothing in it may name a platform. It takes `core` from `ptv_cli` at the commit in `blood/bridge/package.blood`. Anything `ptv` could use too, such as how trips are ranked, belongs in that `core` and not here.
- `blood/android` is the Android half of the bridge. `jni.c` supplies the four calls through JNI, and `android.blood` exports what Android looks for.
- `blood/pack` makes the timetable that comes inside an app, through `tools/timetable.sh`. It takes the same `core` commit as the bridge.
- `android/` is the Gradle project. `app/.../planner` is the Kotlin side. `Planner` answers questions, and `Maker` makes timetables.
- The rest of `android/app/` has one folder per feature: `timetable` (the one inside the app, the daily jobs that make a newer one, and the connections they may use), `live` (keys and feeds), `nearby`, `search`, `saved`, `settings`, `trips`, `alerts` (the lines that the rider follows, and the jobs that look after them), `map` (streets, and drawing them) and `way` (the trip under way, its map, and its notice). `ui` holds what several of them draw with. `Parts` in `PtvApp.kt` is everything that outlives a screen, and `Screens.kt` is the way back.

## How it behaves

- Each phone makes its own timetable from PTV's file (`Timetables.update`). Two thirds of that file is the lines on a map, so the app asks for the other third in pieces, as `ptv.feed.wanted` in the core tells it to, and borrows the lines from the timetable it already has or the one inside the app (`ptv.lookup.trace`). A replacement bus is new each week, so on the map it goes straight from stop to stop.
- `Published` keeps what has come so far, so a download that stops carries on another day, and it starts again when PTV's `ETag` changes. A file that no timetable can be made from is remembered by its `ETag` and not fetched again. No room on the phone is not the file's fault, and the bridge says so with `Stuck`.
- Making a timetable needs about 210 MB of memory for a few seconds. `UpdateJob` does it with nothing on the screen.
- `UpdateJob` is two daily jobs, and both need Wi-Fi that isn't metered and a battery that isn't low. One also needs a charger, and always looks for a newer timetable. The other needs no charger, and looks only in the last two weeks of the timetable.
- Only the rider can let a timetable use mobile data, and the app asks only once theirs has ended, because until then nothing is wrong. Opening the app then fetches one at once on Wi-Fi (`Timetables.refresh`). A yes covers one of PTV's files, up to the size on the button (`Loaded.most`). Past that, `Published.fetch` stops with `MobileDataException`, and the app asks again.
- Each download stays on the connection it started on (`Link.open`), because Android would otherwise move it from Wi-Fi to mobile data without a word. When the connection changes, `refresh` starts again from what has come so far.
- `about.json` says where the timetable beside it came from. `blood/pack` and `Timetables` both write it, so its fields have to match.
- Trip and stop numbers from the bridge belong to one timetable. Never save them, or ask one `Planner` about another's. The app changes to a newer timetable only on the first screen with no trip under way.
- `RefusedException` means that one question has no answer. `PlannerException` means the planner stopped, and `Timetables.ask` turns that into a screen where the rider opens the timetable again.
- The planner asks for live feeds as it needs them (`hear`), and `LiveFeeds` answers from a copy up to 25 seconds old, or 85 seconds for bus times, whose feed is far larger. The key goes in one header named `KeyID`, and is saved only after Transport Victoria accepts it.
- A second, optional key is for PTV's Timetable API, which has the notices about buses and V/Line. The bridge asks for an address without the rider's ID, and Kotlin adds that and signs it. Never log or keep a signed address.
- The rider's location goes only to the planner and onto the map, and their recent and saved places stay in the app. Two things about them leave the phone. What they type goes to Android's own address search (`PhoneAddresses`) when no stop matches it and they've paused. On most phones Google answers it. OpenStreetMap's public search doesn't allow searching as someone types. And OpenFreeMap learns which squares of the map a ride goes through, each about 4 km across, because the app downloads them (`Tiles`).
- The map of a ride is a picture that the app draws itself (`Picture`), because MapLibre alone would more than double the app's size. The bridge's `track` says where the line, the ride and its stops go, and works offline. Without the internet the line shows with no streets.
- PTV says where a vehicle was a minute or two ago, so the map trails the list of stops and says how old the place is. After 5 minutes the map stops showing it. On the morning of 26 December 2026 a third of the trams that were running had no place at all, and then the map shows the rider instead. It asks for the rider's location only while they wait or when nobody has seen the vehicle.
- A place's `id` is PTV's own stop number, so it can be saved, unlike a trip or stop number. An address has no `id` and goes to the planner by where it is (`Place.spot`), so compare places with `isSame`.
- A live feed drops each stop once the vehicle has passed it. `lateness` in `rows.blood` then goes by how late it is at the next stop, and `Follower` keeps what the feed last said about a stop. A bus can move back up its list, because PTV's feed guesses from the timetable until it hears from the bus.
- `ptv.trips.Bulletin.about` has already moved the first walk forward for a ride that will leave early. Only add to it for a late one.
- A trip carries on when the rider leaves its screen. `WayBar` shows it under the first screen, a line and a list of trips, until they tap "End trip", it ends by itself 5 minutes after arriving, or they end it from the lock screen. Only "End trip" in the app can be undone, and opening another screen gives up the undo.
- When a trip under way no longer works, the app changes it to the best other way and says why (`Switch`), and the rider can choose another. `ptv.trips.rescue` in the core finds and ranks the ways. A `Switch` keeps the trip they set out on, which comes back as a choice if live times save it.
- Replacement buses that PTV planned are in the timetable, with times and stops. Ones that start suddenly are only in a notice, with no times, so nothing may show a time for them or for what comes after (`Bused`).
- Notices come from the service alerts of trains and trams. Buses and V/Line have none without the second key.
- `WayService` holds a wake lock while a trip is under way, because a sleeping phone would never hear that the trip has changed. It asks for live times every 30 seconds with the screen on and every 60 with it off. The notice buzzes once for each change of trip, and once when 2 minutes are left of a ride (`Following.ending`), and is silent for new times. The stop before is too late to buzz on a tram, where stops are often a minute apart. PTV's guess for a bus can jump, so when a stop turns out to be 4 minutes away or more after the buzz, it buzzes again.
- A followed line is kept by its route ID, which stays the same from one timetable to the next, with where the rider was when they followed it. When every stop of the line is more than 2 km away, its screen shows that spot instead of theirs, and a trip from it starts with no walk (`Screen.Line.away`).
- `WatchJob` is two jobs, each of which runs once and sets the next. One asks PTV about trouble every 15 minutes while the rider travels, and at no other time. The other looks in the timetable at 6 pm for replacement buses that touch the next day's travel times, and needs no internet. Android runs a job late when it likes, so an alert can come later than that. Neither job is set while Android blocks the app's notices.
- Trouble buzzes, delays included, and planned works arrive in silence, so they have a channel each. An alert comes once for each notice, and never for one that was on the screen when the rider followed the line (`Follows.hear`). Notices about one service, a lift or a car park never alert.
- `Line.trains` is the train line that a replacement bus stands in for, and following the bus follows that line. `Line.live` says whether its notices come from the live feeds or need the second key.
- Android never lets an app change whether a notification channel buzzes. To change that, make a channel with a new name and delete the old one, as `WayService` does.
- Start `WayService` with `startService`. `startForegroundService` crashes the app when the trip ends before Android starts the service.

## How it looks

- Colours come from the phone's wallpaper through Material's roles, light or dark as the phone is. Name a role, or one of `ground`, `item` and `field` in `Theme.kt`, and never write a colour. The exceptions are a line's own colour, which is PTV's, the amber for warnings, which has at least 5 to 1 contrast on every surface it's used on, and the parks, water and rider on the map, which people know by their colours.
- Trains, trams and buses are each a group. `Corners` rounds a group at its ends, and `springy` rounds a piece while it's held. Springs come from `MaterialTheme.motionScheme`. Read them only while drawing, or in a layer, so that nothing is laid out again on each frame.
- The map needs a screen at least 640 dp high without large text. On any other, the stops have the room.
- Text can be twice its usual size. Past `LARGE`, things that sit side by side go one above the other (`LineAnd`), and a column of times is `timeWidth()` wide.
- A screen on its way out ignores taps (`untouchable`). Without that, three quick taps open two screens.

## The bridge

- One export, `ptvandroid_run` on Android and `ptvbridge_run` elsewhere, holds the timetable open on a thread of its own and asks Kotlin for each question. Questions and answers are JSON. The types in `blood/bridge/*.blood` and `Messages.kt` have to match.
- C never keeps an address that Blood gave it. Blood frees a value after its last use, even while C still has the address ([717](https://github.com/anomalyco/blood/issues/717)), so `jni.c` copies everything within the call.
- A trap ends the planner. Every waiting question fails with `PlannerException`, which names the line in Blood, and the app has to make a new `Planner`. Each trap leaks the open timetable, about 41 MB ([950](https://github.com/anomalyco/blood/issues/950)), so don't restart in a loop.
- Blood hides every C symbol it doesn't export itself, which is why `JNI_OnLoad` is in `android.blood`. It also leaves out what a dependency exports, so `blood/android` exports the shared `serve` again.
- On Android the library builds only for `arm64-v8a` ([335](https://github.com/anomalyco/blood/issues/335)).

## Adding a platform

1. Give it a folder beside `android/`, such as `ios/` for an Xcode project that covers iPhone and iPad.
2. Supply `ptvbridge_next`, `ptvbridge_hear`, `ptvbridge_take` and `ptvbridge_answer` in C or Swift, with the rules in `bridge.blood`. Then call `blood_thread_enter` and `ptvbridge_run` on a thread of its own.
3. On Apple platforms, link the bridge as a static library, one per slice: `blood build ptvbridge --release --emit staticlib --target ios-arm64 -o libptvbridge.a`, and `ios-sim-arm64` for the simulator. A platform that needs exports of its own gets a package beside `blood/android`.
4. Read what the messages mean from the Blood types, and get the timetable the way Android does, with `ptvbridge_prepare`.

## Build and check

- In `android/`, `./gradlew :app:assembleDebug :app:lintDebug` builds the library and the app. Lint warnings are errors.
- `tools/sign-android.sh OUT.apk` signs the release build. The key is in the Amp project's secrets, and an app signed with another key can't be updated from it. Raise `versionCode` for every build that someone installs.
- `app/src/main/baseline-prof.txt` lists what Android compiles ahead of time. It covers all of the app's own code, so new screens need no entry.
- In `blood/`, run `blood check` and `blood lint`. The only advice expected is about the `csv` package.
- Changing the Blood version means changing `blood/workspace.blood`, `tools/install-blood.sh` and `blood/package.lock` together. After changing the core's `rev`, run `blood pkg lock`. Tags in `ptv_cli` publish releases, so don't make one for this.
- Run `./gradlew :app:buildTimetable --rerun` before a build that people install, so the timetable inside it is PTV's newest. Without `--rerun` it stays as it was until the core changes.
- Changing the core means changing `rev` in both `blood/bridge/package.blood` and `blood/pack/package.blood`. A timetable in another format is replaced by the one inside the app.
- Versions up to 0.7 read `timetable-7.json` on `ptv_cli`'s `timetable` release instead. Nothing refreshes it any more, so they stop working after 28 March 2027.
- Orbs can't run an Android emulator, so say what still needs a phone.
