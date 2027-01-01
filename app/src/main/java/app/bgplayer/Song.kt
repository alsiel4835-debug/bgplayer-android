package app.bgplayer

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

/** 端末の中の1曲 */
data class Song(
    val id: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val fileName: String = "",
    val path: String = "",
    val album: String = "",
    val albumId: Long = 0L,
    val track: Int = 0,
    /** 端末に入れた時刻（秒） */
    val added: Long = 0L
) {
    override fun toString(): String = title

    /** 番号が変わったときに同じ曲を探すための目印 */
    val key: String get() = "$title|$artist|${durationMs / 1000}"

    fun toMediaItem(): MediaItem =
        MediaItem.Builder()
            .setMediaId(id.toString())
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .build()
            )
            .build()
}

/** 「Music」フォルダなどにある曲を、Androidの音楽ライブラリから読み込む */
object MusicLibrary {
    fun load(context: Context): List<Song> {
        val base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.DATE_ADDED
        )
        val out = ArrayList<Song>()
        try {
            context.contentResolver.query(
                base,
                projection,
                "${MediaStore.Audio.Media.IS_MUSIC} != 0",
                null,
                "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
            )?.use { c ->
                val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val iName = c.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                @Suppress("DEPRECATION")
                val iData = c.getColumnIndex(MediaStore.Audio.Media.DATA)
                val iAlbum = c.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                val iAlbumId = c.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                val iTrack = c.getColumnIndex(MediaStore.Audio.Media.TRACK)
                val iAdded = c.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)
                while (c.moveToNext()) {
                    val id = c.getLong(iId)
                    val artist = c.getString(iArtist)
                    out += Song(
                        id = id,
                        uri = ContentUris.withAppendedId(base, id),
                        title = c.getString(iTitle) ?: "曲名なし",
                        artist = if (artist == null || artist == "<unknown>") "" else artist,
                        durationMs = c.getLong(iDur),
                        fileName = (if (iName >= 0) c.getString(iName) else null) ?: "",
                        path = (if (iData >= 0) c.getString(iData) else null) ?: "",
                        album = (if (iAlbum >= 0) c.getString(iAlbum) else null)?.takeIf { it != "<unknown>" } ?: "",
                        albumId = if (iAlbumId >= 0) c.getLong(iAlbumId) else 0L,
                        track = if (iTrack >= 0) c.getInt(iTrack) else 0,
                        added = if (iAdded >= 0) c.getLong(iAdded) else 0L
                    )
                }
            }
        } catch (e: Exception) {
            // 権限がないときなどは空のリストを返す
        }
        return out
    }
}
