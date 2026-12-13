<p align="center">
  <img src="docs/banner.svg" alt="Reelio banner" width="100%"/>
</p>

<p align="center">
  <a href="https://github.com/ADMOSSx/Reelio/actions/workflows/android.yml"><img src="https://github.com/ADMOSSx/Reelio/actions/workflows/android.yml/badge.svg" alt="Build"/></a>
  <img src="https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin"/>
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white" alt="Compose"/>
  <img src="https://img.shields.io/badge/Media3-ExoPlayer-3DDC84?logo=android&logoColor=white" alt="Media3"/>
  <img src="https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 7.0+"/>
  <img src="https://img.shields.io/badge/UI-Arabic%20RTL-2DB872" alt="Arabic RTL"/>
</p>

<h3 align="center">A fast, good-looking player for the movies and series already on your phone.<br/>No accounts. No streaming. No ads. Just your files.</h3>

<p align="center">
  <img src="docs/preview.svg" alt="Reelio design preview" width="100%"/>
</p>

---

## Download

Grab the latest APK from the [**Releases**](https://github.com/ADMOSSx/Reelio/releases) page (file `Reelio-vX.Y.Z.apk`). Allow "install unknown apps", then open it.

## Features

| | |
|---|---|
| **Your own library** | Add a movie (one file) or a whole series (a folder). Seasons and episodes are detected automatically. |
| **Smart series import** | Understands `S01E03`, `1x03`, `Episode 3`, `حلقة 3` and season folders like `Season 2` or `موسم 2`. |
| **Posters in one tap** | After adding something, Reelio offers to search Google Images by its title. Long-press the one you like and it becomes the poster. Or pick one from your gallery. |
| **Subtitles** | `.srt`, `.vtt` and `.ass` files next to an episode are attached automatically. You can also add a subtitle file from inside the player. Old Arabic subtitles (windows-1256) are converted to UTF-8 so they don't show as garbage. |
| **A player that feels right** | Landscape player with a seek bar, double-tap to skip 10s, a vertical volume slider, playback speed, audio and subtitle track switching, and aspect-ratio modes. |
| **Continue watching** | Remembers where you stopped on every episode and marks finished ones as watched. |
| **Refresh a series** | Added new episodes to the folder? Tap Refresh and only the new ones are imported. |
| **Organized Reelio folder** | You name a folder (for example `Reelio`) and the app creates it with `Movies` and `Series` inside. Movies and series you add are **moved** there (instant on the same storage), each series with its seasons. |
| **Restore after reinstall** | Settings → *Scan folder* rebuilds your library from the folder, including posters and subtitles. |
| **Library tools** | Favorites, genres, sorting, filters (movies or series), notes, and editing title, year and rating. |
| **Arabic RTL design** | Dark green UI with a Compose-built interface designed right-to-left. |

> The images above are **design previews**, not real screenshots. Add your own to `docs/` once the app is running on your phone.

## The Reelio folder

On first use the app asks for **All files access** (a one-time switch in Android settings). This is what lets it create the folder and move files by itself. Then you choose a name and a location:

```
Reelio/
├── Movies/
│   └── Inception/
│       ├── Inception.mkv
│       ├── poster.jpg
│       └── Inception.srt
└── Series/
    └── Breaking Bad/
        ├── Season 1/
        └── Season 2/
```

- **Add movie / Add series** open a built-in file browser (works for Download and SD card too). Files are moved into the folder above.
- **New empty series:** type a name and number of seasons, then add episodes from the series page with the **+** button.
- If the move can't be instant (for example SD card to internal storage), the app copies and then deletes the original, which takes longer for big files, so keep the app open.
- «Add without moving» is still available in the add menu if you prefer files to stay where they are.

## How adding things works

**A movie:** tap **+** → *Add movie* → pick the video file.

**A series:** tap **+** → *Add series* → pick the main folder:

```
My Series/
├── Season 1/
│   ├── S01E01.mkv
│   ├── S01E01.srt        <- picked up automatically
│   ├── S01E02.mkv
│   └── S01E02.srt
└── Season 2/
    ├── S02E01.mkv
    └── S02E01.ar.srt     <- also matches
```

Files stay where they are. Reelio only keeps a reference to them (plus the posters and subtitles it creates), so deleting something from the library never deletes your video files.

## Sharing between phones (fully offline)

A dedicated **Share** tab in the bottom bar with big **Send** and **Receive** cards and a transfer history.

1. **Send:** pick one or more movies or series (or open a title → **Share** to choose specific episodes). The app starts a temporary **local hotspot** (no internet, no router) and shows a **QR code**.
2. **Receive:** on the other phone tap **Receive → Scan QR**. The phone joins the hotspot automatically (approve the system prompt once) and the transfer starts.
3. Files are sent unmodified, encrypted (AES-256-GCM, key derived from the QR's code), verified with SHA-256, and placed straight into the receiver's Reelio folder with the same structure, poster and subtitles.
4. If the connection drops, the receiver **reconnects automatically** and the transfer resumes where it stopped.

The QR code is generated and scanned on the device (ZXing + CameraX), so no internet and no Google Play Services are needed. If the direct hotspot isn't available on a phone, switch to **Same network** (both phones on one Wi-Fi) or type the address and code manually.

Requirements: the sending phone needs Android 8+ for the direct hotspot (location services must be on up to Android 12; Android 13+ uses the *Nearby devices* permission). Keep both screens on during a transfer. Only items inside the Reelio folder can be shared.

## Build it without Android Studio

The repo includes a GitHub Actions workflow, so you can build everything from GitHub:

1. Push this project to a repo (branch `main`).
2. Open the **Actions** tab and wait for **Android Build** to finish.
3. Download **Reelio-release-apk** (the optimized one) or **Reelio-debug-apk** from the run's *Artifacts*.
4. Unzip it and install the APK on your phone.

> Use the **release** APK for daily use. Debug builds are noticeably slower in Jetpack Compose.

Prefer building locally? Open the project in Android Studio (JDK 17) and run `assembleRelease`, or use Gradle 8.9 from the command line.

### Signing

Both APKs are signed with the fixed key in `app/reelio.jks`, so every new build installs **over** the previous one with no "package conflicts" error. This key is for personal sideloading. If you ever publish to Google Play, create your own private keystore and keep it out of the repo.

## Tech stack

| Area | Choice |
|---|---|
| Language / UI | Kotlin 2.0, Jetpack Compose, Material 3 |
| Playback | AndroidX Media3 (ExoPlayer) |
| Storage | Room (with a migration from v1), files via the Storage Access Framework |
| Images | Coil |
| Navigation | Navigation Compose |
| Build | Gradle 8.9, AGP 8.7, KSP, GitHub Actions |

## Project structure

```
app/src/main/java/com/admoss/reelio/
├── MainActivity.kt        navigation and the add flow
├── data/
│   ├── Data.kt            Room entities, DAO and database
│   └── VM.kt              ViewModel and the folder/subtitle importer
└── ui/
    ├── Theme.kt           colors, buttons, chips, bottom bar
    ├── Screens.kt         Home, Library, Details
    ├── PosterPicker.kt    Google Images poster search
    └── PlayerScreen.kt    the player
```

## Performance notes

- Series folders are scanned with one query per folder instead of one per file, and episode info is read 4 files at a time.
- Posters are downscaled when saved, so lists and grids scroll smoothly.
- The details screen only draws the episodes you can see.
- The player's clock updates in its own small composable, so the rest of the screen isn't redrawn every few milliseconds.

## Ideas for later

- [ ] Sharing: background service so transfers survive switching apps
- [ ] Picture-in-picture
- [ ] Brightness and volume swipe gestures
- [ ] Optional poster and info lookup from TMDB
- [ ] Per-series audio and subtitle language memory
- [ ] Light theme

---

<details>
<summary><b>بالعربي (نبذة سريعة)</b></summary>

<br/>

**Reelio** تطبيق أندرويد بيشغّل الأفلام والمسلسلات اللي على تليفونك بتصميم عربي أنيق.

- ضيف فيلم (ملف) أو مسلسل (فولدر) والمواسم والحلقات بتتعرف لوحدها.
- البوستر: بحث جوجل صور باسم العمل، تضغط ضغطة طويلة على الصورة وتختارها، أو من المعرض.
- الترجمة: ملفات `srt` و`vtt` و`ass` بتتضاف تلقائي أو من جوه البلاير، والعربي القديم بيتحول UTF-8.
- بيفتكر آخر مكان وقفت عنده في كل حلقة.
- زرار "تحديث" في المسلسل بيضيف الحلقات الجديدة بس.
- للتحميل: من تبويب **Actions** نزّل **Reelio-release-apk** وثبّته.

</details>

<p align="center"><sub>Made by ADMOSS</sub></p>
