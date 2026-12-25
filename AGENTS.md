# AGENTS.md

An Android app that plans public transport trips in Victoria on the phone. Kotlin draws the screens, and a Blood library answers questions about the timetable. There is no server, and people supply their own keys for live data.

The design is the [Android app prototype](https://ampcode.com/artifacts/visuals/android-app-prototype-2d93cf3c-6423-43ed-93d7-461bb3e5e84f), which Sammy approved, and the plan is the [Blood rebuild design](https://ampcode.com/artifacts/blood-rebuild-design-9b5f6a59-580e-406d-9a29-14cd71c91b36).

## Layout

- `blood/bridge` is the library. It takes `core` from `ptv_cli` at the commit in `blood/bridge/package.blood`. Anything `ptv` could use too, such as how trips are ranked, belongs in that `core` and not here.
- `app/.../planner` is the Kotlin side. `Planner` is the only class the rest of the app uses.
- The rest of `app/` has one folder per feature: `timetable` (download and daily update), `live` (key and feeds), `nearby`, `search`, `trips` and `way` (the trip under way, and its notice). `ui` holds what several of them draw with. `Parts` in `PtvApp.kt` is everything that outlives a screen, and `Screens.kt` is the way back.

## How it behaves

- Trip and stop numbers from the bridge belong to one timetable. Never save them, or ask one `Planner` about another's. The app changes to a newer timetable only on the first screen with no trip under way.
- `RefusedException` means that one question has no answer. `PlannerException` means the planner stopped, and `Timetables.ask` turns that into a screen where the rider opens the timetable again.
- The planner asks for live feeds as it needs them (`hear`), and `LiveFeeds` answers from a copy up to 25 seconds old, or 85 seconds for buses, whose feed is far larger. The key goes in one header named `KeyID`, and is saved only after Transport Victoria accepts it.
- Nothing about the rider leaves the phone. Their location goes only to the planner.
- Start `WayService` with `startService`. `startForegroundService` crashes the app when the trip ends before Android starts the service.

## The bridge

- One export, `ptvbridge_run`, holds the timetable open on a thread of its own and asks Kotlin for each question. Questions and answers are JSON. The types in `blood/bridge/*.blood` and `Messages.kt` have to match.
- C never keeps an address that Blood gave it. Blood frees a value after its last use, even while C still has the address ([717](https://github.com/anomalyco/blood/issues/717)), so `jni.c` copies everything within the call.
- A trap ends the planner. Every waiting question fails with `PlannerException`, which names the line in Blood, and the app has to make a new `Planner`. Each trap leaks the open timetable, about 41 MB ([950](https://github.com/anomalyco/blood/issues/950)), so don't restart in a loop.
- Blood hides every C symbol it doesn't export itself, which is why `JNI_OnLoad` is in `bridge.blood`.
- The library builds only for `arm64-v8a` ([335](https://github.com/anomalyco/blood/issues/335)).

## Build and check

- `./gradlew :app:assembleDebug :app:lintDebug` builds the library and the app. Lint warnings are errors.
- In `blood/`, run `blood check` and `blood lint`. The only advice expected is about the `csv` package.
- Changing the Blood version means changing `blood/workspace.blood`, `tools/install-blood.sh` and `blood/package.lock` together. Changing the core means changing its `rev` and running `blood pkg lock`. Tags in `ptv_cli` publish releases, so don't make one for this.
- The app reads timetable format 6, from `timetable-6.json` on `ptv_cli`'s `timetable` release (`Timetables.NEWEST`). A daily job there writes the format of the released `ptv`. When `ptv_cli` raises `FORMAT`, this app has to take the new core before the old file runs out.
- Orbs can't run an Android emulator, so say what still needs a phone.
