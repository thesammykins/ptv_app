# AGENTS.md

An Android app that plans public transport trips in Victoria on the phone. Kotlin draws the screens, and a Blood library answers questions about the timetable. There is no server, and people supply their own keys for live data.

The design is the [Android app prototype](https://ampcode.com/artifacts/visuals/android-app-prototype-2d93cf3c-6423-43ed-93d7-461bb3e5e84f), which Sammy approved, and the plan is the [Blood rebuild design](https://ampcode.com/artifacts/blood-rebuild-design-9b5f6a59-580e-406d-9a29-14cd71c91b36).

## Layout

- `blood/bridge` is the library. It takes `core` from `ptv_cli` at the tag in `blood/bridge/package.blood`. Anything `ptv` could use too, such as how trips are ranked, belongs in that `core` and not here.
- `app/.../planner` is the Kotlin side. `Planner` is the only class the rest of the app uses.

## The bridge

- One export, `ptvbridge_run`, holds the timetable open on a thread of its own and asks Kotlin for each question. Questions and answers are JSON. The types in `blood/bridge/*.blood` and `Messages.kt` have to match.
- C never keeps an address that Blood gave it. Blood frees a value after its last use, even while C still has the address ([717](https://github.com/anomalyco/blood/issues/717)), so `jni.c` copies everything within the call.
- A trap ends the planner. Every waiting question fails with `PlannerException`, which names the line in Blood, and the app has to make a new `Planner`. Each trap leaks the open timetable, about 41 MB ([950](https://github.com/anomalyco/blood/issues/950)), so don't restart in a loop.
- Blood hides every C symbol it doesn't export itself, which is why `JNI_OnLoad` is in `bridge.blood`.
- The library builds only for `arm64-v8a` ([335](https://github.com/anomalyco/blood/issues/335)).

## Build and check

- `./gradlew :app:assembleDebug :app:lintDebug` builds the library and the app. Lint warnings are errors.
- In `blood/`, run `blood check` and `blood lint`. The only advice expected is about the `csv` package.
- Changing the Blood version means changing `blood/workspace.blood`, `tools/install-blood.sh` and `blood/package.lock` together. Changing the core means changing its tag and running `blood pkg lock`.
- The app reads timetable format 5. When `ptv_cli` raises `FORMAT`, this app has to take the new core before the old timetable file runs out.
- Orbs can't run an Android emulator, so say what still needs a phone.
