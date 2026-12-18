# DoomCleaner (SwipeSort)

Lightweight native Android app for sorting photos and videos with corner-swipe gestures.

## Features
- **Center Preview & Corner Swipe**: Swipe right corner (`SIMPAN ↗`) to keep, left corner (`↖ HAPUS`) to queue for deletion, plus quick action buttons and full Undo stack.
- **3 Sorting Modes**: `Campur` (mixed photos & videos), `Foto` (photos only), and `Video` (videos only).
- **In-Card Video Playback**: Hardware-accelerated `TextureView` + `MediaPlayer` playback that rotates and clips smoothly while swiping, with tap-to-pause, mute toggle, and progress bar.
- **Folder & Sort Filters**: Filter by album/folder and sort by Newest, Oldest, or Largest file size.
- **Safe Batch Delete**: Review queued items, restore mistakes, and move to trash (Android 11+) or permanently delete in a single confirmation.

## Build & Install via ADB
Requires Android SDK (`platforms/android-34`, `build-tools/35.0.0`) and JDK 21:

```bash
./build.sh
./install.sh
```
