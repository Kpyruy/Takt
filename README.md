# Takt

Takt is an offline-first Android study planner for university schedules, grades, deadlines, and study progress. Connect STU UIS to bring your study records and timetable into the app.

[Download Takt for Android](https://github.com/Kpyruy/Takt/releases/latest)

## Screenshots

Captured in Takt 0.6.0 on an Android 15 emulator in English with fictional study data. A fresh installation starts with an empty study plan.

| Today | Calendar |
| :---: | :---: |
| <img src="docs/screenshots/v0.6.0/today.png" alt="Today with classes and upcoming work" width="260"> | <img src="docs/screenshots/v0.6.0/calendar.png" alt="Calendar with a weekly timetable" width="260"> |
| Exam preparation | Study progress |
| <img src="docs/screenshots/v0.6.0/exam.png" alt="Subject exam preparation and grade targets" width="260"> | <img src="docs/screenshots/v0.6.0/studies.png" alt="Studies with credits and progress by semester" width="260"> |
| What's New | Appearance |
| <img src="docs/screenshots/v0.6.0/whats-new.png" alt="What's New showing the UIS exams illustration" width="260"> | <img src="docs/screenshots/v0.6.0/appearance.png" alt="Appearance settings for themes and navigation" width="260"> |

## What's new in 0.6.0

- **UIS exams** show available places, registration status, and a confirmation before you cancel. Schedule auto-registration for a chosen slot and get notified of the result or when you need to sign in again.
- **Exam history** keeps past attempts visible after the time slot disappears from UIS. Registered exams appear as timed events in Today and Calendar. After the exam, Takt shows the attempt under Awaiting grade until it can sync the result.
- **Official days off** appear in Today and Calendar. Expand a day-off card to see which classes were cancelled.
- **Tasks in Today** support long-press actions. Open a task, change its status, or record a grade from the same screen.
- **Selective restore** shows the changes for your selected sections before applying them.
- **What's New** opens after an update. Reopen it from the icon beside your installed version in App updates.

## Backups

Backups can include your study plan, university records, course folder links, and downloaded-file associations. When moving devices, copy the downloaded documents in `Documents/Takt/<COURSE_CODE>` separately and reconnect the folder in Takt.

## Install

Download the signed APK from [Releases](https://github.com/Kpyruy/Takt/releases/latest). Takt supports Android 8.0 and newer. Back up `Documents/Takt` before replacing a debug build: a release APK has a different signing key and cannot update a debug installation in place.

## STU UIS and privacy

UIS is optional. Takt can import your study plan, subjects, progress, grades, academic periods, and timetable. Manage refresh timing in Settings. Background checks need a usable UIS session, and auto-registration also depends on Android's job scheduling and network access.

Takt encrypts the saved UIS credentials with Android Keystore and uses your phone's biometric or screen lock to unlock the connected app. By default the UIS session lives in memory. You can turn on **Settings → Automatic UIS updates → Keep UIS connected** to save an encrypted session on this phone. This lets Takt check grades and run scheduled registrations after a restart while UIS accepts the session. If UIS requires a new sign-in, open Takt to authenticate. Turning the option off or closing the UIS session removes the saved session. Backups exclude credentials and cookies.

## Modules

- `app` — Android entry point and navigation shell
- `core:model` — Android-free domain models and calculations
- `core:database` — Room database, entities, and DAOs
- `core:data` — repositories and local data orchestration
- `core:ui` — shared Compose theme and reusable UI components
- `feature:home` — dashboard and today's timetable
- `feature:calendar` — timetable/calendar
- `feature:subjects` — subjects and grade tracking
- `feature:studyplan` — student profile, study history, credit progress and university finances
- `feature:settings` — app preferences, language, and backup controls

## Build locally

Use JDK 17, Android SDK platform 35 and build tools 35.0.0. Set `ANDROID_HOME` to your SDK directory, or put `sdk.dir=/absolute/path/to/Android/Sdk` in the ignored `local.properties` file.

```sh
./gradlew :app:assembleDebug
./gradlew :core:model:test :core:data:testDebugUnitTest :app:lintDebug
```

The wrapper pins Gradle 8.11.1 and verifies the distribution SHA-256. The Gradle wrapper and build configuration stay in Git so Android Studio can open the project; generated Gradle, Android Studio, and APK files are ignored. The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

The interface supports Ukrainian, English, and Slovak. English is the default for new installs; choose another language during setup or in Settings. The choice is included in the `Documents/Takt` backup. To sign a release APK, use Android Studio's **Build → Generate Signed Bundle / APK → APK**, choose the **release** variant, and keep the keystore outside the repository. Use the same key for every update.

The opt-in `PulseFlowTest` writes review fixtures through the real repositories. Run it only on a disposable emulator (API 35 recommended), with `-e pulseReview true`; it is skipped without that flag.

## License

Takt's source code is [source-available](LICENSE), not open-source licensed. Reuse in another project requires prior written permission from Kpyruy, considered only for free projects with publicly available source code. Paid or commercial use is not permitted. Design screenshots and artwork are not granted for reuse. The bundled [Inter](core/ui/src/main/resources/META-INF/Inter-LICENSE.txt) font keeps its own license.
