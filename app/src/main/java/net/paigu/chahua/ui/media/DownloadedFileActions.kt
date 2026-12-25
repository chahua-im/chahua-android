package net.paigu.chahua.ui.media

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.paigu.chahua.R
import net.paigu.chahua.data.DownloadKind
import net.paigu.chahua.data.DownloadStatus
import net.paigu.chahua.data.DownloadTask
import net.paigu.chahua.data.DownloadedFileRecord
import net.paigu.chahua.data.DownloadManager

internal enum class DownloadedFileTapAction {
    IGNORE_RUNNING,
    OPEN_LOCAL,
    RESOLVE_LOCAL,
    START_DOWNLOAD,
}

/**
 * 单个文件条目的点击决策。
 *
 * 新下载的完成记录在独立索引里；老记录只有 COMPLETED 任务，需要先尝试恢复本地位置。
 */
internal fun decideDownloadedFileTap(
    status: DownloadStatus?,
    hasLocalRecord: Boolean,
): DownloadedFileTapAction = when {
    status == DownloadStatus.RUNNING -> DownloadedFileTapAction.IGNORE_RUNNING
    hasLocalRecord -> DownloadedFileTapAction.OPEN_LOCAL
    status == DownloadStatus.COMPLETED -> DownloadedFileTapAction.RESOLVE_LOCAL
    else -> DownloadedFileTapAction.START_DOWNLOAD
}

/**
 * 聊天文件和下载历史的统一入口。
 *
 * 已下载文件只在本地校验后交给系统打开，绝不为了“打开”重新联网下载。只有记录缺失、
 * 下载失败、已取消，或用户已经看到“本地文件不可用”后再次点击，才进入下载 / 重试流程。
 */
object DownloadedFileActions {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun onChatFileClick(
        context: Context,
        url: String,
        fileName: String?,
        kind: String,
        onDownloadResult: ((Result<String>) -> Unit)?,
    ) {
        val task = DownloadManager.fileTask(url)
        val record = DownloadManager.completedFile(url)
        when (decideDownloadedFileTap(task?.status, record != null)) {
            DownloadedFileTapAction.IGNORE_RUNNING -> Unit
            DownloadedFileTapAction.OPEN_LOCAL -> openRecord(context.applicationContext, record!!)
            DownloadedFileTapAction.RESOLVE_LOCAL -> scope.launch {
                val app = context.applicationContext
                val recovered = withContext(Dispatchers.IO) {
                    DownloadManager.completedFile(url) ?: recoverLegacyRecord(app, task!!)
                }
                if (recovered == null) {
                    reportMissing(app, url)
                } else {
                    DownloadManager.rememberCompletedFile(recovered)
                    openResolved(app, recovered)
                }
            }
            DownloadedFileTapAction.START_DOWNLOAD -> MediaSaver.saveFileInBackground(
                url = url,
                fileName = fileName,
                mime = kind,
                onResult = onDownloadResult ?: {},
            )
        }
    }

    /** 下载管理里点击“已完成”的聊天文件行。 */
    fun openCompletedFile(context: Context, task: DownloadTask) {
        if (task.kind != DownloadKind.FILE || task.status != DownloadStatus.COMPLETED) return
        val app = context.applicationContext
        val record = DownloadManager.completedFile(task.url)
        if (record != null) {
            openRecord(app, record)
            return
        }
        scope.launch {
            val recovered = withContext(Dispatchers.IO) { recoverLegacyRecord(app, task) }
            if (recovered == null) {
                reportMissing(app, task.url)
            } else {
                DownloadManager.rememberCompletedFile(recovered)
                openResolved(app, recovered)
            }
        }
    }

    private fun openRecord(context: Context, record: DownloadedFileRecord) {
        scope.launch { openResolved(context, record) }
    }

    private suspend fun openResolved(context: Context, record: DownloadedFileRecord) {
        when (val prepared = withContext(Dispatchers.IO) { prepareLocalFile(context, record) }) {
            is PreparedFile.Ready -> launchSystemChooser(context, record, prepared)
            PreparedFile.Missing -> reportMissing(context, record.url)
            is PreparedFile.Failed -> toast(
                context,
                context.getString(R.string.file_open_failed, prepared.message),
            )
        }
    }

