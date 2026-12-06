# Selective backup restore

Preview and apply selected sections of JSON or Documents/Takt data and verify the resulting local state.

## Sub-features

- `backup-file` opens a JSON file in the import picker.
- `backup-documents` reviews a connected Documents/Takt copy.
- `backup-stale` rejects a source or local state modified after review.

## How to get to it (user POV)

- **Settings → Backup → Restore from JSON** uses the system picker.
- **Settings → Documents folder → Review differences with Documents/Takt** uses the connected test folder.

## Driving it with T3 Device and Gradle

Preconditions: disposable debug instance with synthetic local data and an exported backup differing in a known section. Keep a second copy of both states outside the test device.

- Use `snapshot -i` and `press "@eN" --settle` to open the corresponding flow, choose the test file when prompted, and wait for **Compare data**. Expand **Review changes**, select a single section and choose **Apply selected data** only when the expected diff is visible. Export again with **Export JSON** and compare the picked section, unpicked sections and study/lesson associations against the fixtures.
- Run the repository suites:

  ```bash
  ./gradlew :core:data:testDebugUnitTest --tests '*BackupMergerTest'
  ./gradlew :app:connectedDebugAndroidTest \
    -Pandroid.testInstrumentationRunnerArguments.class=com.kpyruy.takt.app.BackupAtomicRestoreTest,com.kpyruy.takt.app.BackupStudiesReviewUiTest,com.kpyruy.takt.app.DocumentFailureRecoveryTest
  ```

## Gotchas

- Review and application are separate steps. Check the resulting disk and Room data, including in failure scenarios where the test suite uses real stores.
- Use a scratch SAF folder. Never connect or replace the owner's Documents/Takt from a synthetic test.
