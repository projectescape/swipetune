package dev.swipetune.app

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.util.LruCache
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile

class MusicRepository(private val context: Context) {
    private val indexer = LibraryIndexer(context)
    private val audioExtensions = setOf("mp3", "flac", "m4a", "aac", "wav", "ogg", "opus")
    private val noEmbeddedArtwork = LruCache<String, Boolean>(2_048)
    fun resetArtworkMisses() = noEmbeddedArtwork.evictAll()

    private val artworkCache = object : LruCache<String, android.graphics.Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap): Int = value.byteCount
    }

    private class FolderScan(val songs: List<SongRef>, val folderPaths: Map<String, String>)

    private fun scan(treeUri: Uri): FolderScan {
        val root = DocumentFile.fromTreeUri(context, treeUri)
            ?: error("This music folder is no longer available. Choose it again in Settings.")
        if (!root.canRead()) error("SwipeTune no longer has permission to read this folder. Choose it again in Settings.")
        val result = mutableListOf<SongRef>()
        val folderPaths = hashMapOf<String, String>()
        val pending = ArrayDeque<Triple<DocumentFile, String, String>>()
        val rootName = root.name ?: "Music"
        pending.add(Triple(root, rootName, rootName))
        while (pending.isNotEmpty()) {
            val (item, folderName, walkedPath) = pending.removeFirst()
            item.listFiles().forEach { child ->
                when {
                    child.isDirectory -> pending.add(Triple(child, child.name ?: folderName, "$walkedPath/${child.name.orEmpty()}"))
                    child.isFile && child.isAudio() -> {
                        val documentId = runCatching { DocumentsContract.getDocumentId(child.uri) }.getOrNull()
                        val read = readSong(child, folderName)
                        val song = read.copy(folderPath = documentFolderPath(documentId, read.fileName, walkedPath))
                        result += song
                        folderPaths[song.uri] = song.folderPath
                    }
                }
            }
        }
        return FolderScan(result.distinctBy(SongRef::uri).sortedBy { it.title.lowercase() }, folderPaths)
    }

    /** Songs a scan found, and its index writes, to [PendingIndex.commit] once the merged library is saved. */
    class LibraryScan(val songs: List<SongRef>, val index: PendingIndex)

    fun scanAndIndex(treeUri: Uri, previous: List<SongRef>): LibraryScan {
        val started = System.currentTimeMillis()
        val old = previous.associateBy { it.uri }
        val scanned = scan(treeUri)
        val documents = scanned.songs
        // Ask Android to resolve document aliases. Unknown aliases remain visible.
        val aliases = documents.mapNotNull { song ->
            val media = runCatching { MediaStore.getMediaUri(context, Uri.parse(song.uri)) }.getOrNull()
            media?.takeIf { it.authority == "media" && it.pathSegments.firstOrNull() != "internal" }
                ?.lastPathSegment?.toLongOrNull()?.let { it to song.uri }
        }.toMap()
        val redundant = mutableSetOf<String>()
        val (device, deviceIndex) = indexer.scanMediaStoreIfPermitted { song ->
            val document = aliases[Uri.parse(song.uri).lastPathSegment?.toLongOrNull()]
            if (document != null && document in old && song.uri !in old) null
            else {
                if (document != null) redundant += document
                applyEdit(song, old)
            }
        }
        val folder = documents.filterNot { it.uri in redundant }.map { applyEdit(it, old) }
        val folderIndex = indexer.prepareSafRoot(treeUri.toString(), treeUri.lastPathSegment ?: "Music", folder, started, scanned.folderPaths)
        return LibraryScan((folder + device).distinctBy { it.uri }.sortedBy { it.title.lowercase() }, deviceIndex + folderIndex)
    }

    fun scanDevice(previous: List<SongRef>): LibraryScan {
        val old = previous.filter { it.edit != null }.associateBy { it.uri }
        val (songs, index) = indexer.scanMediaStoreIfPermitted { applyEdit(it, old) }
        return LibraryScan(songs, index)
    }

    fun editStamp(uri: String): String? = context.fileVersion(uri)?.stamp

    private fun applyEdit(song: SongRef, old: Map<String, SongRef>): SongRef {
        val prior = old[song.uri]?.takeIf { it.edit != null } ?: return song
        return song.withEditsFrom(prior, context.fileVersion(song.uri)?.stamp)
    }

    fun mediaStoreVersion(): String? = runCatching { MediaStore.getVersion(context) }.getOrNull()

    fun metadata(song: SongRef) = TrackMetadata(song.title, song.artist, song.album, artwork(song))

    private val SongRef.artKey get() = edit?.cover?.let { "edition:$it" } ?: uri

    fun cachedArt(song: SongRef) = artworkCache.get(song.artKey) ?: artworkCache.get("thumbnail:${song.artKey}")

    fun artwork(song: SongRef, thumbnail: Boolean = false): android.graphics.Bitmap? {
        val key = if (thumbnail) "thumbnail:${song.artKey}" else song.artKey
        artworkCache.get(key)?.let { return it }
        mbid(song.edit?.cover)?.let { release ->
            val file = context.filesDir.resolve("cover-$release.jpg")
            if (file.exists()) decodeArtwork(key, file.readBytes(), if (thumbnail) 192 else 768)?.let { return it }
        }
        if (noEmbeddedArtwork.get(song.uri) == true) return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, Uri.parse(song.uri))
            val bytes = retriever.embeddedPicture
            if (bytes == null) noEmbeddedArtwork.put(song.uri, true)
            decodeArtwork(key, bytes, if (thumbnail) 192 else 768)
        } finally {
            retriever.release()
        }
    }

    fun canDeleteDirectly(song: SongRef): Boolean =
        DocumentsContract.isDocumentUri(context, Uri.parse(song.uri))

    fun deleteDocument(song: SongRef): Boolean = runCatching {
        val uri = Uri.parse(song.uri)
        DocumentsContract.isDocumentUri(context, uri) &&
            DocumentsContract.deleteDocument(context.contentResolver, uri)
    }.getOrDefault(false)

    fun deleteMediaStore(song: SongRef): Boolean = runCatching {
        context.contentResolver.delete(Uri.parse(song.uri), null, null) > 0
    }.getOrDefault(false)

    private fun DocumentFile.isAudio(): Boolean {
        if (type?.startsWith("audio/") == true) return true
        return name?.substringAfterLast('.', "")?.lowercase() in audioExtensions
    }

    private fun readSong(file: DocumentFile, folderName: String): SongRef {
        val fileName = file.name ?: "Unknown track"
        val retriever = MediaMetadataRetriever()
        return runCatching {
            retriever.setDataSource(context, file.uri)
            SongRef(
                uri = file.uri.toString(),
                fileName = fileName,
                title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.takeIf(String::isNotBlank) ?: fileName.substringBeforeLast('.'),
                artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?.takeIf(String::isNotBlank) ?: "Unknown artist",
                album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                    ?.takeIf(String::isNotBlank) ?: "Unknown album",
                folderName = folderName,
                genre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
                    ?.takeIf(String::isNotBlank) ?: "Uncategorized",
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0,
                trackNumber = tagNumber(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)),
                discNumber = tagNumber(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER)),
                albumArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.trim().orEmpty(),
            )
        }.getOrElse {
            SongRef(uri = file.uri.toString(), fileName = fileName, folderName = folderName)
        }.also { retriever.release() }
    }

    private fun decodeArtwork(uri: String, bytes: ByteArray?, limit: Int): android.graphics.Bitmap? {
        artworkCache.get(uri)?.let { return it }
        bytes ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > limit || bounds.outHeight / sample > limit) sample *= 2
        val bitmap = runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull()
        bitmap?.let { artworkCache.put(uri, it) }
        return bitmap
    }
}
