# Reelio v1.0.0 — first release

A fast, good-looking player and library for the movies and series already on your phone. No accounts, no ads, no streaming.

## What's inside
- **Library:** movies and series with seasons and episodes, posters, genres, ratings, favorites, notes, "continue watching".
- **Organized folder:** you name a folder (for example `Reelio`); the app creates `Movies/` and `Series/` in it and moves your files there, each series with its seasons.
- **Smart import:** understands `S01E03`, `1x03`, `Episode 3`, `حلقة 3` and season folders. Re-scan a series to add new episodes.
- **Posters:** pick one from a Google Images search by title, from your gallery, or use a frame from the video.
- **Subtitles:** `.srt` / `.vtt` / `.ass` attached automatically or from the player; old Arabic (windows-1256) files are converted to UTF-8.
- **Player:** landscape player with seek bar, double-tap to skip 10 s, volume slider, speed, audio and subtitle tracks, aspect modes, remembers where you stopped.
- **Share between phones, fully offline:** QR code + automatic local hotspot (no internet, no router). Encrypted (AES-256-GCM), verified (SHA-256), resumes after a drop, keeps the folder structure.
- Arabic RTL interface, dark green design.

## Install
1. Download `Reelio-v1.0.0.apk` below and open it (allow "install unknown apps" when asked).
2. On first add, switch on **All files access** (needed to create the folder and move files).
3. Optional: check the file against the `.sha256` file.

## Good to know
- This is the **first release**. Sharing in particular depends on the phone's Wi-Fi hardware and Android version (direct hotspot needs Android 8+; location must be on up to Android 12).
- The APK is signed with a fixed key, so later versions install over this one.
- Only items inside the Reelio folder can be shared.

## Permissions
All files access (organize your library), Camera (scan the QR), Nearby devices / Location (local hotspot), Wake lock (keep transfers alive), Internet (only for the poster search).
