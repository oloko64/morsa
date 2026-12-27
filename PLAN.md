# Morsa: implementation plan

An Android app that compresses and extracts as many archive formats as is practical, with detailed options for each format and the last choices remembered.

Status: all six steps are complete. The name and icon are approved.

## Name

**Morsa** means both "walrus" and "vise" (the tool that squeezes things) in Portuguese. A quick search found no archive app with this name. No trademark check has been done.

## Icon

A walrus with a zipper down its forehead and the slider as its nose.

![Icon preview](design/icon-preview.png)

| File | Use |
|---|---|
| [design/icon.svg](design/icon.svg) | Composed icon |
| [design/icon-foreground.svg](design/icon-foreground.svg) | Adaptive icon foreground |
| [design/icon-background.svg](design/icon-background.svg) | Adaptive icon background |
| [design/icon-monochrome.svg](design/icon-monochrome.svg) | Themed icon |

The app uses vector drawable versions in `app/src/main/res/drawable`. The monochrome version has its cut-outs converted to plain paths, because vector drawables do not support masks.

## User experience

Morsa does not include its own file browser. It uses the one built into Android, or another file app that the user has installed.

### Choosing files

| Entry point | Files | Folders |
|---|---|---|
| Android system picker (default) | Yes | Yes |
| Another installed file app, through the Android app chooser | Yes, if that app supports it | No |
| Share or "Open with" from any app | Yes | No, in most file apps |

- The home screen has buttons to extract an archive, compress files and compress a folder. The first two open the preferred picker.
- A setting selects the preferred picker: system picker, another app, or ask every time.
- Folder selection always uses the system picker, because in practice other file apps do not provide folder access to apps.

### Archive viewer

The user can browse inside an archive and extract only selected items. This screen shows archive contents, not phone storage.

### Storage

