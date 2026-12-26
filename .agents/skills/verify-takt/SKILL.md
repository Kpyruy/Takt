---
name: verify-takt
description: Verify Takt's native Android UI, scheduling, backup restore, and UIS exam flows through the app with T3 Device and existing Android instrumentation tests.
---

# Verify Takt

Read [the feature map](features/README.md) and Takt's [verification chapter](../takt-engineering/references/verification-release.md). Use the release-derived Dev package for interactive checks and a separate disposable emulator for synthetic instrumentation. The debug test runner seeds real app storage.

## Launch

1. Run `device_list`, pick the explicitly scoped Android emulator, and record its current ID, name and boot state. Check `open` for other owners. Keep live account testing in its own session with no instrumentation or reset. For a new disposable AVD with low physical write load, use [the RAM-backed recipe](features/README.md#disposable-avd-on-tmpfs).
2. Build from the checkout under test. On kpyr's workstation these are the verified SDK and JDK locations:

   ```bash
   export JAVA_HOME=/home/kpyr/.cache/takt-tools/jdk17
   export PATH="$JAVA_HOME/bin:$PATH"
   export ANDROID_HOME=/home/kpyr/Android/Sdk
   java -version
   ./gradlew --max-workers=2 :app:assembleDev
   ```

3. Use T3 `device_open` with `hostId` and the current `deviceId`. Copy its exact `agentDevice.command` into a shell variable named `takt_device`. Run `"$takt_device" apps` to check the installed packages. On a disposable target install with `"$takt_device" install com.kpyruy.takt.dev "$PWD/app/build/outputs/apk/dev/app-dev.apk"`, then `"$takt_device" open com.kpyruy.takt.dev`.
4. On an empty emulator choose **Start locally**, select English in setup, choose **Next** and **Start without a tour**. If the Android permissions guide appears, choose **Continue** to leave permissions unchanged. Use `snapshot -i` between steps. Ready means the **Today** content and **Calendar** navigation are visible, with no pending setup or unlock prompt. With an authorized live UIS installation, if a device or UIS login gate blocks inspection, use the private secret workflow or let the owner unlock it. See [UIS exams](features/uis-exams.md).

## Doctor

- Run T3 `device_list` and confirm only the intended target will be driven. An AVD can appear under its configured name while stopped and as `emulator-NNNN` while running. If `device_open` reports a stale ID, use the new ID only after matching the displayed AVD name and checking ownership.
- Run `"$takt_device" apps` and `"$takt_device" snapshot -i` in the open app. Confirm Dev identity and known setup state before advancing. Check the build with `"$ANDROID_HOME/build-tools/35.0.0/aapt" dump badging app/build/outputs/apk/dev/app-dev.apk` and record `git rev-parse HEAD`.
- `avdmanager` runs in the device host environment. Gradle's shell `JAVA_HOME` alone does not configure that host. When device discovery says Java is missing, verify `java -version` in the host's PATH and use an existing JDK 17. T3 uses the SDK's own ADB. Use `timeout 5s "$ANDROID_HOME/platform-tools/adb" devices -l` for read-only connectivity diagnosis. If ADB sees the correct emulator but the bound command still times out after the permitted recovery, record the error and stop using the device for that run.
- On the 8-thread workstation, finish Gradle builds before a cold boot and keep to one emulator at a time. If the desktop stutters, sample QEMU and Gradle CPU separately over a few seconds. Check available RAM and swap activity before opening another target.
- If Samsung activity spikes, compare the write delta from `/sys/block/nvme1n1/stat` field 7 (512-byte sectors) with `/proc/<qemu-pid>/io` `write_bytes` over a few seconds. If the run's AVD owns the load and UI checks are blocked, close that AVD with `device_close(shutdown=true)`, then remeasure. The old QA AVD produced 244 MB/s of 247 MB/s total on Samsung while automation timed out. After shutdown Samsung dropped to 0.02 MB/s. A clean cold boot with disk-backed AVD data later produced 118 MB/s on WDC over a four-second window. For short runs use a fresh tmpfs-backed AVD, leave room for Android RAM and monitor both physical drives and swap.

## Drive

- Use the bound `"$takt_device" snapshot -i`, `"$takt_device" press "@eN" --settle` and `"$takt_device" fill "@eN" "value" --settle` commands from `device_open`. Replace `@eN` with the current snapshot's exact ref and refresh after transitions. Use `device_screenshot` to inspect the screen. Run `help <command>` on the same bound CLI for gestures or recording.
- Run the repository's existing instrumentation on a separate explicitly selected, disposable API 35 target. Use T3 `device_open` for the target. For connected tests ensure the desired emulator is the only connected device before running Gradle and record its serial. Tests can install `com.kpyruy.takt` and `.test` and seed state through `TaktTestRunner`. Example for month navigation:

   ```bash
   ./gradlew :app:connectedDebugAndroidTest \
     '-Pandroid.testInstrumentationRunnerArguments.class=com.kpyruy.takt.app.CalendarPolishTest#monthFollowsDragThenSettlesInTheRequestedDirection'
   ```

## Evidence

Keep evidence outside the checkout: `takt_evidence=$(mktemp -d "\${TMPDIR:-/tmp}/takt-verify.XXXXXX")` and `chmod 700 "$takt_evidence"`. Record commit, APK metadata, target ID, entry path, action and expected versus observed result. On fictional data save before/after snapshots and `"$takt_device" screenshot "$takt_evidence/after.png"`. Copy connected test reports and XML out of `app/build/reports/androidTests/connected/` and `app/build/outputs/androidTest-results/connected/` before cleanup. A compile, skipped test or empty result without a healthy load is insufficient. Verify persisted changes by reopening or via test assertions against the actual store. Use HTTP fixtures for UIS writes, and avoid recording authentication, student identities, or unredacted account screens from a live session.

## Cleanup

Copy evidence before closing. Close only the Device session opened for this run with `device_close`; pass `shutdown=true` only for an emulator this run booted. After the AVD exits, remove only the scratch AVD created for the run with `avdmanager delete avd --name "$takt_avd"`. Preserve usable local account state, existing backups and the separate evidence files. Confirm the artifacts still exist after teardown.

## Validation status

On 2026-12-06, an empty API 35 tmpfs AVD passed Dev installation, launch, local onboarding, Calendar Month navigation to January and return to the selected current day in December. Before/after accessibility snapshots and a screenshot survived cleanup. Instrumentation on a separate debug package on that disposable emulator passed `UisExamWorkflowTest` and `UisAccountLifecycleTest` (4 tests). The SDK, ADB, emulator executable and Android system image were on the WDC home SSD. Fixture tests covered UIS state changes; live UIS was outside this proof.
