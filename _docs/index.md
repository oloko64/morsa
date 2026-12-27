# Morsa project index

Start here to resume work on Morsa, an Android app that creates and extracts archives. Each page describes one part of the project and links to the code.

| Page | Read it to |
|---|---|
| [Status](status.md) | See what is done, what is open and what was never tested |
| [Architecture](architecture.md) | Learn the modules, the entry points and how a job runs |
| [Engine](engine.md) | Work on the archive formats, the JNI layer or split archives |
| [Compress](compress.md) | Work on creating archives, options, memory limits or last used options |
| [Extract](extract.md) | Work on opening archives, the viewer or the safety limits |
| [Screens and settings](ui-and-settings.md) | Work on the UI, stored settings, theme, translations or licenses |
| [Testing](testing.md) | Run the tests and know what each class covers |
| [Build and release](build-and-release.md) | Build the app, understand CI and publish a version |
| [Common changes](common-changes.md) | Follow a checklist for a typical change |

Other documents:

- [README](../README.md): the public description, formats and build commands.
- [Implementation plan](../PLAN.md): the product decisions, with their reasons and the results of each step. It is the source of truth for how the app should behave.

## Resume in five minutes

1. Read [Status](status.md).
2. Get the 7-Zip source, which is a submodule: `git submodule update --init`.
3. Run the fast checks: `./gradlew testDebugUnitTest lintDebug assembleDebug`.
4. Find your task in [Common changes](common-changes.md), or open the page of the part you will change.

## Rules that must not break

- Never change or delete the original files.
- Never show damaged or incomplete data as a success.
- Never store or log a password.
- Never overwrite an existing file.
- Do not request the "All files access" permission.
- Add a test before fixing a bug that affects data.
- **Every push to `main` that passes CI publishes a public release**, including a change to documentation only. See [Build and release](build-and-release.md).

## Keeping these pages useful

Update the page of a part in the same change as its code. Put product decisions in `PLAN.md`, and how the code works here. `status.md` ages the fastest, so check its date.
