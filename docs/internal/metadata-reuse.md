# Identifying recordings and reviewing duplicates in SwipeTune

Feasibility study · 27 December 2026 · Internal draft

**Start offline.** Read existing identifiers, compare local audio and let people review possible duplicates. Offer online identification when a listener has an unknown song or a poor Spotify match. Keep listening, local review and playlist sorting available independently.

## Preview implementation and verification

**Implemented locally.** Music library → Improve library starts a cancellable offline scan of visible music. The first pass compares files of identical size and fingerprints tracks within 3.5 seconds of each other. Searches stop at 500 reported pairs. Keeping both records an exception for the two unchanged files. Hiding a copy uses Rejected and preserves the file. Scan options can clear cached analysis or reset kept pairs. No automatic deletion or rewriting of audio tags occurs.

Song details is available from the library and player. Search MusicBrainz by recording ID, ISRC or text. Selecting a release retrieves the actual track and disc position. A cover preview requires a separate action. The editor stores original details alongside the new display values. Batch checks take up to 20 selected tracks and show only single-result proposals. A separate Room database caches technical tags and fingerprints. Edits travel in local session data. Downloaded cover files stay on the original device.

The shared `RecordingIdentity` and `RecordingCatalog` types isolate catalog lookup from playlist changes. Spotify uses the selected version’s ISRCs, or the embedded codes for an uncorrected song, then falls back to editable text. It requires confirmation before saving. A Spotify lookup can return to local song details even when it has results. Disconnect clears the account’s cached data. Apple Music still needs a separate authorized adapter.

SwipeTune 0.7.0 is registered with AcoustID. Its application key passed a live lookup using the published sample fingerprint. This workspace supplies the key to Preview through the ignored `.acoustid-client` file. Releases require the explicit Gradle property `acoustIdClient`. Each listener approves a separate device link before sending a fingerprint.

**Verified locally.** Android API 36 on ARM64 found all three cross-format pairs among synthetic FLAC, MP3 and AAC files even with an edited Hindi title. A rescan preserved edits. A public MusicBrainz example exercised live search, album selection, position lookup, Cover Art Archive preview, save and restore. Busy responses triggered a bounded retry implementation. Automated synthetic audio tests ran on the emulator and a physical API 37 phone. They cover byte equality, an offset recording, unrelated audio and a changed file.

The emulator requested a live AcoustID link, displayed the approval action in the fixed footer without scrolling, and canceled before approval. A Compose test covers the approval URL and the fallback when no browser is installed. On a physical API 37 phone, browser approval succeeded. The encrypted credential survived a Preview update.

A signed-in lookup on a local MP3 originally put another artist first. SwipeTune preserves the strongest AcoustID score for each recording and breaks ties using the local recording ID, artist, title and duration. The first response now supplies up to six choices with example album art. MusicBrainz adds credits and version notes in place. Cover Art Archive supplies representative release-group thumbnails and separate edition covers. Only the listener’s chosen edition can supply a saved cover.

On the phone, the explicit and clean recordings appeared separately. Two editions agreed on disc and track position. The US CD cover differed from the general album image. The chosen recording’s ISRC led to several Spotify releases. The original album moved from fourth to first when its title matched the local album. Back returned to the recording and the Accepted list. The exact mix still required a human choice. The test saved no changes. Full-library battery cost and accuracy across a wider sample still need validation.

## What we can reuse

