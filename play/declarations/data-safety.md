# Google Play Data Safety draft

Review these answers against the final Play Console wording before submission.

## Collection and sharing

- The Spotify-enabled build sends optional, user-directed requests to Spotify. Review the disclosure categories for the account identifier, search terms, and library actions before submission.
- The app uses HTTPS for Spotify login, artwork and Web API requests.
- Optional MusicBrainz requests disclose search terms or recording and release IDs. Cover Art Archive and Internet Archive receive release or release-group IDs for result thumbnails and edition previews.
- If a build includes an AcoustID application key, account linking and user-requested fingerprint and duration lookups need separate review. Verify the actual build configuration before submission.
- Local fingerprint comparison makes no network requests. Audio files stay on the device.
- Can users request deletion? **Not applicable to developer-held data; no account or developer-held data exists. Users can clear app storage, uninstall, or delete exported backups themselves.**

## Local access that is not developer collection

- Audio files and media metadata are read locally after Android permission is granted.
- Playlists, favorites, history, Review decisions, and preferences are stored in private local app storage.
- User-initiated portable backups are written to a destination selected through Android's system file picker.
- Android Auto Backup may transfer private app data through the backup provider configured by the user. The developer does not receive or control that data.

## SDK audit

- No advertising SDK.
- No analytics SDK.
- No crash-reporting SDK.
- Optional Spotify OAuth login, implemented with PKCE without a client secret or authentication SDK.
- `INTERNET` permission for user-initiated metadata, artwork and Spotify requests.

## Spotify-enabled build review required

The optional connection reads account ID/name, Liked Songs, and permitted playlists
directly from Spotify and sends explicit user-requested playlist/library changes
and playback commands. Catalog matching sends selected or embedded ISRCs or title/artist search terms to
Spotify. No data is sent to a developer-operated service. Tokens and Spotify
session files are excluded from all backups. Review current Play Data Safety
definitions and user-directed sharing exceptions before submitting these answers;
the original offline-only declaration must not be reused without this review.
