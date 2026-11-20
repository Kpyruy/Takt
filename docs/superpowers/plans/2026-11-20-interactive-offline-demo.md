# Interactive Offline Demo Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build an interactive, network-isolated Takt APK for START.

**Architecture:** New Android `demo` build type with unique application ID and no INTERNET permission; a one-time fake-data seed reuses production Room repositories; the existing TaktApp renders its local interactive screens and hides UIS Settings in demo mode.

**Tech Stack:** Kotlin, Gradle Android plugin, Compose, Room, GitHub Actions

---

### Task 1: Isolate the demo variant

**Files:**
- Modify: `app/build.gradle.kts`
- Create: `app/src/demo/AndroidManifest.xml`

- [ ] Define a debug-signed `demo` build type with suffix `.demo` and `DEMO_MODE=true`.
- [ ] Remove INTERNET permission using manifest merger `tools:node="remove"`.
- [ ] Verify in CI with `aapt dump permissions app/build/outputs/apk/demo/app-demo.apk`.

### Task 2: Initialize fictional data

**Files:**
- Create: `app/src/main/java/com/kpyruy/takt/app/DemoSeed.kt`

- [ ] Insert fictional courses using `CourseEntity` and `courseDao().insertAll`.
- [ ] Insert weekly `ScheduleRule`, `StudyTask`, `GradeItem`, `ExamInfo`.
- [ ] Insert a fictional `StudentHubSnapshot` with `RoomStudentHubStore`.
- [ ] Save completion marker only after all writes succeed, preserving later user edits.

### Task 3: Interactive local launch

**Files:**
- Modify: `app/src/main/java/com/kpyruy/takt/app/MainActivity.kt`
- Modify: `app/src/main/java/com/kpyruy/takt/app/TaktApplication.kt`
- Create: `app/src/main/java/com/kpyruy/takt/app/DemoTaktScreen.kt`

- [ ] Launch demo screen instead of onboarding and UIS account check.
- [ ] Skip UIS auto-sync and release checking, and show an always-visible DEMO label.
- [ ] Render `TaktApp` with the same local repositories used by normal screens.

### Task 4: Hide UIS management and package demo

**Files:**
- Modify: `app/src/main/java/com/kpyruy/takt/app/TaktApp.kt`
- Modify: `feature/settings/src/main/java/com/kpyruy/takt/feature/settings/SettingsScreen.kt`
- Modify: `.github/workflows/android.yml`

- [ ] Hide account and UIS sync settings when `demoMode=true`.
- [ ] Do not offer the Documents folder startup prompt in demo.
- [ ] Run Android CI test commands and build the demo APK.
- [ ] Assert no INTERNET permission and upload `takt-interactive-demo-apk`.
- [ ] Fix build/lint/test failures on the feature branch without touching main.
