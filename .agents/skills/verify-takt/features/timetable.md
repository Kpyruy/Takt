# Timetable

Navigate the day, week and month and compare the same class across the app.

## Sub-features

- `calendar-month-swipe` moves to the neighboring month and returns to today's date.
- `calendar-lesson` shows the same eligible occurrence in Today, Calendar and the subject.

## How to get to it (user POV)

- **Calendar → Month**, then swipe left and right or use the period arrows.
- **Today** for the selected date and **Subjects → subject** for the next class.

## Driving it with T3 Device and Gradle

Preconditions: local landing screen. For an occurrence comparison, add a fictional subject and lesson via the normal Add menu and choose a date in its teaching period.

- In `"$takt_device" snapshot -i` find **Calendar** and **Month**, then use their current refs with `press "@eN" --settle`. Use the period arrows to move and return. Capture the month and selected date after each action. Run the gesture regression:

  ```bash
  ./gradlew :app:connectedDebugAndroidTest \
    '-Pandroid.testInstrumentationRunnerArguments.class=com.kpyruy.takt.app.CalendarPolishTest#monthFollowsDragThenSettlesInTheRequestedDirection'
  ```

- For the fictional occurrence compare title, date and time after changing tabs. Use `./gradlew :core:model:test --tests '*ScheduleResolverTest'` for semester and moved-occurrence rules. For existing assessment links use `AssessmentStatePersistenceTest` plus a reopen/save check on the assessment editor.

## Gotchas

- The selected day and the header date on Today are distinct.
- An empty plan proves navigation only. A moved lesson can occur outside the teaching period if its original date was within it.
