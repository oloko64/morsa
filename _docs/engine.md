# Engine

Code: [`engine/src/main/java/io/github/oloko64/morsa/engine`](../engine/src/main/java/io/github/oloko64/morsa/engine) and [`engine/src/main/cpp`](../engine/src/main/cpp).

## Public API

| Entry | Use |
|---|---|
| `Archives.open` | Opens a file, or a list of `ArchiveVolume`, and returns an `ArchiveReader` |
| `ArchiveReader.entries`, `extract` | Lists and extracts. The result goes to an `OutputSink` |
| `Archives.create`, `createSplit` | Creates an archive from `SourceItem`s, in one file or in parts |
| `ArchiveReader.verifyAgainst` | Compares a new archive with the originals, byte by byte |
| `VolumeNames` | Recognizes, orders and names the parts of split archives |
| `CreateOptions` | Options of each format: `SevenZipOptions`, `ZipOptions`, `TarOptions`, `SingleFileOptions` |

- All input and output uses `ParcelFileDescriptor`. The engine takes ownership of the files it receives and closes them.
- Files must be seekable.
- An `ArchiveReader` is not thread-safe.
- `ProgressListener.onPacked` gives the size of the archive so far, right before `onProgress`. See [Size while creating](#size-while-creating).
- Errors are subclasses of `ArchiveException`. A damaged entry does not stop an extraction: it is listed in `ExtractReport.failures`.

## Which library does what

| Task | Library |
|---|---|
| Create 7z and zip | 7-Zip |
| Create tar formats, gz, xz and zst | libarchive |
| Open 7z, zip, RAR and XAR | 7-Zip, when `SevenZipNative.detect` recognizes the content |
| Open everything else | libarchive |

The content decides, never the file name. Names only matter for split archives and for the content of single-file formats.

## 7-Zip layer

- `SevenZipNative.kt` declares the JNI functions and the status codes. `sevenzip_jni.cpp` implements them, and both sides must match.
- `sevenzip_sources.cmake` lists the 7-Zip files that are compiled. `exports.map` limits the exported symbols.
- 7-Zip is always compiled with `-O2`, because it is too slow otherwise, even in debug builds.
- `consumer-rules.pro` keeps the callback names that native code looks up.
- The library is aligned for 16 KB memory pages. CI checks this.
- A wrong password usually looks like damaged data. An encrypted entry that fails is therefore reported as `WRONG_PASSWORD`.

## libarchive layer

`LibarchiveReader` and `LibarchiveWriter` contain workarounds. Do not remove them without running all engine tests:

| Workaround | Reason |
|---|---|
| `GzipDecoder` decodes gzip | libarchive does not verify the gzip checksum and size |
| Compressed archives are read to the end | The last checksum is only checked there |
| `read_concatenated_archives` | libarchive stops at the first empty tar block and ignores the rest |
| `requireTarEnd` | A tar cut between two files looks complete |
| Original exceptions are kept in a field | libarchive replaces exceptions from callbacks |
| `writeFail` after an error | Freeing the archive would pad an unfinished entry to its full size |
| `createEmptyLz4` | libarchive crashes on an lz4 stream without data |
| Raw path bytes are read first | The UTF-8 getter normalizes accents, which can make two names equal |
| No mtree format | It claims plain text files |
| Empty gzip `timestamp` option | The same input must give the same archive |

libarchive only reads forward, so listing and extracting each read the archive from the start.

## Size while creating

The size of the output file is no use while an archive is created. With several threads, 7-Zip and xz keep finished blocks in memory, and a whole 7z can stay empty until the job is almost done.

| Format | Source of `onPacked` |
|---|---|
| 7z, zip | `ICompressProgressInfo` on `CUpdateCallback`. 7-Zip counts the blocks in memory too, also with a password |
| tar, gz, bz2, lz4 | The bytes that `ArchiveOutput` wrote, up to one block late |
| xz, zst | Not reported, because their blocks are large and come late |

`PackedSizeTest` checks that the reported size keeps up with the data that was read.

## Split archives

- New parts are plain byte slices named `photos.7z.001`, `.002` and so on, of at least 64 KiB.
- 7z and zip keep every part open until the end. The app therefore limits the number of parts to 500.
- `VolumeNames` also understands `name.part1.rar`, `name.r00` and `name.z01`.
- `ArchiveInput` presents numbered parts as one file. RAR and `.z01` sets instead find their parts by name inside 7-Zip.
- A missing part throws `ArchiveException.MissingVolume`.

## Threads

For xz and zst, `threads = null` means one thread in the engine. The app replaces `null` before it calls the engine. See [Memory and threads](compress.md#memory-and-threads).
