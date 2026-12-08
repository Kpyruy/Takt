# UIS exams

Takt reads exam dates and shows confirmed registrations in the subject and Calendar. UIS writes must be confirmed by reading back server state.

## Sub-features

- `uis-exam-read` checks the current course's offered and registered dates.
- `uis-exam-cache` checks the last confirmed state after a failure.
- `uis-exam-change` checks success and actual server refusal in a synthetic account.

## How to get to it (user POV)

- **Settings → UIS** or onboarding **Connect UIS STU** to connect.
- **Subjects → connected subject → Exam → Exam dates**. The global **Add → Exam** route also opens dates for the chosen UIS subject.
- **Calendar** on a registered date opens the corresponding exam in the subject.

## Driving it with T3 Device and Gradle

Preconditions: active UIS account, a matching course and a current term with an exam. The live path is read-only unless a specific action and target have been authorized.

On kpyr's workstation, reuse the dedicated `takt-uis-live` AVD in
`/home/kpyr/Android/avd/takt-uis-live.avd`. Its Android screen-lock PIN is in the local note
`~/.local/state/takt/verify-takt/uis-emulator.md`. Open the AVD through T3 Device and install
new Dev APKs in place. Keep the AVD data, app data and screen lock across
reboots so the authentication-bound Android Keystore key stays available.
Never use this AVD for fixture tests or wipe it. Shut it down through T3
when the session is finished.

- If UIS needs a fresh login, open **Connect UIS STU** and let kpyr enter the account details and any 2FA in the Device panel, with captures stopped. Keep only the authentication-bound credentials saved by Takt. The QA PIN unlocks Android and can satisfy the app's device authentication prompt.
- Use `"$takt_device" snapshot -i` and `press "@eN" --settle` through **Subjects**, the named subject, **Exam** and **Exam dates**. Wait for a loaded slot or **UIS has no exam dates for this course.** Record an empty result as such. When registered, compare its day/time and subject with the **Calendar** entry. Repeat from **Add → Exam** where it is in scope.
- Run `./gradlew :core:data:testDebugUnitTest --tests '*UisExamRegistrationTest'`. Check the HTTP fixture tests for action identity, confirmation and refusal. Use `UisExamWorkflowTest` on a disposable Android target when the Task 1 test is present in the checkout.
- Prove successful live readback with date, status and a redacted report. Avoid account identifiers in artifacts.

## Gotchas

- Visual states cannot prove live registration or cancellation when there are no eligible terms. Use an HTTP fixture to test writes and refusals.
- Always honor the owner's protected registration. Never select its cancel action as a smoke test.
- The simulator unlock prompt is separate from UIS login and UIS two-factor verification.
