# Reelio v1.3.1

## Fixes in 1.3.1
- New unified popup design for all dialogs
- Video now pauses when you leave the app; respects calls and headphone unplug
- Subtitles of episode 10+ are no longer attached to episode 1
- Picking a title already in the library no longer creates a duplicate
- Received files are kept if moving them into the library fails

A fast, good-looking player and library for the movies and series already on your phone. No accounts, no ads, no streaming.

## What's new in 1.3.0
- **English language support** for the whole app, with automatic RTL/LTR direction and a language switch (System / العربية / English).
- **Settings and About screens:** version, developer, GitHub repository, releases and issue links, and open-source libraries.

## Added in 1.2.0
- **New look for adding and sharing:** a colorful add sheet, a full-screen send screen with a big QR and step indicator, and a full-screen receive screen with animated scan visuals.

## Added in 1.1.0
- **Fast sharing mode:** Wi-Fi Direct on the 5 GHz band (Android 10+), with automatic fallback to the regular local hotspot, then same-network mode.
- **Faster transfer engine:** disk, encryption and network work in parallel; bigger frames and buffers.
- **New transfer screen:** progress ring, live and average speed, ETA, speed graph, per-item progress with posters.
- **Receiver confirmation:** sender name, poster previews, sizes, free space, accept/decline, and a matching 4-digit PIN on both phones.
- **Share tab:** animated cards and status chips; search in the send picker.
- Install the same version on **both** phones (the sharing protocol changed).

## Everything else
- **Library:** movies and series with seasons and episodes, posters, genres, ratings, favorites, notes, "continue watching".
- **Organized folder:** you name a folder (for example `Reelio`); the app creates `Movies/` and `Series/` in it and moves your files there.
- **Smart import:** `S01E03`, `1x03`, `Episode 3`, `حلقة 3` and season folders; re-scan to add new episodes.
- **Posters:** Google Images search by title, gallery, or a frame from the video.
- **Subtitles:** `.srt` / `.vtt` / `.ass`, with an Arabic (windows-1256) fix.
- **Player:** seek bar, double-tap to skip 10 s, volume slider, speed, audio and subtitle tracks, resume.
- **Offline sharing:** QR pairing, encrypted (AES-256-GCM), verified (SHA-256), resumes after a drop.
- Arabic RTL interface, dark green design.

## Install
1. Download the `Reelio-<version>.apk` file below and open it (allow "install unknown apps" when asked).
2. On first add, switch on **All files access** (needed to create the folder and move files).
3. Optional: check the file against the `.sha256` file.

## Good to know
- Real sharing speed depends on the Wi-Fi band and the phones: 2.4 GHz is typically a few MB/s, 5 GHz can be several times faster.
- The APK is signed with a fixed key, so later versions install over this one.
- Only items inside the Reelio folder can be shared.

## Permissions
All files access (organize your library), Camera (scan the QR), Nearby devices / Location (direct connection), Wake lock (keep transfers alive), Internet (only for the poster search).