- The app does not request the "All files access" permission.
- Android 11 and later [block granting access to the whole Download folder or the storage root](https://developer.android.com/training/data-storage/shared/documents-files). Subfolders and individual files inside Download still work.
- Output goes to `Download/Morsa/` by default. The user can change it for each job or save another default.

## Formats

| Operation | Formats |
|---|---|
| Create | 7z, zip, tar, tar.gz, tar.xz, tar.zst, tar.bz2, tar.lz4, and single-file .zst, .gz and .xz |
| Extract | All of the above, plus rar, rar5, iso, cab, lha, cpio, xar, ar/deb and rpm |

Out of scope: creating RAR archives (proprietary format) and rare formats such as ACE.

## Compression options

The Compress screen shows the format, a level preset and the password field. A **Show more options** button opens everything else. Only options valid for the selected format and method are shown.

| Format | Options | Initial default |
|---|---|---|
| 7z | Method (LZMA2, LZMA, PPMd, BZip2, Deflate, Store), level, dictionary size, word size, solid block size, threads. PPMd shows memory and order instead of dictionary and word size | LZMA2, level 5, 16 MB dictionary, solid |
| zip | Method (Deflate, Deflate64, BZip2, LZMA, PPMd, Store), level, word size or dictionary size where the method uses it, threads where supported | Deflate, level 5 |
| tar.xz, .xz | Level, threads | Level 6, automatic threads |
| tar.zst, .zst | Level, long-distance matching, threads | Level 3, automatic threads |
| tar.gz, .gz | Level | Level 6 |
| tar.bz2 | Level | Level 9 |
| tar.lz4 | Level, block size, checksums | Level 1 |
| tar | None | None |

- The initial defaults are starting points, to be adjusted after measurements on a real phone.
- The screen shows estimated memory use for the chosen settings and warns or blocks when the phone cannot handle them.
- The zip screen warns that methods other than Deflate and Store do not open in some apps.

## Encryption

| Format | Options | Default when a password is set |
|---|---|---|
| 7z | AES-256, optional header encryption | Header encryption on |
| zip | AES-256, AES-192, AES-128, ZipCrypto | AES-256 |
| tar and single-file formats | Not available, because these formats have no encryption | Suggest 7z |

- Header encryption hides file names as well as contents. Without it, anyone can list the names in a 7z archive.
- zip cannot hide file names. The app says so when the user sets a zip password.
- 7-Zip only accepts printable ASCII passwords for zip, with at most 99 characters for AES. The app must explain this when the user types something else, such as an accented letter. 7z accepts any text.
- ZipCrypto is weak. It is offered only for compatibility and carries a warning.
- Encrypted 7z, zip and RAR archives can be extracted, including those with encrypted headers.

### Password generator

- **Generate password** creates 44 characters from letters and numbers without `0 O 1 l I`. This gives 256 bits, as much as the AES-256 key, so a longer password adds nothing. For zip, more than 64 characters would even be weaker.
- The user can choose letters, numbers and symbols, and create new passwords until one fits. At least one kind stays chosen. Without letters, the app says that the password is weaker.
- The choice is not saved, so a weaker one never carries over to the next archive.
- Nothing is generated without a tap. Otherwise users who do not want a password would get archives that they cannot open.
- **Copy** copies the password. If the user does not tap it, **Compress** does the same. New passwords are not copied by themselves, because the clipboard history would collect passwords that no archive uses.
- The result shows the generated password until the user closes it. Typed passwords are never copied or shown there.
- The clipboard entry is marked as sensitive. Keyboards and synced clipboards can still read it, which the app cannot prevent.

### Progress map

- While an archive is created, 182 squares show the work. Each one is an equal share of the data. It fills when that share is compressed, and shrinks by the space that was saved.
- A square does not stand for a certain file, because several threads work on different places at once. No text on the screen may suggest otherwise.
- During the check, the same squares change color.
- For xz and zst, the compressed size is known too late. The squares then stay at full size, and the size of the archive is hidden instead of showing a wrong number.
- The time left covers the current step only, and appears after 5 seconds and 3%.
- Rejected: a walrus that eats the files, a zipper and a small game. They say less about the job, and a game would use the processor that the compression needs.

## Last used options

- The app starts with the choices of the last archive. There are two profiles: one for a single file, and one for folders and multiple files.
- Each profile keeps its last format, and for every format the level, method and advanced options, including 7z header encryption.
- The choices are saved only after an archive is complete, for the profile that matches what was compressed.
- Not saved: passwords, names, chosen files, split size, a folder chosen for one archive, turning off the check, and ZipCrypto. These belong to one archive or make the next one less safe.
- When added files change the profile, its last choices are loaded, unless the user already changed something. Then only a format that no longer fits changes, such as zst to tar.zst with the same options.
- **Reset** on the Compress screen restores the initial options of the format. **Reset** in the settings clears one profile.
- Defaults saved by hand in earlier versions are copied to both profiles once.
- Settings are stored with Jetpack DataStore.
- The theme follows the system. The settings can fix it to light or dark.

### Colors

- The settings offer the wallpaper and seven palettes. Every one works in light and dark.
- Android 12 and later start with the wallpaper. Other versions have no colors from the wallpaper, so they do not offer it and start with **Blue and yellow**.
- In **Blue and yellow**, blue is the main color. Yellow only marks what is active.
- There is no red palette, because red means an error.
- Rejected: a free color picker, because some colors would be hard to read.

## Technology

| Area | Choice |
|---|---|
| Language and UI | Kotlin, Jetpack Compose, Material 3 Expressive |
| Minimum version | Android 10 (API 29) |
| Engine for 7z, zip, RAR and XAR | Official [7-Zip](https://github.com/ip7z/7zip) source, 26.06, built with the NDK and called through a small JNI layer |
| Engine for all other formats | [libarchive-android](https://github.com/zhanghai/libarchive-android) 1.1.7, Apache-2.0 |
| Long jobs | Foreground service with progress and cancel |
| Processors | 64-bit only: arm64-v8a, and x86_64 for the emulator |

### Why two engines

The source code of each candidate was checked against the required 7z options:

| Engine | 7z method choice | 7z dictionary size | 7z encryption and encrypted headers |
|---|---|---|---|
| libarchive | Yes | No | No |
| 7-Zip-JBinding-4Android | No | No | Yes |
| Official 7-Zip | Yes | Yes | Yes |

Only the official 7-Zip source covers all of them. It has no zstd encoder, so libarchive is still needed for zstd, and it also covers lz4 and the less common formats. XAR goes to 7-Zip, because libarchive-android is built without the XML support that XAR needs.

7-Zip is licensed under the LGPL, and its RAR code carries the additional unRAR restriction. The app must include the license notices and follow the LGPL terms if it is distributed. The About screen covers this, as described below.

### About screen and licenses

**Settings > About** shows the version, the source code link and every third-party component with its license. The texts are bundled, so they can be read offline, and they stay in English.

| Component | Where the text comes from |
|---|---|
| 7-Zip | `third_party/7zip/DOC`: the license overview, the LGPL and the unRAR license |
| libarchive-android, libarchive, bzip2, liblzma, LZ4, Zstandard, Mbed TLS | The exact commits that libarchive-android 1.1.7 is built from. For libarchive, also the notices in its source files |
| zlib, LLVM libc++ and compiler-rt | The notices of NDK `30.0.16248370`. These libraries are linked into the native code |
| AndroidX, Protocol Buffers, Kotlin, kotlinx, Okio, Guava, JSpecify, JetBrains annotations | The published artifacts and the source repositories |

- For the LGPL, the 7-Zip page has the notice, the license text and a link to the exact source commit. Morsa's own source is public, so anyone can build the app with a modified 7-Zip.
- Unit tests fail when the 7-Zip or libarchive-android version changes without an update of this list. Check the list by hand when another dependency is added.
- This is not legal advice, and no lawyer has reviewed it.

## Data safety

Morsa handles important files, so damaged or incomplete data must never look like a success.

### Rules

- The app never deletes or changes the original files.
- Damaged content, a wrong checksum, a truncated archive or missing files are always reported as an error.
- Creating an archive fails when a source file changes while it is being read, or when two files would have the same path.
- After creating an archive, the app reads it back and compares every file with the original, byte by byte. This is on by default. Until it finishes, the archive is not shown as complete.
- An archive is written under a temporary name and renamed only when it is complete.

Plain tar is an exception: the format has no checksum for file contents, so damage inside a file cannot be detected. The app recommends a compressed format or 7z instead.

### Tests

| Test | What it proves |
|---|---|
| Round trips | Every format, method, encryption mode and compression level returns identical bytes |
| Boundary sizes | Files around the block and buffer sizes, including empty files, survive |
| Large files | Files above 4 GiB survive in 7z, zip and tar.zst |
| Names | Accents, emoji, long names and deep folders are kept exactly |
| Many files and random trees | 2,000 files in one archive, and generated folder trees |
| Damage | Hundreds of flipped bits, zeroed blocks and truncations per format are never reported as a success with wrong or missing content |
| Changing sources | Files that grow or shrink during compression are rejected |
| Desktop tools | 7-Zip, unzip, GNU tar, bsdtar, gzip, bzip2, xz, zstd and lz4 open the archives, and every checksum matches |

Each later step adds tests for its own part, including the storage and sharing code. A bug that affects data gets a test before it is fixed.

## Continuous integration and releases

GitHub Actions runs on every push to every branch, including main, and on pull requests from forks:

1. Unit tests, lint, and debug and release builds.
2. All device tests on emulators with Android 10, Android 16, and Android 16 with 16 KB memory pages.
3. The desktop tool checks on the archives those tests create.

Every push or merge to main then publishes a release, but only when all checks pass:

- The version is `0.2.N`. It starts at `0.2.0` and increases by one with every release. The number that Android uses to recognize an update is the number of the CI run.
- The job builds and verifies a signed APK, creates the tag `v0.2.N`, and publishes a GitHub release with the APK and its SHA-256 checksum.

Releases are signed with one permanent key, stored in the repository secrets. `scripts/setup-signing.sh` creates it once. Without that key, Android refuses to update installed copies, so the key and its password need a backup outside GitHub.

## Risks

| Risk | Mitigation |
|---|---|
| The JNI layer is custom native code and can crash the app | Keep it small, and test it with damaged archives |
| The bundled libarchive misses some damage | The engine verifies gzip checksums itself and always reads compressed archives to the end. The damage tests run on every change |
| The signing key is lost | Keep a backup outside GitHub |
| Large dictionaries exhaust memory | Estimate memory before starting, and limit choices to what the phone can handle |
| Too many options confuse casual users | Keep them behind **Show more options**, with working defaults |
| A forgotten password makes an archive unrecoverable | Ask for a typed password twice, with a show button. Copy a generated password, and show it again with the result |
| Malicious archives write outside the destination | Reject absolute paths, `../` paths and unsafe symlinks |
| Decompression bombs fill the storage | Stop when the extracted size or ratio becomes suspicious, and check free space |
| Some apps share streams that are not seekable, which 7z needs | Copy the input to cache first |
| A cancelled or failed job leaves partial files | Delete partial output when a job stops |
| Native libraries are incompatible with 16 KB memory pages | All bundled `.so` files are aligned to 16 KB. Check again when a native dependency changes |

## Steps

### 1. Project setup and engines (done)

- Create the project and add the launcher icon.
- Build 7-Zip with the NDK and write the JNI layer.
- Add libarchive-android.
- Test creating and extracting every format in the table, including every 7z method and 7z with encrypted headers.

Done when the app installs, each format has a recorded pass or fail, and a 7z archive with LZMA2 and encrypted headers opens in desktop 7-Zip.

Results on the Android 16 x86_64 emulator and on a Galaxy S20+ (Android 13, arm64):

- The official 7-Zip source builds without changes.
- Every creation format, method and encryption mode in this plan passes a round trip, and desktop tools open the results.
- Extraction passes for RAR4, RAR5, ISO, CAB, LHA, CPIO, XAR, AR/DEB and RPM samples.
- Encrypted RAR4 with encrypted headers extracts. For RAR5, only wrong-password detection was tested, because no sample with a known password was available.
- Unsafe paths, links, size limits, cancellation and damaged files are covered by tests.
- Neither device uses 16 KB memory pages. The engine tests later passed on an emulator that does, in GitHub Actions.

### 2. Extract (done)

- Accept archives through the system picker, another file app, share and "Open with".
- Ask for a password when the archive needs one.
- Run the job in the foreground service with progress and cancel.
- Apply the path and size protections.

Done when plain and encrypted archives extract to the default or chosen folder, and malicious test archives are rejected.

Decisions made while building it:

- Files that cannot be read at any position, such as some shared streams, are first copied to the app cache. The copy is deleted when the archive is closed.
- An archive with one file or folder at the top keeps it. Any other archive goes into a folder named after it.
- Existing files are never overwritten: a new name such as `trip (1)` is used. Characters that Android storage or memory cards reject become `_`.
- Cancelling, failing or a wrong password deletes everything the job created. Damaged or unsafe entries are skipped and listed, and the others are kept.
- An archive with known sizes can never write more than it declares. When the sizes are unknown, the job stops above 1 GiB or 200 times the archive size, whichever is larger, and the user can choose to continue. 100 MB always stays free.
- Links are not extracted, because shared storage does not support them.
- The job continues without notification permission, but shows no progress notification.
- When the archive itself is incomplete, the result says "Partly extracted" and warns that files may be missing.

Results:

- Screen tests open archives as another app would, go through the real screens and check the extracted files. They cover sharing, passwords, name conflicts, working in the background, cancelling, unsafe and incomplete archives, and opening the result in the system file app.
- On the Android 16 emulator all of them pass, including choosing an archive and a folder in the system picker. The background and cancel test needs 4 GB of free space and is skipped there. It passes in GitHub Actions on Android 10 and 16.
- On the Galaxy S20+ (Android 13), all screen tests except the picker test pass, and so do all 252 engine tests. The picker test is skipped on phones, because the picker shows personal files.
- The picker test needs Android 11 or later, so picking on Android 10 is not tested.

### 3. Compress (done)

- Accept files from every entry point and folders from the system picker.
- Build the Compress screen with the Advanced and encryption options for every format.
- Add memory estimates and limits.
- Write to a temporary name, and verify the archive against the originals before showing it as complete.

Done when archives created with each method and encryption option open correctly in desktop tools, and a deliberately damaged result is caught by the verification.

Decisions made while building it:

- The temporary name ends in `.morsa-part`. Leftovers of an interrupted job are deleted at the next start, but only in `Download/Morsa`.
- Cloud folders cannot seek or rename reliably, so the archive is built in the app cache, copied, and read back once more.
- Automatic threads use at most half of the free memory. A choice that needs more than the free memory is blocked.
- Changing the level also moves the dictionary to a matching size. It can still be changed afterwards.
- Share offers two entries: "Extract with Morsa" and "Compress with Morsa".
- Access to the chosen files is handed to the foreground service, so a job continues after its screen is closed.

### 4. Saved defaults and settings (done)

- Save and reset defaults for each format.
- Add settings for the preferred picker, default format and output folder.
- Later replaced: the last used options are saved automatically, in two profiles, instead of defaults saved by hand.

Done when saved options survive an app restart, reset works, and no password is written to storage.

### 5. Archive viewer (done)

- List and navigate archive contents without extracting everything.
- Extract selected files and folders.

Done when a partial extraction writes only the selected items.

The password, size and space checks only consider the selected items. Blocked entries, such as links and unsafe paths, are shown but cannot be selected.

### 6. Split archives and languages (done)

- Create and extract split archives where the engine allows it.
- Provide Portuguese and English text.

Done when split archives work for the supported formats and all text exists in both languages.

- Every creation format can be split into numbered parts such as `photos.7z.001`, with up to 500 parts.
- Numbered parts, RAR volumes and `.z01` zip sets can be opened. Android only gives access to the files that the user chooses, so Morsa asks for missing parts.
- Self-extracting `.exe` archives are not supported.
- RAR volumes were only tested with small uncompressed sets built by a script, because no original samples were available.
- In ar, lha and very old RAR sets, a missing last part cannot be noticed when the cut falls exactly between two files.

## Development environment

Development and tests use a Galaxy S20+ over `adb`, or the emulator. See the README for build instructions.
