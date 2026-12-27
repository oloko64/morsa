# Compress

Code: [`app/src/main/java/io/github/oloko64/morsa/compress`](../app/src/main/java/io/github/oloko64/morsa/compress). Screens: [`ui/CompressScreens.kt`](../app/src/main/java/io/github/oloko64/morsa/ui/CompressScreens.kt) and [`ui/OptionsForm.kt`](../app/src/main/java/io/github/oloko64/morsa/ui/OptionsForm.kt).

| File | Role |
|---|---|
| `CompressController.kt` | Runs the job and owns the state |
| `CompressState.kt` | States, problems and the `Draft` that the user edits |
| `ArchiveFormat.kt` | Formats, the values offered on screen (`Choices`) and their storage as text (`OptionsCodec`) |
| `PasswordGenerator.kt` | Random passwords from the chosen kinds of characters |
| `Preset.kt` | The two profiles and the options they remember |
| `Sources.kt` | Lists the chosen files and folders, and copies streams that are not seekable |
| `ArchiveOutput.kt` | Writes the archive under a temporary name and renames it |
| `PieceMap.kt` | The squares of the progress screen: how much is done, and what each share needed |
| `TimeLeft.kt` | Estimates the time left of one phase |
| `MemoryEstimate.kt` | Memory needed for a choice, and automatic threads |

## Flow

`Idle` → `Collecting` → `Editing(draft)` → `Running` → `Finished` or `Failed`

1. `add` lists the sources and creates a `Draft` from the last used options.
2. `start` writes the archive with a temporary name.
3. If the check is on, the archive is read back and compared with the originals.
4. `commit` gives the archive its final name. An existing name gets a number, such as `trip (1).7z`.
5. The options are remembered.

Any error or cancellation deletes the output. The user returns to the same draft, except when the first files could not be read.

## Where the archive is written

`ArchiveOutput.open` chooses one of three classes:

| Class | Destination | Method |
|---|---|---|
| `FileOutput` | `Download/Morsa` | Plain files |
| `DocumentOutput` | A folder on the phone or a memory card | Documents, renamed at the end |
| `StagedOutput` | A cloud folder | Built in the cache, uploaded, then read back and compared |

Temporary names contain `.morsa-part`. Leftovers are deleted at the next start, but only in `Download/Morsa`.

## Progress

- `CompressController.Updates` receives the engine calls of one phase and changes `Running` at most every 100 ms. The last call always gets through.
- `PieceMap.advance` spreads the growth of the archive over the squares that were done since the last update. A square without any growth stays at full size, because then the size came late.
- `Running.pieces` stays complete during the check, and `fraction` starts again. `PieceMapView` then colors the checked squares.
- A fraction of 1 shows "Finishing…", because xz reads everything long before it is done.

## Generated passwords

- `Draft.generatedFrom` holds the chosen kinds of characters. It is null for a typed password. `withGeneratedPassword` sets both password fields, so the usual checks keep working.
- `Draft.passwordToCopy` is the password that **Compress** still has to copy. It is null for typed passwords, copied ones, and formats without encryption.
- `Finished.generatedPassword` keeps the password for the result screen until it is closed.
- `Draft` and `Finished` override `toString()`, so the password does not reach a log.
- `copySecret` in [`Clipboard.kt`](../app/src/main/java/io/github/oloko64/morsa/Clipboard.kt) marks the copied text as sensitive. Android 13 and later confirm a copy themselves, and older versions get a message from the app.

## Last used options

- `Profile.SINGLE_FILE` is for exactly one file. `Profile.GROUP` is for a folder or more than one file.
- Each profile keeps its last format, and the last options of every format.
- They are saved only after an archive is complete.
- Never saved: password, name, sources, split size, a folder chosen for one archive, a check turned off for one archive, and ZipCrypto.
- `Draft.withSources` handles a change of profile while the user is editing. Untouched options are replaced by those of the new profile. Changed options are kept, and a single-file format becomes the matching tar format.

## Memory and threads

- `budget` is the free memory above the Android low-memory threshold. It is at most half of the total memory and at least 64 MiB.
- `withThreads` replaces automatic threads with the highest number that uses at most half of the budget.
- `verdict` returns `TIGHT` above half of the budget, which shows a warning, and `TOO_MUCH` above all of it, which blocks the job.
- The LZMA formula follows the 7-Zip desktop app. The zstd numbers were fitted to measurements, and `CompressRulesTest` checks them. Measure again when the zstd version changes.
