# Common changes

Paths without a folder are described on the page of their part: [Engine](engine.md), [Compress](compress.md), [Extract](extract.md), or [Screens and settings](ui-and-settings.md).

## Add an option to a format

1. Add the field to `CreateOptions.kt` in the engine.
2. Pass it on in `SevenZipWriter` or `LibarchiveWriter`.
3. Add the offered values to `Choices`, and read and write them in `OptionsCodec`.
4. Add the control to `OptionsForm.kt`, with texts in both languages.
5. Update `MemoryEstimate` if the option changes memory use.
6. Add cases to `RoundTripTest`, `CompressRulesTest` and `OfferedOptionsTest`.
7. Update the options table in `PLAN.md`.

## Add a format to create

1. Add an entry to `ArchiveFormat`. The name of the entry is stored in the settings, so do not rename it later.
2. For a new compression, add a `StreamCompression` and its filter in `LibarchiveWriter`.
3. For a single-file format, add the matching tar format to `Preset.forGroup`.
4. Add it to `Formats` in `Lab.kt`, so the integrity, damage and split tests include it. Add its cases to `RoundTripTest` and `LevelsTest`.
5. Add it to `InteropTest` and `verify-interop.sh`.
6. Update the tables in `README.md` and `PLAN.md`.

## Add a format to extract

1. For libarchive, add it to `FORMATS` in `LibarchiveReader`. For 7-Zip, add its source files to `sevenzip_sources.cmake`.
2. Add its MIME types to `AndroidManifest.xml`.
3. Add its file extension to `Names.kt`, so the new folder gets a clean name.
4. Add a small sample archive and a test in `FixtureTest`.

## Add a setting

1. Add the value to `Settings`, and its key, reading and setter to `SettingsRepository`.
2. Add the control to `SettingsScreen` and the callback to `SettingsActions`.
3. Connect it in `MainActivity.SettingsContent`.
4. Add the texts in both languages.
5. In a screen test, restore the previous value at the end.

## Update 7-Zip

1. Check out the new version in `third_party/7zip`.
2. Compare `sevenzip_sources.cmake` with the new list of source files.
3. Update `about/Component.kt` and copy the changed license texts.
4. Run all engine tests and the desktop check.

## Update libarchive-android

1. Change the version in `gradle/libs.versions.toml`.
2. Update the names, versions and license texts in `about/Component.kt`.
3. Run all engine tests. The [workarounds](engine.md#libarchive-layer) depend on how libarchive behaves.
4. Measure the memory use of zstd again.

## Update another dependency

Check the component list of the About screen by hand, because no test covers it.
