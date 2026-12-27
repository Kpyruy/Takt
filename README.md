# Takt

Takt is an offline-first Android study planner for university schedules, grades, deadlines, and study progress. Connect STU UIS to bring your study records and timetable into the app.

[Download Takt for Android](https://github.com/Kpyruy/Takt/releases/latest)

## Screenshots

Captured in English on Android 15 with fictional study data in Takt 0.6.1. A fresh installation starts with an empty study plan.

| Today | Semester overview |
| :---: | :---: |
| <img src="docs/screenshots/v0.6.1/today.png" alt="Today with two classes and upcoming assignments" width="260"> | <img src="docs/screenshots/v0.6.1/semester.png" alt="Weekly attendance, cancellations, hours and semester results" width="260"> |
| **Semester story** | **Collectible card** |
| <img src="docs/screenshots/v0.6.1/story.png" alt="The first story chapter compares estimated time in class with scheduled hours" width="260"> | <img src="docs/screenshots/v0.6.1/card.png" alt="An Epic semester card with a ringed planet, grades and credits" width="260"> |

## What's new in 0.6.1

- **My semester** opens from the sparkles in Today. Compare scheduled hours with absences and cancellations by week, then see which exams you passed early and which took another attempt. Attendance is an estimate based on your timetable and recorded absences.
- **Story and Card** turn those results into an animated recap and a collectible card. Choose the artwork and colour, then save the card as PNG, WebP or JPEG.
- **Keep UIS connected** lets Takt resume an encrypted session after a restart for grade checks and scheduled exam registration. You can turn it on in Settings → Automatic UIS updates.
- **UIS import** shows passed subjects, credits and the distribution of grades on the STU scale. The updated setup guide explains which Android permissions you can enable.
- **Backup review** opens the differences directly from the Documents notice.

Reopen the illustrated **What's New** from the icon beside your version in Settings → App updates.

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
- `feature:home` — today's timetable, semester reports and card export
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
