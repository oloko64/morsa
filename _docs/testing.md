# Testing

| Command | Runs |
|---|---|
| `./gradlew testDebugUnitTest lintDebug` | Unit tests and lint, without a device |
| `./gradlew :engine:connectedDebugAndroidTest` | Engine tests on a device |
| `./gradlew :app:connectedDebugAndroidTest` | Screen tests on a device |

To run one class or test, add its full name:

```bash
./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=io.github.oloko64.morsa.ThemeFlowTest
```

`class=<class>#<test>` runs a single test.

## Unit tests

| Class | Covers |
|---|---|
| `EntryPathTest`, `VolumeNamesTest` | Safe paths, and names of split archives |
| `CompressRulesTest` | Stored options, profiles, memory estimates and threads |
| `PasswordGeneratorTest` | Characters, length and strength of generated passwords, and when they are copied |
| `PieceMapTest` | Squares of the progress screen, and the time left |
| `PalettesTest`, `ColorsTest` | Readable text and complete roles in every palette, and which colors are offered |
| `ExtractRulesTest`, `ArchiveTreeTest` | Output folder, names, size limits and the viewer tree |
| `ProfilesMigrationTest` | Defaults of older versions |
| `ComponentTest` | Licenses and versions of the About screen |

## Engine tests

These are in [`engine/src/androidTest`](../engine/src/androidTest/java/io/github/oloko64/morsa/engine).

| Class | Covers |
|---|---|
| `RoundTripTest`, `LevelsTest`, `SingleFileTest` | Every format, method, encryption mode and level |
| `IntegrityTest`, `LargeFileTest` | Boundary sizes, names, many files, changing sources and files above 4 GiB |
| `CorruptionTest`, `VerifierTest` | Damage is always reported |
| `SafetyTest` | Unsafe paths, limits, cancelling and invalid options |
| `PackedSizeTest` | The size that is reported while an archive is created |
| `SplitTest` | Split archives, including sets made by other programs |
| `FixtureTest` | Sample archives of the formats that Morsa only extracts |
| `InteropTest` | Exports archives for the desktop check |

After `InteropTest`, [`scripts/verify-interop.sh`](../scripts/verify-interop.sh) opens the exported archives with desktop tools. The [README](../README.md#building) has the full command.

## Screen tests

These are in [`app/src/androidTest`](../app/src/androidTest/java/io/github/oloko64/morsa). `FlowTest` is the base class. It opens archives as another app would, uses the real screens, and deletes only the files that it created.

| Class | Covers |
|---|---|
| `ExtractFlowTest`, `ViewerFlowTest`, `SplitFlowTest` | Extracting, the viewer and split archives |
| `CompressFlowTest` | Creating, checking, progress, generated passwords, last used options and cancelling |
| `OfferedOptionsTest` | Every option offered on screen works in the engine |
| `ThemeFlowTest`, `ColorsFlowTest`, `AboutFlowTest` | Theme, colors and licenses |

- The device must be unlocked, and nobody can use it during the tests.
- The tests that use the system picker only run on an emulator with Android 11 or later. On a phone, the picker would show personal files.
- The cancel tests of `ExtractFlowTest` and `ViewerFlowTest` need 4 GB of free space. Without it, they are skipped.
- `TestFileProvider` is written in Java. It serves the test archives as another app would, including streams that are not seekable.

## Tips

- Skipped tests do not fail a run. Check the number of skipped tests before you trust a result.
- On a computer with little memory, do not run an emulator and a Gradle build at the same time.
- The emulators in CI have a small screen of 320×640 dp. To test with the same size, run `adb shell wm size 320x640` and `adb shell wm density 160`.
- When an app is already installed with another signing key, uninstall it first. This also deletes its settings.