| Need | Recommendation |
| --- | --- |
| Read embedded tags | [Kyant’s Android TagLib binding](https://github.com/Kyant0/taglib) exposes a property map and technical details through a file descriptor. Read tags without loading artwork. Preserve multiple values and distinguish the MusicBrainz recording ID from the release track ID. |
| Compare local files | [Chromaprint](https://github.com/acoustid/chromaprint) produces fingerprints for near-identical audio. [rusty-chromaprint](https://docs.rs/rusty-chromaprint/latest/rusty_chromaprint/fn.match_fingerprints.html) also finds matching segments and their offsets. Evaluate that single library first on Android. |
| Identify an unknown song | [AcoustID](https://acoustid.org/webservice) accepts a fingerprint and duration and can return MusicBrainz recording IDs. [MusicBrainz](https://musicbrainz.org/doc/MusicBrainz_API) supplies artist credits, ISRCs and possible releases. Fetch track and disc order from a selected release. [Picard](https://picard-docs.musicbrainz.org/en/latest/usage/retrieve_scan.html) demonstrates this workflow. Its [desktop releases](https://picard.musicbrainz.org/changelog/) remain active. |
| Start from good text tags | [ListenBrainz metadata lookup](https://listenbrainz.readthedocs.io/en/latest/users/api/metadata.html) can resolve artist, recording and optional release names. Treat the result as a suggestion. |
| Find a streaming edition | An [ISRC](https://musicbrainz.org/doc/ISRC) identifies a recording. [Spotify track search](https://developer.spotify.com/personal/documentation/web-api/reference/search) supports an ISRC filter. [Apple Music](https://developer.apple.com/documentation/applemusicapi/get-multiple-catalog-songs-by-isrc) supports storefront-specific lookups. Each still needs its own authorization, availability checks and track IDs. |

Other useful references include [Metadator](https://github.com/BobbyESP/Metadator) for Android editing, [beets](https://beets.readthedocs.io/en/stable/plugins/chroma.html) for import, [Czkawka](https://github.com/qarmin/czkawka/blob/master/instructions/INSTRUCTION_KROKIET.md) for comparing by tags or audio and [Harmony](https://github.com/kellnerd/harmony) for aggregating release metadata. [ListenBrainz](https://listenbrainz.readthedocs.io/en/latest/users/api/playlist.html) documents Spotify playlist import and external export. Adding a second playlist account would complicate SwipeTune’s existing sorter.

If catalog coverage proves weak, benchmark [ShazamKit for Android](https://developer.apple.com/shazamkit/android/) and [ACRCloud](https://www.acrcloud.com/music-recognition/). The latter can return streaming links. Check cost, data disclosure and catalog terms before sending any audio.

## What worked in isolation

An independent Android app on an API 36 ARM64 emulator used TagLib 1.0.6. It read a Hindi title, ISRC and MusicBrainz recording ID correctly from FLAC, MP3 and AAC in M4A, plus duration, sample rate, bitrate and channels. The identifiers were fixtures. No file edits or Android document providers were tested.

On macOS I generated two 45-second test signals with varying frequencies and noise. The Rust 0.3.0 matcher gave the following results against the first signal. The reference fingerprint spans 42.34 seconds after processing.

| Comparison | Matched fingerprint duration |
| --- | ---: |
| FLAC, MP3 and AAC encodings of the original | 42.34 s each |
| Original with one second of leading silence | 42.34 s |
| First nine seconds shared, remainder unrelated | 7.55 s |
| Independent signal | 0 s |

Official Chromaprint 1.6.2 with KissFFT decoded the Rust fingerprints. The implementations differed on about 3% of bits when each resampled 44.1 kHz input. Feeding identical 11,025 Hz mono PCM produced identical raw fingerprints across five inputs. Pin preprocessing and version the cache. These small synthetic checks establish feasibility. Real-world error rates and device battery cost remain unknown.

I also sent AcoustID’s published example fingerprint to its live lookup service. Two hits collapsed to [one MusicBrainz recording](https://musicbrainz.org/ws/2/recording/cd2e7c47-16f5-46c6-a37c-a1eb7bf599ff?inc=isrcs+releases&fmt=json) with one ISRC and 12 releases. A separate [MusicBrainz example](https://musicbrainz.org/ws/2/recording/b9ad642e-b012-41c7-b72a-42cf4911f9ff?inc=artist-credits+isrcs+releases&fmt=json) returned 16 releases after temporary HTTP 503 failures. Preserve existing albums until the listener confirms an edition.

## How this fits the app

1. **Protect the library first.** `MusicRepository.deduplicateSources` can hide distinct files during combined folder and device scans. Its ASCII-only normalization erases Devanagari. Reconcile two references only when they point to the same underlying file. Keep separate files addressable even when they contain identical music.
2. **Upgrade Find duplicates.** `DuplicateFinder` also drops non-Latin text, strips some edition labels and ranks by extension. Use Unicode-aware comparisons, keep version labels and use a duration window. Confirm exact copies by comparing bytes. Check acoustic overlap across both tracks for likely copies. A shared intro, live version or alternate master deserves separate review. Show actual codec, bitrate, length and size alongside an A/B preview. Allow keeping both. Never infer original fidelity from the container.
3. **Make corrections reversible.** Retain the file URI as identity. Store identifiers, evidence, corrections and fingerprint version separately in Room. Invalidate results on file changes. Process selected tracks in cancellable background batches. Keep suggestions separate from file tags and offer undo. Before merging copies, preserve playlist membership, favorites, review decisions and confirmed matches. Ask about conflicts.
4. **Help at the point of uncertainty.** Offer “Identify song” from song details and unsuccessful match searches. For accepted songs with an embedded ISRC, try that first in Spotify after policy review. Fall back to the editable title and artist search in `SpotifyViewModel`. Show version and duration, retain user confirmation, then continue to the existing playlist picker or Listen later. Local duplicate detection never needs Spotify.

## Before release

- The [AcoustID service](https://acoustid.org/webservice) requires an application key and starts requiring individual user keys for lookups on **1 January 2027**. Offer its link flow only on first online identification. Send fingerprint and duration with consent. Avoid submissions. Observe three requests per second per user and back off on throttling.
- Use an identifying user agent and respect [MusicBrainz’s one request per second per IP](https://musicbrainz.org/doc/MusicBrainz_API/Rate_Limiting). Cache successful lookups and honor retry delays. Both public services have commercial-use conditions. Check [data licensing](https://musicbrainz.org/doc/About/Data_License) separately from artwork rights and native library obligations for [TagLib](https://taglib.org/) and [Chromaprint](https://github.com/acoustid/chromaprint/blob/v1.6.2/LICENSE.md).
- Keep streaming content out of fingerprinting. [Spotify policy](https://developer.spotify.com/personal/documentation/policy) restricts analysis and integration with another service’s content. Review the proposed user-directed lookup before rollout. The current disconnect flow clears credentials while retaining account-specific files. Address the five-day personal-data deletion requirement and update the privacy draft. [Personal tier](https://developer.spotify.com/blog/2026-12-08-updates-to-spotify-for-developers) supports five users. Broader access needs separate approval.
- Validate Android decoding, native packaging, cancellation, memory and battery on a physical device. Test multilingual tags, gapless albums, bad tags, changed files, short songs, live and studio versions, remasters and false positives on a consented sample before suggesting which copy to keep.
