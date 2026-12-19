package com.pococam.app

import android.app.Activity
import android.content.Context
import android.content.ContentUris
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest

data class MediaItem(
    val id: Long,
    val uri: Uri,
    val isVideo: Boolean,
    val durationMs: Long
)

object MediaRepo {

    /** Фото и видео из DCIM/Camera, новые первыми. */
    fun query(ctx: Context): List<MediaItem> {
        val out = ArrayList<MediaItem>()
        val coll = MediaStore.Files.getContentUri("external")
        val proj = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.MEDIA_TYPE,
            MediaStore.MediaColumns.DURATION
        )
        val sel = "(${MediaStore.Files.FileColumns.MEDIA_TYPE}=? OR ${MediaStore.Files.FileColumns.MEDIA_TYPE}=?)" +
            " AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
        val args = arrayOf(
            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString(),
            "DCIM/Camera%"
        )
        try {
            ctx.contentResolver.query(
                coll, proj, sel, args,
                "${MediaStore.MediaColumns.DATE_ADDED} DESC, ${MediaStore.Files.FileColumns._ID} DESC"
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val video = c.getInt(1) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                    val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    out.add(MediaItem(id, ContentUris.withAppendedId(base, id), video, c.getLong(2)))
                }
            }
        } catch (_: Exception) {
        }
        return out
    }

    /**
     * Удаление. На Android 11+ система сама покажет окно подтверждения,
     * результат придёт в launcher. На Android 10 удаляем напрямую.
     */
    fun requestDelete(
        activity: Activity,
        uris: List<Uri>,
        launcher: ActivityResultLauncher<IntentSenderRequest>,
        onLegacyDone: () -> Unit
    ) {
        if (uris.isEmpty()) return
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val pi = MediaStore.createDeleteRequest(activity.contentResolver, uris)
                launcher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
            } catch (e: Exception) {
                Toast.makeText(activity, "Не удалось удалить: ${e.message}", Toast.LENGTH_LONG).show()
            }
        } else {
            var failed = false
            uris.forEach {
                try { activity.contentResolver.delete(it, null, null) } catch (_: Exception) { failed = true }
            }
            if (failed) Toast.makeText(activity, "Часть файлов удалить не удалось", Toast.LENGTH_LONG).show()
            onLegacyDone()
        }
    }
}
