package my.bridge.com.aggmonitor

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

import my.bridge.com.core.common.DiagLog

private const val MEDIA_STORAGE_TAG = "聚合监控[媒体存储]"

/**
 * 截图/录像存放目录管理（支持设置页 SAF 目录选择，未选择时回退应用外部默认目录）。
 *
 * - 默认目录：`Android/data/my.bridge.com/files/Pictures/聚合监控/截图` 与 `Movies/聚合监控/录像`；
 * - 设置页选择目录：通过 `ACTION_OPEN_DOCUMENT_TREE` 授权并持久化 URI 权限，截图/录像落盘时用
 *   `DocumentsContract.createDocument` 在所选目录下创建文件；录像仍先录到默认临时目录，
 *   收尾转封装后再拷贝到所选目录并删除临时文件，避免 SAF 流不支持随机写入影响 MediaMuxer。
 */
object MediaStorage {

    private const val MIME_JPEG = "image/jpeg"
    private const val MIME_MP4 = "video/mp4"
    private const val MIME_TS = "video/mp2t"
    private const val MIME_FLV = "video/x-flv"

    /** 默认截图目录（应用外部 Pictures/聚合监控/截图）。 */
    fun defaultShotDir(context: Context): File {
        val base = context.getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES) ?: context.filesDir
        return File(base, "聚合监控/截图").apply { mkdirs() }
    }

    /** 默认录像目录（应用外部 Movies/聚合监控/录像）。 */
    fun defaultRecordDir(context: Context): File {
        val base = context.getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES) ?: context.filesDir
        return File(base, "聚合监控/录像").apply { mkdirs() }
    }

    /** 生成设置页展示用的目录描述文字（未选择时展示默认路径）。 */
    fun dirDisplay(context: Context, uriString: String?, defaultDir: File): String {
        if (uriString.isNullOrBlank()) return "默认目录：${defaultDir.absolutePath}"
        return runCatching {
            val id = DocumentsContract.getTreeDocumentId(Uri.parse(uriString))
            "已选择目录：$id"
        }.getOrDefault("已选择目录")
    }

    /** 持久化 SAF 目录授权（失败返回 false，调用方提示用户）。 */
    fun persistDirPermission(context: Context, uri: Uri): Boolean {
        return runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            true
        }.onFailure { DiagLog.w(MEDIA_STORAGE_TAG, "[媒体存储] 持久化目录授权失败：${it.message}") }
            .getOrDefault(false)
    }

    /**
     * 保存截图：优先写入设置页所选目录，失败回退默认截图目录。
     *
     * @param context 应用上下文
     * @param bitmap 截图位图
     * @param fileName 文件名（.jpg）
     * @return 可展示的保存路径；失败返回 null
     */
    fun saveScreenshot(context: Context, bitmap: Bitmap, fileName: String): String? {
        val uriStr = AggPrefs.shotDirUri(context)
        if (!uriStr.isNullOrBlank()) {
            val saved = runCatching {
                saveBitmapToTree(context, Uri.parse(uriStr), bitmap, fileName)
            }.getOrNull()
            if (saved != null) {
                DiagLog.i(MEDIA_STORAGE_TAG, "[媒体存储] 截图已保存到所选目录：$saved")
                return saved
            }
            DiagLog.w(MEDIA_STORAGE_TAG, "[媒体存储] 写入所选截图目录失败，回退默认目录")
        }
        val file = File(defaultShotDir(context), fileName)
        return runCatching {
            FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out) }
            file.absolutePath
        }.getOrNull()
    }

    /** 通过 SAF 在所选目录树创建截图文件并写入 JPEG。 */
    private fun saveBitmapToTree(context: Context, treeUri: Uri, bitmap: Bitmap, fileName: String): String {
        val resolver = context.contentResolver
        val parent = DocumentsContract.buildDocumentUriUsingTree(
            treeUri,
            DocumentsContract.getTreeDocumentId(treeUri),
        )
        val docUri = DocumentsContract.createDocument(resolver, parent, MIME_JPEG, fileName)
            ?: throw IllegalStateException("创建截图文档失败")
        val stream = resolver.openOutputStream(docUri) ?: throw IllegalStateException("打开截图输出流失败")
        stream.use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out) }
        return "${DocumentsContract.getTreeDocumentId(treeUri)}/$fileName"
    }

    /**
     * 录像收尾发布：若设置页选择了录像目录，则把默认目录里的成品拷贝到所选目录并删除本地临时文件。
     *
     * @param context 应用上下文
     * @param localPath 默认目录中的最终录像文件路径
     * @return 可展示的最终保存路径（失败回退默认路径）
     */
    fun publishRecord(context: Context, localPath: String): String {
        val uriStr = AggPrefs.recordDirUri(context)
        if (uriStr.isNullOrBlank()) return localPath
        val src = File(localPath)
        if (!src.exists()) return localPath
        val copied = runCatching { copyFileToTree(context, Uri.parse(uriStr), src) }.getOrNull()
        if (copied != null) {
            runCatching { src.delete() }
            DiagLog.i(MEDIA_STORAGE_TAG, "[媒体存储] 录像已保存到所选目录：$copied")
            return copied
        }
        DiagLog.w(MEDIA_STORAGE_TAG, "[媒体存储] 写入所选录像目录失败，保留默认目录文件：$localPath")
        return localPath
    }

    /** 通过 SAF 在所选目录树创建录像文件并拷贝内容。 */
    private fun copyFileToTree(context: Context, treeUri: Uri, src: File): String {
        val resolver = context.contentResolver
        val mime = when (src.extension.lowercase()) {
            "mp4" -> MIME_MP4
            "flv" -> MIME_FLV
            else -> MIME_TS
        }
        val parent = DocumentsContract.buildDocumentUriUsingTree(
            treeUri,
            DocumentsContract.getTreeDocumentId(treeUri),
        )
        val docUri = DocumentsContract.createDocument(resolver, parent, mime, src.name)
            ?: throw IllegalStateException("创建录像文档失败")
        val stream = resolver.openOutputStream(docUri) ?: throw IllegalStateException("打开录像输出流失败")
        stream.use { out ->
            FileInputStream(src).use { ins -> ins.copyTo(out, 64 * 1024) }
        }
        return "${DocumentsContract.getTreeDocumentId(treeUri)}/${src.name}"
    }
}
