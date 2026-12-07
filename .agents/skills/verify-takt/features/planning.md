# Restored planning and reminders

After restoring a backup, Today and Calendar show the restored plan and Android can deliver reminders from it.

## Sub-features

- `planning-first-frame` verifies the initial visible plan after restore.
- `planning-reminder` observes a real Android reminder with the Activity in the background.

## How to get to it (user POV)

- First launch → **Restore from Documents/Takt** → finish local setup → **Today** and **Calendar**.
- **Settings → Notifications**, then leave the app before a scheduled reminder.

## Driving it with T3 Device and Gradle

Preconditions: empty disposable emulator, synthetic backup with a known course and dated lesson, and a scratch Documents/Takt folder. For delivery, grant notification and exact-alarm permission on that emulator via the bound device command or system Settings.

- Drive setup with `snapshot -i` and `press "@eN" --settle`, then verify the restored course and lesson in both destinations without restarting. Reopen with `"$takt_device" open com.kpyruy.takt.dev --relaunch` for the persistence check.
- Run `UisRestoredSemesterTest,ReminderCoordinatorNativeTest` through `:app:connectedDebugAndroidTest` with their full `com.kpyruy.takt.app` class names. For an actual delivery opt in separately:

  ```bash
  ./gradlew :app:connectedDebugAndroidTest \
    -Pandroid.testInstrumentationRunnerArguments.class=com.kpyruy.takt.app.ReminderDeliveryEndToEndTest \
    -Pandroid.testInstrumentationRunnerArguments.reminderSystemAlarm=true
  ```

## Gotchas

- The Android runner normally marks onboarding complete, so its standard tests do not prove fresh onboarding. The delivery opt-in assumes both permissions and can be skipped if either is missing. Require an actual executed test and a posted notification as proof.
