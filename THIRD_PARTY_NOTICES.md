# Third-party notices

SwipeTune is distributed under the GNU General Public License v3.0.

## Jellyfin AndroidX Media FFmpeg decoder

SwipeTune includes `org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1`, published by the Jellyfin project under GPLv3.

- Exact source release: https://github.com/jellyfin/jellyfin-androidx-media/tree/v1.9.0%2B1
- Release archive: https://github.com/jellyfin/jellyfin-androidx-media/releases/tag/v1.9.0%2B1
- License declared by the published artifact: GNU General Public License v3.0

## FFmpeg

The decoder contains FFmpeg. FFmpeg is primarily LGPL 2.1-or-later, while builds using optional GPL components are governed by GPL 2-or-later. SwipeTune distributes the combined application under GPLv3.

- Source and license information: https://ffmpeg.org/
- Legal information: https://ffmpeg.org/legal.html

The exact dependency versions needed to reproduce SwipeTune are declared in `app/build.gradle.kts` and resolved by Gradle. SwipeTune's complete corresponding source is available in this repository; the decoder's corresponding source is available from the exact upstream release linked above.

## TagLib for Android

SwipeTune uses [Kyant’s TagLib binding](https://github.com/Kyant0/taglib)
1.0.6, published under Apache 2.0. The native [TagLib](https://taglib.org/)
library is available under the LGPL or MPL. See the [binding sources](https://repo.maven.apache.org/maven2/io/github/kyant0/taglib/1.0.6/)
and [upstream TagLib licenses](https://github.com/taglib/taglib).

## Audio fingerprints

The native bridge uses [rusty-chromaprint 0.3.0](https://crates.io/crates/rusty-chromaprint/0.3.0)
under the MIT license and [jni 0.21.1](https://crates.io/crates/jni/0.21.1).
Exact dependency versions are in `native/fingerprint/Cargo.lock`.
[Chromaprint](https://github.com/acoustid/chromaprint) is part of the AcoustID project.

## Metadata services

Recording and release metadata come from [MusicBrainz](https://musicbrainz.org/doc/About/Data_License).
[Cover Art Archive](https://coverartarchive.org/) provides optional artwork.
Artwork remains subject to the rights of its respective owners.
