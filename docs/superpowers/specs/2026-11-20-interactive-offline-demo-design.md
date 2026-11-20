# Interactive offline Takt Demo — design

## Goal
Deliver an Android APK for START that uses the existing Takt Compose UI and editable local repositories, but no university login, live UIS connection, or INTERNET permission.

## Isolation
Create a separate Gradle build type `demo`, package `com.kpyruy.takt.demo`, with a merged manifest that removes `android.permission.INTERNET`. The standard production/debug paths remain unchanged. The demo process bypasses onboarding and any UIS auto-sync. No credential form appears in demo Settings.

## Data
Seed a synthetic student record and a set of fictional courses, credits, grades, tasks, weekly timetable, and examination dates through the existing Room-based repositories. Persist edits on-device across relaunches. Mark all data as simulated. Do not bundle private student records, actual account credentials, or downloaded course files.

## UX and behavior
Reuse the existing Takt screens for timetable, course details, assignments, grades, examinations, and student overview; disable university account management in demo mode. Actions edit demo-local data only. There is no real exam enrollment transaction.

## Safety checks
CI builds `:app:assembleDemo`, inspects the merged APK and rejects `android.permission.INTERNET`, then uploads the generated APK as a private workflow artifact. Never release production UIS-enabled APK as the START demo.

## Future
A separate reviewed STU-authorized integration design is required before real exam sign-up or sign-off is added.
