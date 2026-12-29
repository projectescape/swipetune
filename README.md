# SwipeTune

<p align="center">
  <img src="play/graphics/app-icon.png" width="128" alt="SwipeTune logo" />
</p>

**A complete local music player—with an optional swipe-powered way to clean up your library.**

Listen normally. When your collection needs attention, start Review from Settings, choose all music or one folder, and decide by listening: swipe right to keep a song or left to reject it. Your decisions and place are saved, Undo is always close, and rejected songs stay on your device until you explicitly delete them.

[Download the latest APK](https://github.com/projectescape/swipetune/releases/latest) · [Read the privacy policy](PRIVACY.md)

<p align="center">
  <img src="docs/screenshots/review.png" width="30%" alt="SwipeTune Review mode with Keep, Reject, and Undo controls" />
  <img src="docs/screenshots/now-playing.png" width="30%" alt="SwipeTune Now Playing screen with album artwork and expressive scrubber" />
  <img src="docs/screenshots/library.png" width="30%" alt="SwipeTune local music library" />
</p>

## Why SwipeTune

Most music players help you find something to play. SwipeTune also helps you make sense of the collection you already own—without turning cleanup into the main experience.

- **A real music player first.** Browse songs, albums, artists, genres, folders, favorites, history, and playlists.
- **Review when you choose.** Start it deliberately, scope it to a folder, leave at any time, and continue later.
- **Safe decisions.** Rejecting hides a song inside SwipeTune; it does not delete the file. Restore or permanently delete it later from the Rejected smart playlist.
- **Private by design.** Local playback needs no account. No ads, analytics, or developer-operated server. Optional Spotify tools connect directly to Spotify with your permission.
- **Made for Android.** Lock-screen and notification controls, Bluetooth, headsets, Android Auto, dynamic color, a widget, and display-cutout-safe edge-to-edge layouts.

## Player and library

- Local MP3, FLAC, M4A, AAC, WAV, OGG, and other device-compatible audio
- Automatic MediaStore indexing plus optional folders selected through Android's system picker
- Search, sorting, collection playback, shuffle, favorites, history, and persistent playlists
- Full player and mini player with animated seek, previous/next, queue, shuffle, repeat, and favorite controls
- Queue reordering, Play next, append, remove, clear, undo, and save as playlist
- Local synchronized LRC lyrics, sleep timer, ReplayGain, gapless/offload preferences, equalizer, bass boost, and loudness controls
- M3U/M3U8 import and export, portable backup and restore, and Android Auto Backup support
- On-device duplicate review with audio comparisons and reversible hiding

## Review mode

- Review all unreviewed music or select one indexed folder
- Swipe right to keep and left to reject
- Undo the previous decision
- Resume the same non-repeating session after leaving or restarting
- Preserve and restore the normal playback queue when entering or leaving Review
- Inspect decisions in non-deletable Accepted and Rejected smart playlists
- Restore rejected songs or permanently delete them after confirmation

## Improve library

Open **Settings → Music library → Improve library**. Compare audio on this device,
check missing tags and covers, or review edited songs. Keep both copies or hide
one in Rejected. You can restore it later. Scanning never deletes music.

Open **Song details** from a track menu to correct it by hand. Search MusicBrainz
with a title and artist or look up an embedded recording ID. Pick a release to get
the album, disc and track position, then optionally preview its cover. Save changes
inside SwipeTune and restore the original details at any time. To check several
songs, select up to 20 from Fix song information and review the suggestions.

For optional audio identification, open **Song details → Identify by sound**.
Choose **Connect AcoustID** and approve the code in your browser. Return to
SwipeTune and choose **Send fingerprint** to identify that song. The audio file
stays on your device. Recording choices show example album covers when available.
Compare the artist, length and mix, then use **Find album and cover** to choose an
edition, track position and optional cover. **Save in SwipeTune** keeps your
changes local. You can disconnect AcoustID from Song details.

For a noncommercial build, register an [AcoustID application](https://acoustid.org/new-application).
Save its application key in `.acoustid-client` at the project root for Preview
builds only. The Gradle option `-PacoustIdClient=YOUR_APPLICATION_KEY` overrides
this file and also enables release builds. Keep personal keys out of the build.
Without an application key, SwipeTune hides audio identification. Offline
comparison and MusicBrainz searches still work.

## Optional Spotify tools (preview)

Open **Settings → Spotify** and choose Liked Songs or a playlist you own or
collaborate on. Pick your playlist shortcuts, then choose where each song goes.
Swipe right to add it to one or more playlists. Swipe left to save the song
and your picks in **Listen later** on this device. Skip moves on without saving
a draft. Undo reverses the last decision in the active session.

Each unfinished collection keeps its place. Refresh a collection to pick up
new tracks. To audition tentative picks in Spotify, use a private playlist as
a destination and sort from it later. Originals stay in place by default.
For playlists you own, you can remove the original after all additions succeed.
From **Playlists → Accepted**, open a song’s menu to check its details or match it
directly. After identification, **Find this recording on Spotify** tries the
chosen recording’s ISRC without requiring a local edit. Saved corrections keep
their codes for later searches. Otherwise SwipeTune tries embedded codes or
searches by title and artist. You can edit the search or return to Song details
before confirming a version. Choose **Sort matched songs** to place confirmed
recordings in playlists.

Spotify playback uses the Spotify app or an active Connect device and requires
Premium for API playback control. The preview is limited to accounts invited to
the Spotify developer app.

For your own developer app, register `dev.swipetune.app://spotify/callback` and
set `-PspotifyClientId=YOUR_CLIENT_ID` at build time. Each build type uses its
own callback so side-by-side installs never receive each other's login: also
register `dev.swipetune.app.debug://spotify/callback` for debug builds (and
`dev.swipetune.app.benchmark://spotify/callback` if you sign in from benchmark
builds). The Client ID is public;
no client secret is packaged. Tokens are encrypted on the device and excluded
from backups. See [the implementation plan](docs/internal/spotify-plan.md).

## Build

Build on macOS or Linux with JDK 17, Android SDK 37, Android build tools,
the Android NDK and Rust stable with Cargo. Gradle builds the local fingerprint
library for all four Android ABIs from the locked dependencies in
`native/fingerprint`. Install the NDK with the SDK Manager and add the Rust
targets before the first build.

```bash
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
sdkmanager "ndk;29.0.14206865"
rustup target add aarch64-linux-android armv7-linux-androideabi i686-linux-android x86_64-linux-android
mise exec -- ./gradlew lintDebug testDebugUnitTest assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.
It installs as SwipeTune Preview with separate app storage. Use Backup & restore
to copy local Review history between builds if needed.

The Play release uses an upload key kept outside the repository. On the configured release machine:

```bash
./scripts/build-play-release.sh
```

## Documentation

- [Design system](docs/design.md)
- [Implementation notes](docs/internal/implementation-plan.md)
- [Interaction audit](docs/internal/interaction-audit.md)
- [Third-party notices](THIRD_PARTY_NOTICES.md)

## License

SwipeTune is free software licensed under the [GNU General Public License v3.0](LICENSE). It includes Jellyfin's GPLv3 Media3 FFmpeg decoder; source and license details are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). The software is provided without warranty.

