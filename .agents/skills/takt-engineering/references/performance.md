# Android performance

- Keep main-tab transitions aligned with stable unless the task changes the
  animation. Compare stable with release-derived `dev` builds that package ART
  Baseline Profiles. Measure the same interaction on the same device and OS.
- Keep bulk UIS exam-cache parsing off the startup path and collect UIS updates
  only in destinations that use them. Compute backup comparisons off the UI thread.
- Reuse `DisplayRefreshPolicy.kt` to request the highest display mode advertised
  at the current resolution, including 90, 120 or 144 Hz where supported. Measure
  frame delivery separately from the display mode request.
