package com.example.wifitransfer

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale

object FileHelper {

    private val RELATIVE_DIR = "${Environment.DIRECTORY_DOWNLOADS}/WiFiTransfer"

    /** 默认接收目录（无自定义位置时） */
    const val RECEIVE_DIR = "Download/WiFiTransfer"

    private const val PREFS = "wft_prefs"
    private const val KEY_TREE_URI = "download_tree_uri"
    private const val KEY_TREE_LABEL = "download_tree_label"

    /** 一次落盘的结果：SAF 目录创建的文件无需 IS_PENDING finalize */
    data class SavedFile(
        val out: OutputStream,
        val uri: Uri,
        val needsFinalize: Boolean,
    )

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 读取用户选定的下载目录 treeUri，null 表示使用默认目录 */
    fun getDownloadTreeUri(context: Context): String? =
        prefs(context).getString(KEY_TREE_URI, null)?.takeIf { it.isNotBlank() }

    fun getDownloadTreeLabel(context: Context): String? =
        prefs(context).getString(KEY_TREE_LABEL, null)

    /** 保存目录并获取持久读写权限 */
    fun setDownloadTree(context: Context, treeUri: Uri, label: String) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
        }
        prefs(context).edit()
            .putString(KEY_TREE_URI, treeUri.toString())
            .putString(KEY_TREE_LABEL, label)
            .apply()
    }

    /** 恢复默认下载目录 */
    fun clearDownloadTree(context: Context) {
        prefs(context).edit()
            .remove(KEY_TREE_URI)
            .remove(KEY_TREE_LABEL)
            .apply()
    }

    /** 当前接收位置的展示文本 */
    fun currentLocationLabel(context: Context): String =
        getDownloadTreeLabel(context) ?: RECEIVE_DIR

    // ---------------- 读取（发送端） ----------------

    fun getDisplayName(context: Context, uri: Uri): String {
        val cursor = context.contentResolver.query(uri, null, null, null, null)
        cursor?.use {
            if (it.moveToFirst()) {
                val idx = it.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = it.getString(idx)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
        return "file_${System.currentTimeMillis()}"
    }

    fun getFileSize(context: Context, uri: Uri): Long {
        val cursor = context.contentResolver.query(uri, null, null, null, null)
        cursor?.use {
            if (it.moveToFirst()) {
                val idx = it.getColumnIndex(MediaStore.MediaColumns.SIZE)
                if (idx >= 0) return it.getLong(idx)
            }
        }
        return 0L
    }

    fun openInputStream(context: Context, uri: Uri): InputStream =
        context.contentResolver.openInputStream(uri)
            ?: throw IllegalArgumentException("Cannot open input stream: $uri")

    // ---------------- 写入（接收端） ----------------

    /**
     * 创建输出文件。
     * - 若设置了自定义 SAF 目录：用 DocumentsContract 在该目录创建，无需 IS_PENDING。
     * - 否则：走 MediaStore 默认 Download/WiFiTransfer，IS_PENDING=1 写完再 finalize。
     */
    fun createOutputStream(context: Context, fileName: String): SavedFile {
        val treeUriStr = getDownloadTreeUri(context)
        if (!treeUriStr.isNullOrBlank()) {
            val treeUri = Uri.parse(treeUriStr)
            val parent = DocumentsContract.buildDocumentUriUsingTree(
                treeUri,
                DocumentsContract.getTreeDocumentId(treeUri),
            )
            val uri = DocumentsContract.createDocument(
                context.contentResolver,
                parent,
                "application/octet-stream",
                fileName,
            ) ?: throw IllegalStateException("Cannot create file in the selected folder (permission may be revoked)")
            val out = context.contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("Cannot open output stream (permission may be revoked)")
            return SavedFile(out, uri, needsFinalize = false)
        }

        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
            put(MediaStore.Downloads.RELATIVE_PATH, RELATIVE_DIR)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Cannot create file under Download/WiFiTransfer")
        val out = context.contentResolver.openOutputStream(uri)
            ?: throw IllegalStateException("Cannot open output stream")
        return SavedFile(out, uri, needsFinalize = true)
    }

    fun finalizeOutput(context: Context, saved: SavedFile) {
        if (!saved.needsFinalize) return
        val values = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
        context.contentResolver.update(saved.uri, values, null, null)
    }

    fun formatSize(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024L * 1024 -> String.format(Locale.getDefault(), "%.1f KB", bytes / 1024.0)
        bytes < 1024L * 1024 * 1024 -> String.format(Locale.getDefault(), "%.1f MB", bytes / (1024.0 * 1024))
        else -> String.format(Locale.getDefault(), "%.2f GB", bytes / (1024.0 * 1024 * 1024))
    }
}
