# SwipeTune Privacy Policy

Updated December 27, 2026

SwipeTune is an open-source, local-first Android music player. This policy explains how SwipeTune accesses and handles information.

## Summary

SwipeTune has no advertising, analytics, developer-operated account system, or developer-operated server. Local music playback and Review work on your device without a sign-in. If you choose to connect Spotify, SwipeTune communicates directly with Spotify to provide the Spotify features described below. The SwipeTune developer does not receive your music library, login credentials, or listening history.

## Information accessed on your device

With your permission, SwipeTune reads audio files and the media metadata Android exposes on your device, including titles, artists, albums, folders, duration, and embedded artwork. This access is used to build and display your music library and to play your music.

SwipeTune stores playlists, favorites, playback history, Review decisions, queue state, and preferences locally in the app's private storage. Audio files are not copied into the app's private storage.

## Playback and notifications

SwipeTune uses an Android media playback foreground service so audio can continue while the app is in the background and so playback controls can appear on the lock screen, notification shade, Bluetooth devices, Android Auto, and compatible accessories.

## Backup and transfer

If Android backup is enabled on your device, Android may back up SwipeTune's private app data through the backup provider configured on the device. This can include settings, playlists, playback history, and Review decisions, but not your audio files. The developer does not receive or control those backups.

You can also create a portable backup manually. SwipeTune writes that backup only to the location you select through Android's system file picker. You control and are responsible for that file.

## Deleting music

SwipeTune only requests deletion of an audio file after you choose a delete action and confirm it. On supported Android versions, Android displays an additional system confirmation. Deleted files cannot be recovered by SwipeTune.

## Network access

SwipeTune requests Android's internet permission for optional metadata lookups, artwork and Spotify. Local music playback does not require network access. Opening the privacy policy or source-code page hands the link to your chosen browser; the browser's privacy practices then apply.

## Optional library tools

Duplicate comparison runs on your device. SwipeTune caches file details, recording identifiers and audio fingerprints in private storage. You can clear this cache using Scan options in Improve library. Keeping both copies remembers the pair for future scans. Hiding a copy puts it in Rejected. These actions leave the audio files unchanged.

If you search MusicBrainz, SwipeTune sends the titles and artist names you choose or the recording identifiers for the selected songs. A release lookup sends a recording or release ID. Online results request thumbnails by release or release-group ID from Cover Art Archive and Internet Archive. Previewing a particular edition requests its cover. These services receive your IP address and request details. See the [MetaBrainz privacy policy](https://metabrainz.org/privacy) and [Internet Archive privacy policy](https://archive.org/about/terms.php).

Builds configured for AcoustID let you link an account. The app stores your linked key encrypted on this device outside backups. When you choose Send fingerprint, the app sends an audio fingerprint and duration to [AcoustID](https://acoustid.org/) and looks up resulting recording IDs on MusicBrainz. SwipeTune does not upload the audio file or submit fingerprints to build the database. Disconnect AcoustID in Song details to remove the saved key.

Saved edits and original display values can travel in library backups. Downloaded covers and the analysis cache stay on the device.

## Optional Spotify connection

You sign in through Spotify's own authorization page and approve access to your saved songs, playlists, playlist changes, and playback controls. SwipeTune never asks for or stores your Spotify password. Spotify processes these requests under its own privacy policy: https://www.spotify.com/legal/privacy-policy/.

When connected, SwipeTune reads your Spotify account identifier, display name, saved songs, and permitted playlists. It retrieves artwork from Spotify's image servers. It sends playlist additions, optional source removals, saved-song changes, and playback commands only when you use those features. Matching an accepted song sends Spotify an ISRC from your chosen recording or the file when available, then the title and artist if needed. Matching can use an unsaved recording choice. Spotify does not receive your audio file or fingerprint.

Spotify access and refresh tokens are encrypted using Android Keystore and stored in the app's no-backup directory. Saved song order, sorting progress, Listen later picks, and confirmed-match records are stored there for each Spotify account. Neither Android backup nor SwipeTune's portable ZIP export includes these Spotify files. Listen later stays on this device. Edited search terms go to Spotify when you search again, and SwipeTune checks which results you have already liked.

Disconnect removes the account’s saved tokens, sorting progress, Listen later picks and confirmed matches from this device. If the account cannot be identified, the reset option asks before clearing local data for all Spotify accounts. To revoke the app's authorization at Spotify, remove SwipeTune from your Spotify account's Apps page. Clearing SwipeTune's app storage or uninstalling deletes the local Spotify connection and progress. Changes already made to Spotify playlists or Liked Songs remain in Spotify.

## Children's privacy

SwipeTune is a general-audience utility and is not directed specifically to children. Because the app does not collect personal data, it does not knowingly collect personal information from children.

## Changes to this policy

Material changes will be reflected in this document and its effective date. The current version is always available in the public source repository.

## Contact

For privacy questions or requests, use the public project contact channel at https://github.com/projectescape/swipetune/issues.
