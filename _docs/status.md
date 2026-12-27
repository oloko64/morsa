# Status

Last updated: 2026-12-27, at commit `fb6cecc`.

## Done

All six steps of the [plan](../PLAN.md#steps) are complete. These were added afterwards:

| Commit | Change |
|---|---|
| `fbc9492`, `a138ef3` | About screen with the licenses of all third-party components |
| `a2195b2` | gzip archives no longer contain their creation time, so the same input gives the same archive |
| `25a750e` | Last used options in two profiles, and automatic threads for zst and xz |
| `ce3e189` | Theme setting: system, light or dark |
| `2b2aab0` | Every screen uses Material 3 Expressive |
| `eb8a4fc` | Password generator for new archives |
| `7684414` | Map of squares, archive size and time left while an archive is created |
| `fb6cecc` | Color setting: wallpaper or one of seven palettes |

The project is ready for [Google Play](build-and-release.md#google-play): app bundle, privacy policy, store texts and images. The app is not on Google Play yet.

The first release, [v0.1.8](https://github.com/oloko64/morsa/releases/tag/v0.1.8), was built from `ce3e189`. Its [CI run](https://github.com/oloko64/morsa/actions/runs/52133697814) passed on all three emulators.

No feature is in progress.

## Open points

- **A screen test failed once, and the cause is unknown.** The [run for `25a750e`](https://github.com/oloko64/morsa/actions/runs/52132474492) failed in the app tests on Android 16 (`google_apis`), while the other two emulators passed. The next commit passed everywhere. The test may be unreliable. The name of the test is in the `device-test-reports-36-google_apis` artifact of that run, until GitHub deletes it.
- **Gradle 9.6.1 is out of date**, according to a warning in CI.

## Not tested

- The look of the launch screen in light and dark mode.
- How much faster automatic threads make zst and xz on a real phone.
- The message after copying a password on Android 12L and earlier.
- How much the progress map slows down a compression on a real phone. On an emulator with a debug build, it takes about 15% of one processor core more than the plain bar.
- Choosing files with the system picker on Android 10, and on any real phone.
- Encrypted RAR5 archives with the correct password. Only the detection of a wrong password is tested.
- RAR volumes made by the original program. The samples were built by a script.

## Known limits

- Plain tar has no checksum for file contents, so damage inside a file cannot be detected.
- In ar, lha and very old RAR sets, a missing last part cannot be noticed when the cut falls exactly between two files.
- Self-extracting `.exe` archives and creating RAR archives are not supported.
- The progress map does not show the size of the archive for xz and zst.
- Links inside archives are not extracted.
- The license list has not been reviewed by a lawyer.
