# Development workflow conventions

- Merge policy: always merge a PR immediately once it passes validation (the
  `Build Android APK` CI workflow green: Gradle release build, APK ABI check)
  and GitHub reports it mergeable/clean. Don't hold a PR open pending the
  user's own on-device testing first, even for changes touching higher-risk
  areas like live gameplay input handling -- merge, then let any issues
  surface as follow-up feedback rather than gating the merge on manual
  verification.
