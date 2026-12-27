# Architecture

## Modules

| Module | Package | Role |
|---|---|---|
| [`app`](../app) | `io.github.oloko64.morsa` | Screens, settings, storage access, background jobs |
| [`engine`](../engine) | `io.github.oloko64.morsa.engine` | Creates, reads and verifies archives. Knows nothing about the UI |
| [`third_party/7zip`](../third_party/7zip) | | Unmodified 7-Zip source, as a git submodule |

`app` depends on `engine`. Only `engine` uses 7-Zip and libarchive.

## Packages of the app

Paths start at [`app/src/main/java/io/github/oloko64/morsa`](../app/src/main/java/io/github/oloko64/morsa).

| Path | Contents |
|---|---|
| `MainActivity.kt` | The only activity: receives intents, opens pickers, asks for permissions, chooses the screen |
| `MorsaApplication.kt` | Creates the settings and the two controllers, which live as long as the process |
| `compress/` | [Creating archives](compress.md) |
| `extract/` | [Opening and extracting archives](extract.md) |
| `job/` | `Job` interface and the foreground service |
| `settings/` | [Stored settings](ui-and-settings.md#settings) |
| `about/` | List of third-party components and their licenses |
| `ui/` | Compose screens without logic of their own |

There is no dependency injection framework, navigation library or `ViewModel`.

## State

`ExtractController` and `CompressController` each hold one `StateFlow` with a sealed state (`ExtractState`, `CompressState`). `MainActivity.Content` shows the screen that matches the state:

1. A compression that is not `Idle`.
2. An extraction that is not `Idle`.
3. The settings, if they are open.
4. The home screen.

The controllers belong to the application, so a rotated or closed screen does not affect a job. Each controller runs its work one task at a time on a background thread.

## Entry points

| Source | Result |
|---|---|
| Home screen buttons | System picker or another file app, depending on the settings |
| Open with (`VIEW`) | Extract |
| Share, "Extract with Morsa" (`SEND`, `SEND_MULTIPLE`) | Extract. Several files are the parts of one split archive |
| Share, "Compress with Morsa" (activity alias `.CompressActivity`) | Compress |

`MainActivity` uses `singleTask`, so new intents arrive in `onNewIntent`. While a job runs, new requests are refused with a message.

## Jobs

1. The screen calls `start()` on a controller, after asking for the notification permission (Android 13 and later) or the storage permission (Android 10).
2. The controller changes its state to `Running` and calls `JobService.start`.
3. `JobService` runs in the foreground, watches `Job.status` and updates the notification at most twice per second.
4. When the job stops, the service shows a result notification only if the app is not visible.

- Only one job runs at a time.
- For compression, `UriAccess` hands the access to the chosen files over to the service. Otherwise it would end when the user closes the screen.
- The job also holds a wake lock for up to six hours.
- When Android ends the time limit of the service, `onTimeout` cancels the job.
- Cancelling sets a flag that the progress listener returns to the engine. The controller then deletes the partial output.

## Storage

- The default output is `Download/Morsa`, written through plain file paths. This needs no permission since Android 11.
- Other folders use the document tree that the user chose in the system picker.
- Temporary copies are in the cache folders `incoming` (extract) and `outgoing` (compress). They are deleted when each controller is created.
