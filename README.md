# Comic Shelf

**Comic Shelf** is an Android comic and document reader for organizing and reading digital comics locally. It supports **CBZ, CBR, and PDF** files, with a library view, reading progress, multiple reading directions, and touch-based zoom.

## Features

- **Import comics:** Open an individual file or select a folder using Android's Storage Access Framework.
- **Supported formats:**
  - **CBZ** — ZIP-based comic archives.
  - **CBR** — RAR-based comic archives.
  - **PDF** — rendered with Android's native `PdfRenderer`.
- **Comic library:** Browse imported comics in an adaptive grid with cover thumbnails and file-format labels.
- **Continue Reading:** Quickly reopen recently read comics.
- **Reading progress:** Saves the current page locally and restores it when you return.
- **Reading directions:** Switch between left-to-right, right-to-left, and vertical scrolling.
- **Page navigation:** Use the page scrubber to jump to a page.
- **Touch gestures:** Tap to show or hide reader controls; double-tap and pinch to zoom.
- **Local-first storage:** Comic metadata and reading progress are stored on-device with Room.
- **Cover caching:** Extracted cover thumbnails are cached locally. Password-protected PDFs are identified in the library.

## Screenshots

Screenshots are available in the [SS directory](SS/).

| Library / Reader | App screenshots |
|---|---|
| ![Screenshot 1](SS/Screenshot_20261218_162841.png) | ![Screenshot 2](SS/Screenshot_20261218_165938.png) |
| ![Screenshot 3](SS/Screenshot_20261218_170000.png) | ![Screenshot 4](SS/Screenshot_20261218_170048.png) |

## Tech Stack

- **Language:** Kotlin
- **UI:** Jetpack Compose, Material 3
- **Navigation:** Navigation Compose
- **Local database:** Room
- **Asynchronous work:** Kotlin Coroutines and Flow
- **Image loading:** Coil
- **Archive handling:** Junrar for CBR/RAR; Java ZIP streams for CBZ
- **PDF rendering:** Android `PdfRenderer`
- **File access:** Storage Access Framework and AndroidX DocumentFile
- **Build system:** Gradle Kotlin DSL, Version Catalog, KSP

## Project Structure

```text
ComicShelf/
├── app/
│   └── src/
│       ├── main/
│       │   ├── java/com/comicshelf/
│       │   │   ├── MainActivity.kt
│       │   │   ├── data/
│       │   │   │   ├── local/       # Room entities, DAO and database
│       │   │   │   └── parser/      # PDF, CBZ and CBR page sources and cover cache
│       │   │   └── ui/
│       │   │       ├── library/     # Comic library and import UI
│       │   │       ├── reader/      # Comic reading experience
│       │   │       └── theme/       # Compose theme
│       │   └── res/
│       └── test/
├── SS/                              # App screenshots
├── gradle/
│   └── libs.versions.toml
├── build.gradle.kts
└── settings.gradle.kts
```

## Requirements

- Android Studio with support for the project's Android Gradle Plugin.
- JDK compatible with the configured Android Gradle Plugin.
- Android SDK Platform **API 37** (the project config uses compile SDK 37, minor API level 1).
- Android device or emulator running **Android 8.0 (API 26) or later**.

## Build and Run

1. Clone the repository:

   ```bash
   git clone https://github.com/cool0jiten/ComicShelf.git
   cd ComicShelf
   ```

2. Open the project in Android Studio and allow Gradle to sync. Install the required Android SDK platform if prompted.

3. Build the debug APK:

   **macOS / Linux**
   ```bash
   ./gradlew assembleDebug
   ```

   **Windows**
   ```bat
   gradlew.bat assembleDebug
   ```

4. Install and launch the app on a connected device:

   ```bash
   ./gradlew installDebug
   ```

The debug APK is generated at:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## How to Use

1. Launch **Comic Shelf**.
2. Tap the **+** button to import a comic file, or use the folder icon to select a folder.
3. Select a comic from the library or the **Continue Reading** row.
4. Tap the page to show or hide the reader controls.
5. Use the direction control to cycle through **LTR**, **RTL**, and **VERTICAL** reading modes.
6. Use the page slider to jump to a page. Reading progress is saved locally.

## Data and Privacy

Comic Shelf reads files that you select through Android's document picker. It stores comic metadata, reading direction, and reading progress in a local Room database, and uses the app cache for extracted pages and cover thumbnails.

The project does not currently define a remote account or cloud-sync service.

## Notes

- CBZ and CBR pages are extracted to the app cache for reading. Cached archive pages are retained to support faster reopening.
- The Settings entry point is present in the library UI, but the settings screen is not yet connected.
- Bookmark database operations are defined, while the reader's bookmark control is currently not enabled in the UI.

## Contributing

Issues and pull requests are welcome. When reporting a bug, include the Android version, file format, steps to reproduce, and (if possible) a sample file that can be shared safely.

## License

No license file is currently included in this repository. Unless a license is added, the source code is not granted an open-source license by default.