    private fun prepareLocalFile(context: Context, record: DownloadedFileRecord): PreparedFile {
        val uri = if (!record.contentUri.isNullOrBlank()) {
            val contentUri = runCatching { Uri.parse(record.contentUri) }.getOrNull()
                ?: return PreparedFile.Missing
            try {
                val descriptor = context.contentResolver.openAssetFileDescriptor(contentUri, "r")
                    ?: return PreparedFile.Missing
                descriptor.use { }
            } catch (_: FileNotFoundException) {
                return PreparedFile.Missing
            } catch (_: SecurityException) {
                return PreparedFile.Missing
            } catch (_: IllegalArgumentException) {
                return PreparedFile.Missing
            } catch (e: IOException) {
                return PreparedFile.Missing
            }
            contentUri
        } else {
            val path = record.filePath ?: return PreparedFile.Missing
            val file = File(path)
            if (!file.isFile || !file.canRead()) return PreparedFile.Missing
            try {
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file,
                )
            } catch (e: Exception) {
                return PreparedFile.Failed(e.message ?: context.getString(R.string.file_open_missing))
            }
        }
        val mime = record.mime
            .takeIf { it.isNotBlank() }
            ?: context.contentResolver.getType(uri)
            ?: "application/octet-stream"
        return PreparedFile.Ready(uri, mime)
    }

    private fun launchSystemChooser(
        context: Context,
        record: DownloadedFileRecord,
        prepared: PreparedFile.Ready,
    ) {
        val clip = ClipData.newRawUri(record.displayName, prepared.uri)
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(prepared.uri, prepared.mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .apply { clipData = clip }
        val chooser = Intent.createChooser(view, context.getString(R.string.file_open_with))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .apply { clipData = clip }
        if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(chooser)
        } catch (_: ActivityNotFoundException) {
            toast(context, context.getString(R.string.file_open_no_app))
        } catch (e: Exception) {
            toast(context, context.getString(R.string.file_open_failed, e.message.orEmpty()))
        }
    }

    private fun reportMissing(context: Context, url: String) {
        val message = context.getString(R.string.file_open_missing)
        DownloadManager.markCompletedFileMissing(url, message)
        toast(context, message)
    }

    private fun toast(context: Context, message: String) {
        Toast.makeText(context.applicationContext, message, Toast.LENGTH_LONG).show()
    }

    /**
     * 旧版本只留下 COMPLETED 任务和文件名。只在下载目录里能唯一匹配时补建索引；
     * 多个同名项无法判断哪一个是原文件，宁可让用户重新下载也不乱开。
     */
    private fun recoverLegacyRecord(
        context: Context,
        task: DownloadTask,
    ): DownloadedFileRecord? {
        val names = listOfNotNull(task.destination, task.name)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        for (name in names) {
            val record = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                findInMediaStore(context, task, name)
            } else {
                findLegacyFile(task, name)
            }
            if (record != null) return record
        }
        return null
    }

    private fun findInMediaStore(
        context: Context,
        task: DownloadTask,
        name: String,
    ): DownloadedFileRecord? = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@runCatching null
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/Chahua/"
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.MIME_TYPE,
        )
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND " +
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
        context.contentResolver.query(
            collection,
            projection,
            selection,
            arrayOf(relativePath, name),
            null,
        )?.use { cursor ->
            if (cursor.count != 1 || !cursor.moveToFirst()) return@runCatching null
            val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID))
            val displayName = cursor.getString(
                cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME),
            ) ?: name
            val size = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE))
            val mime = cursor.getString(
                cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE),
            )?.takeIf { it.isNotBlank() }
                ?: downloadMimeType(task.mime.orEmpty(), name, task.url)
            DownloadedFileRecord(
                url = task.url,
                displayName = displayName,
                mime = mime,
                sizeBytes = size.takeIf { it > 0L } ?: task.totalBytes,
                contentUri = android.content.ContentUris.withAppendedId(collection, id).toString(),
                savedAt = task.updatedAt,
            )
        }
    }.getOrNull()

    private fun findLegacyFile(task: DownloadTask, name: String): DownloadedFileRecord? {
        val directory = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "Chahua",
        )
        val file = File(directory, name)
        if (!file.isFile || !file.canRead()) return null
        return DownloadedFileRecord(
            url = task.url,
            displayName = file.name,
            mime = downloadMimeType(task.mime.orEmpty(), name, task.url),
            sizeBytes = file.length().takeIf { it > 0L } ?: task.totalBytes,
            filePath = file.absolutePath,
            savedAt = task.updatedAt,
        )
    }

    private sealed interface PreparedFile {
        data class Ready(val uri: Uri, val mime: String) : PreparedFile
        data object Missing : PreparedFile
        data class Failed(val message: String) : PreparedFile
    }
}
