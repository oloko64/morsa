# Extract

Code: [`app/src/main/java/io/github/oloko64/morsa/extract`](../app/src/main/java/io/github/oloko64/morsa/extract). Screens: [`ui/ExtractScreens.kt`](../app/src/main/java/io/github/oloko64/morsa/ui/ExtractScreens.kt) and [`ui/ViewerScreen.kt`](../app/src/main/java/io/github/oloko64/morsa/ui/ViewerScreen.kt).

| File | Role |
|---|---|
| `ExtractController.kt` | Runs the job and owns the state |
| `ExtractState.kt` | States and problems |
| `ArchiveSource.kt` | Opens the chosen files, copies streams that are not seekable, and joins parts |
| `ArchiveTree.kt` | Folder tree and selection of the viewer |
| `Destination.kt` | Writes to `Download/Morsa` or to a chosen folder |
| `OutputLayout.kt` | Decides whether the content goes into a new folder |
| `Names.kt`, `NaturalOrder.kt` | Valid and unique names, and sorting |
| `SizePolicy.kt` | Limits against archives that expand too much |

## Flow

`Idle` → `Opening` → `Ready` → `Running` → `Finished` or `Failed`

These states can appear in between:

- `PasswordNeeded`: the list or the selected content is encrypted.
- `PartsNeeded`: a part of a split archive is missing. The next files that the user chooses are added to the set.
- `Browsing`: the archive viewer. The selection survives going back, a rotated screen and a password request.

## Rules

- **Folder:** an archive with one file or folder at the top keeps it. Any other archive goes into a folder with its name.
- **Existing files:** never overwritten. A new name such as `trip (1)` is used.
- **Unsafe entries:** absolute paths, `../` paths and links are skipped and listed.
- **Size:** content cannot be larger than the archive declares. When the size is unknown, the limit is 1 GiB or 200 times the archive size, whichever is larger. The user can choose to continue.
- **Free space:** 100 MiB always stay free.
- **Partial result:** good files are kept when others are damaged, and the result says so.
- **Failure:** cancelling, a wrong password or a fatal error deletes everything that the job created.
- **Selection:** password, size and space checks only consider the selected entries.

## Security

- `isForeign` only accepts addresses that belong to other apps, so nobody can make Morsa read its own private files.
- Paths are checked twice: by `EntryPath` in the engine and by the tree of the viewer.
