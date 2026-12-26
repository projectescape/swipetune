# Spotify curation implementation

## Phone review and decisions · 27 December 2026

The important distinction is between a tentative choice and a playlist edit.
SwipeTune keeps a private Listen later list on the phone. A right swipe sends
the song to the selected Spotify playlists. With no selection it opens the
picker. People who want to listen to tentative picks in Spotify can use an
ordinary private playlist as a destination, then sort from it later.

| Priority | What went wrong | Change |
| --- | --- | --- |
| P0 | A left swipe advanced the cursor and lost the song after the next swipe. | Listen later retains the track and candidate playlists. Search, revisit, revise or dismiss a draft independently of the main queue. |
| P0 | Reopening selected every destination. The gesture could also capture an old selection. | Multiple shortcuts start unchecked. A single shortcut starts selected. The card reads the current picks on release and displays the count. |
| P0 | A failed write could block all further sorting, or a retry could remove the source even if an earlier addition disappeared. | Offer explicit recovery and check destinations again before removing an original. Preserve ambiguous changes during undo. |
| P1 | Starting another collection discarded the previous queue. New songs in a staging playlist were invisible in a saved session. | Bookmark unfinished sources independently. Refresh inside the sorter keeps reviewed history and the next available card, then appends new tracks. |
| P1 | The picker buried its action after the last playlist. Every swipe rewrote the full collection several times. | Pin the action, show loading progress and cancellation, and store shuffled source tracks separately from the journal. |
| P1 | Local matching gave no way to correct tags or recognize an existing like. | Allow editing the search, check exact Spotify versions and let the listener confirm an existing like without writing to Spotify. |

**Boundaries.** Listen later is account-specific and device-local. Skip advances
without creating a draft. Adding from Listen later never removes a source entry.
Only an owned source playlist can use the optional move setting. Undo covers the
last decision in the active session. Switching sources keeps positions and drafts,
but replaces the undo history. Spotify changes across playlists are separate
requests and can partially succeed.

**Verification.** Tested on the connected Android phone with the separately
installed debug app. Sign-in, playlist reads, both kinds of sources, switching,
refresh, cancellation, multi-selection, a left swipe, process restart, restoring
the draft, Skip, undo and catalog search all worked. The read-only device test
compared membership IDs with full playlist results. Eight emulator checks cover
compact and expanded layouts and the picker. Unit tests use a simulated Spotify
gateway for writes, partial failures, restart, moves, promotion and undo. Real
account writes and Spotify Connect playback still need an end-to-end check.

To repeat the optional signed-in read test, install the debug and debug Android
test APKs together, connect Spotify in the preview, and run:

```sh
adb -d shell am instrument -w -e class dev.swipetune.app.SpotifyLiveReadTest -e spotifyLiveRead true dev.swipetune.app.debug.test/androidx.test.runner.AndroidJUnitRunner
```

The check expects the first owned playlist to contain at least one catalog song.
It makes no edits. Keep the Play build installed separately and avoid test
runners that uninstall the signed-in preview after running.

## Scope

An optional Settings destination for connecting Spotify, sorting Liked Songs or an
owned/collaborative playlist into one or more writable playlists, and exporting
accepted local tracks after explicit catalog-match confirmation. Local playback
and Review remain the default experience. No public rollout is implied.

## Plan and acceptance

1. PKCE login with state/expiry validation, exact Android callback, refresh, disconnect,
   and Keystore encryption in no-backup storage. Configurable public Client ID; no secret.
2. Paginated API reads; user-owned destinations; current `/items` and `/me/library`
   endpoints; actionable auth/permission/quota errors; no blind write retries.
3. Account-scoped persisted session with shuffled source, selected destinations,
   per-destination journal, membership checks and resume. Preserve sources by default.
4. Explicit optional source removal only after successful additions; refuse removal
   of duplicate source occurrences. Undo only mutations made by the session and
   detect later playlist changes before reversing remote edits.
5. Native Material screens: source/destination pickers, searchable playlists,
   artwork/card playback handoff, accessible alternatives to swipes, progress,
   retry, undo, disconnect, and saved sessions. Use existing tokens and 16 dp rails.
6. Local accepted export: search candidates, require chosen Spotify match, save
   to Liked Songs. Unmatched songs remain available for a later attempt.
7. Test partial failure/restart/duplicate/undo behavior; build/lint; inspect emulator
   surfaces at compact/expanded widths. Actual login/account writes need a device
   signed into the configured Spotify developer app.

## Platform constraints

Development mode is limited to allowlisted accounts. Playback uses Spotify's
own app/Connect rather than ExoPlayer. Spotify integration introduces network
permission; privacy and store text must describe optional account access before
any public release. Spotify library mutations occur only from explicit actions.

## Design

Existing locked system: playful-atmospheric Material 3 Expressive; listening
workbench, system typography, semantic dynamic colors, 4 dp scale, reversible
card motion. Preserve the app's navigation and reuse native controls rather than
introducing web-style navigation, fonts, or token files.

## Verification — 5 December 2026

- Debug APK, unit tests, Android lint and connected emulator tests pass.
- 20 unit tests include PKCE/state validation and journaled sorting: duplicate
  avoidance, partial failure/restart, ambiguous write responses, source removal,
  guarded undo, and explicit conflict recovery.
- Eight Compose UI checks cover light/dark layouts at 320, 375, 414 and 768 dp.
  Screenshot inspection caught a wrapping playback link; it now occupies its own
  row. Sorting actions and destination chips remain pinned below scrollable content.
- The production Connect button opened Spotify's real login page on the API 36
  emulator. No credentials were entered and no real Spotify mutations were made.
- Actual authorization, account reads, playback and playlist writes still require
  an allowlisted account sign-in. The physical phone was not connected during
  these checks. Emulator fixture screenshots are not evidence of live API success.
- Hallmark review used the existing native Material system: semantic colors,
  consistent content rails, accessible button alternatives, reduced motion and
  visible recovery states. Web-only audit gates do not apply to this Android UI.
- README, privacy and Play declaration changes remain local drafts for owner
  review. Nothing from this implementation has been pushed or released.
