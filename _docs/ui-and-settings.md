# Screens and settings

## Screens

The UI uses Jetpack Compose and Material 3 Expressive. The screens are in [`ui/`](../app/src/main/java/io/github/oloko64/morsa/ui) and receive a state and callbacks.

| File | Screens |
|---|---|
| `HomeScreen.kt` | Home, and the question about which file app to use |
| `CompressScreens.kt` | Collecting, options, password generator, progress, result and failure |
| `PieceMapView.kt` | The squares of the progress screen |
| `OptionsForm.kt` | Level and advanced options |
| `Controls.kt` | The controls that all screens share |
| `ExtractScreens.kt` | Opening, password, missing parts, ready, progress, result and failure |
| `ViewerScreen.kt` | Contents of an archive |
| `SettingsScreen.kt`, `AboutScreen.kt` | Settings and licenses |
| `ColorsRow.kt` | The choice of colors in the settings |
| `Theme.kt` | Colors and motion |
| `Palettes.kt` | The palettes that do not come from the wallpaper |

### Shared controls

Use these from `Controls.kt` instead of the Material components, so that all screens look the same:

| Control | Use |
|---|---|
| `ScreenColumn`, `Title`, `SectionTitle`, `Supporting` | The page and its texts |
| `Group` | Rows that belong together, shown as one block. It rounds the outer corners |
| `GroupRow`, `SwitchRow`, `FolderRow`, `Choice` | Rows inside a `Group`. Text fields there use `rowFieldColors` |
| `Actions` with `SideButton` and `MainButton` | The buttons at the end of a screen. The main one is last and wider |
| `DividedButton` | One button divided in the middle, for two ways to do the same thing |
| `WideButton`, `PlainButton` | Less important actions |

`PieceMapView` draws the squares that are changing apart from the others. Drawing all of them for each frame would take time away from the compression. On a low screen or with large text, the map has 26 columns instead of 14, so that **Cancel** stays visible without scrolling.

The viewer draws its own rows, because its list can be too long for a `Group`.

`LoadingIndicator` and the conversion of `MaterialShapes` to a Compose shape are still experimental in Material 3 1.5.0. `scalloped` replaces the latter.

## Settings

[`settings/Settings.kt`](../app/src/main/java/io/github/oloko64/morsa/settings/Settings.kt) stores these values with DataStore:

| Setting | Default |
|---|---|
| Theme: system, light or dark | System |
| Colors: wallpaper or one of seven palettes | Wallpaper on Android 12 and later, otherwise blue and yellow |
| File picker: system, another app or ask | System |
| Output folder | `Download/Morsa` |
| Check new archives | On |
| Last format and options of each [profile](compress.md#last-used-options) | 7z with the initial options |

- Options are stored as short text such as `level=5;…`. `OptionsCodec` replaces a value that is not offered on screen by the initial one, so old data cannot break the app.
- `ProfilesMigration` copies the defaults of older versions to both profiles.
- The folder falls back to the default when its permission is lost.
- `Colors.of` replaces a choice that the phone does not offer by the default. This happens when a backup comes from a newer phone.
- A damaged settings file is replaced by an empty one.

## Theme

- `MainActivity` draws nothing until the settings are loaded. Otherwise the wrong theme would appear for a moment.
- On Android 12 and later, `setApplicationNightMode` also gives the launch screen the chosen theme. On older versions, the launch screen follows the system.
- `values-night/themes.xml` contains the dark window theme.

## Colors

- `Palettes.kt` calculates every role of Material from a hue, how colorful it is, and the hue of the accent. To add a palette, add an entry to `Colors`, a `Palette`, and a name in both languages.
- The roles have the brightness that Material gives them, so text stays readable in every hue. `PalettesTest` checks this, and that no role keeps its default purple.
- The accent is `tertiary`. It only marks the active squares of the progress map, and is brighter than in Material so that they stand out.
- Errors keep the red of Material in every palette.

## Languages

English texts are in `res/values`, and Portuguese texts in `res/values-pt`. Each has `strings.xml` and `strings_viewer.xml`. Every text needs both languages.

## About screen

The screen links to the source code and to the [privacy policy](../PRIVACY.md) on GitHub. Morsa has no internet permission, so the browser opens them.

[`about/Component.kt`](../app/src/main/java/io/github/oloko64/morsa/about/Component.kt) lists the third-party components. The license texts are in [`assets/licenses`](../app/src/main/assets/licenses) and stay in English. `ComponentTest` fails when the 7-Zip or libarchive-android version, or a copied license, does not match the source.
