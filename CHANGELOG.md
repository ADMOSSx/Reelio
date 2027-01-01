# Changelog

## 1.3.1
- New unified popup design for all dialogs
- Video now pauses when you leave the app; respects calls and headphone unplug
- Subtitles of episode 10+ are no longer attached to episode 1
- Picking a title already in the library no longer creates a duplicate
- Received files are kept if moving them into the library fails

## 1.3.0 — English + About
- **English language support:** every screen is translated (English and Arabic resources). The interface direction switches automatically (RTL for Arabic, LTR for English)
- **Language setting:** System default / العربية / English, applied instantly
- **New Settings screen** (from the gear icon): language, library tools (scan, change library) and About
- **About screen:** app version (read from the build), developer (ADMOSS), GitHub repository, releases/updates and issue links, open-source libraries, privacy note

## 1.2.0 — new look for adding and sharing
- **Add menu** is now a bottom sheet with four colored action tiles (movie, series, new series, receive) and "without moving" options
- **Send** is a full-screen pairing screen: items strip with posters, step indicator, three connection-mode cards, big pulsing QR, encrypted/offline badges, and copy-to-clipboard manual details
- **Receive** is a full-screen screen with animated pulse rings, a big scan button, collapsible manual entry, and clear error cards
- Shared design kit (glass cards, icon bubbles, action tiles, pulse rings, stepper)

## 1.1.0 — faster, nicer sharing
- **Fast mode:** Wi-Fi Direct group on 5 GHz (Android 10+, QR pairing as before) with automatic fallback to the regular local hotspot, then same-network mode
- **Pipelined transfer:** disk read + hashing and encryption + network now run on separate threads on the sender; network read and decrypt + write on separate threads on the receiver; bigger frames and socket buffers
- **Transfer screen:** progress ring, live and average speed, ETA, speed graph, per-item progress with poster thumbnails
- **Receiver confirmation:** sender's device name, poster previews, sizes, free space, accept/decline, and a matching 4-digit PIN on both phones
- **Share tab:** animated cards, device and Wi-Fi status chips; search in the send picker
- Protocol version 3: update Reelio on both phones

## 1.0.0 — first release
- Library for local movies and series with seasons, posters, genres, ratings, favorites and notes
- Organized `Reelio/Movies` + `Reelio/Series` folder with move-on-add, in-app file browser and re-scan
- Subtitle support (.srt/.vtt/.ass) with Arabic encoding fix
- Player with gestures, speed, audio/subtitle tracks and resume
- Offline sharing between phones: QR pairing, local hotspot, encrypted resumable transfer, auto-reconnect
- Share tab with history, release build with fixed signing key, GitHub Actions builds
