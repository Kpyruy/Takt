# Development workflow

## Commits

Make one local commit per feature or substantive change. Keep related checks with
their change, review each staged diff and use short imperative subjects. Commit
the Dev build-number bump separately when it only numbers a handoff.

## Dev APK handoff

- Use the upcoming release as the basis for the Dev `versionName`, for example
  `0.5.0+dev`. Increment the Dev `versionCode` for each new APK handed off. Keep
  `com.kpyruy.takt.dev` and its existing signing configuration for in-place Dev
  updates. Keep the stable package and version until a release is requested.
- Build with JDK 17 using `./gradlew :app:assembleDev`. Use `aapt dump badging` to
  verify the `Takt Dev` label, package, version name and version code.
- Copy `app/build/outputs/apk/dev/app-dev.apk` to
  `app/build/outputs/takt-dev/Takt-<upcoming-version>-dev-build<versionCode>.apk`
  and link that copy in the handoff. Example `Takt-0.5.0-dev-build11.apk`.
