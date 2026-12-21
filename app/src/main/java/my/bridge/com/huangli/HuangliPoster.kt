package my.bridge.com.huangli

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * 黄历分享海报绘制与分享/保存工具。
 *
 * 使用 Android 原生 Canvas 绘制 1080×1440 暖白宣纸海报，支持：
 * - 每日日签（日期、农历、干支、宜忌、每日祝愿）
 * - 签文签面（签号、签名、签诗、签意、行动建议）
 * - 祈愿灯（灯型、心愿正文可选展示）
 * 分享走 FileProvider（cacheDir/exports），保存走 MediaStore（Android 10+ 无需存储权限）。
 */
object HuangliPoster {

    private const val W = 1080
    private const val H = 1440

    /** 生成每日日签海报。 */
    fun renderDayPoster(day: HuangliDay, palette: HuangliPalette, includeWish: Boolean = true): Bitmap {
        val bitmap = createBitmap()
        val canvas = Canvas(bitmap)
        drawPaperBackground(canvas, palette)
        drawBorder(canvas, palette)
        val ink = palette.ink.toArgb()
        val inkDeep = palette.inkDeep.toArgb()
        val muted = palette.muted.toArgb()
        val gold = palette.gold.toArgb()
        val good = palette.good.toArgb()
        val bad = palette.bad.toArgb()

        // 顶部小标题
        drawText(canvas, "黄历 · ${day.year}年${day.month}月${day.day}日  ${day.weekDay}", 84f, 130f, 34f, ink, serif = true)
        drawLine(canvas, 84f, 168f, W - 84f, 168f, gold, 2f)

        // 大号公历日
        drawText(canvas, day.day.toString().padStart(2, '0'), 78f, 400f, 230f, inkDeep, bold = true, serif = true)
        drawText(canvas, "${day.month}月", 420f, 280f, 48f, ink, serif = true)
        drawText(canvas, day.weekDay, 420f, 348f, 44f, muted)
        drawText(canvas, day.lunarText, 420f, 420f, 44f, ink, serif = true)
        drawText(canvas, "${day.lunarYearGanZhi}年 ${day.lunarMonthGanZhi}月 ${day.dayGanZhi}日", 420f, 486f, 32f, muted)
        val meta = buildString {
            append("属${day.shengXiao} · ${day.xingZuo}座")
            if (day.jieQiToday.isNotBlank()) append(" · ${day.jieQiToday}")
            day.holiday?.label?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
        }
        drawText(canvas, meta, 420f, 542f, 30f, ink)

        // 今日主题印章
        drawSeal(canvas, W - 250f, 210f, 120f, day.tianShen.take(2), bad)

        // 宜忌分区
        drawLine(canvas, 84f, 610f, W - 84f, 610f, gold, 2f)
        drawSealBadge(canvas, 96f, 650f, "宜", good)
        drawWrapped(canvas, day.yi.take(8).joinToString(" · ").ifBlank { "诸事不宜" }, 196f, 690f, W - 280f, 38f, ink, 56f)
        drawSealBadge(canvas, 96f, 880f, "忌", bad)
        drawWrapped(canvas, day.ji.take(8).joinToString(" · ").ifBlank { "无" }, 196f, 920f, W - 280f, 38f, ink, 56f)

        // 冲煞与值神
        drawLine(canvas, 84f, 1090f, W - 84f, 1090f, gold, 2f)
        drawText(
            canvas,
            "冲${day.chongShengXiao} · 煞${day.sha} · ${day.zhiXing}日 · ${day.tianShen}${day.tianShenType}",
            84f, 1142f, 32f, muted,
        )
        if (includeWish) {
            drawText(canvas, "「${day.dailyWish}」", W / 2f, 1222f, 46f, ink, bold = true, serif = true, center = true)
        }
        day.seasonalInfo?.healthTip?.takeIf { it.isNotBlank() }?.let {
            drawWrapped(canvas, it, 84f, 1278f, W - 168f, 28f, muted, 42f, maxLines = 2)
        }
        drawText(canvas, "传统民俗文化参考 · Bridge 黄历", W / 2f, 1370f, 26f, muted, center = true)
        return bitmap
    }

    /** 生成签文签面海报。 */
    fun renderSignPoster(
        sign: RitualSign,
        palette: HuangliPalette,
        topicLabel: String,
        provenance: String,
    ): Bitmap {
        val bitmap = createBitmap()
        val canvas = Canvas(bitmap)
        drawPaperBackground(canvas, palette)
        drawBorder(canvas, palette)
        val ink = palette.ink.toArgb()
        val inkDeep = palette.inkDeep.toArgb()
        val muted = palette.muted.toArgb()
        val gold = palette.gold.toArgb()
        val bad = palette.bad.toArgb()

        drawText(canvas, "祈愿与签语 · $topicLabel", W / 2f, 140f, 34f, muted, serif = true, center = true)
        drawLine(canvas, 300f, 180f, W - 300f, 180f, gold, 2f)
        drawText(canvas, "第 ${sign.number} 签", W / 2f, 290f, 48f, ink, serif = true, center = true)
        drawText(canvas, sign.name, W / 2f, 430f, 110f, inkDeep, bold = true, serif = true, center = true)
        drawSeal(canvas, W - 250f, 360f, 110f, "签", bad)

        // 签诗两行
        var y = 560f
        for (line in sign.verse) {
            drawText(canvas, line, W / 2f, y, 52f, ink, serif = true, center = true)
            y += 86f
        }
        drawLine(canvas, 180f, y + 20f, W - 180f, y + 20f, gold, 2f)
        y += 100f
        drawText(canvas, "签意", 110f, y, 36f, gold, bold = true, serif = true)
        y = drawWrapped(canvas, sign.meaning, 110f, y + 62f, W - 220f, 36f, ink, 56f) + 40f
        drawText(canvas, "行动建议", 110f, y, 36f, gold, bold = true, serif = true)
        y = drawWrapped(canvas, sign.action, 110f, y + 62f, W - 220f, 36f, ink, 56f) + 40f
        drawWrapped(canvas, provenance.ifBlank { "签文借传统意象表达日常启发，仅供文化参考。" }, 110f, y, W - 220f, 26f, muted, 40f, maxLines = 3)
        drawText(canvas, "Bridge 黄历 · 祈愿与签语", W / 2f, 1370f, 26f, muted, center = true)
        return bitmap
    }

    /** 生成祈愿灯海报（心愿正文默认隐藏）。 */
    fun renderLampPoster(
        lamp: RitualLamp,
        wish: String,
        palette: HuangliPalette,
        includeWish: Boolean,
    ): Bitmap {
        val bitmap = createBitmap()
        val canvas = Canvas(bitmap)
        drawPaperBackground(canvas, palette)
        drawBorder(canvas, palette)
        val ink = palette.ink.toArgb()
        val inkDeep = palette.inkDeep.toArgb()
        val muted = palette.muted.toArgb()
        val gold = palette.gold.toArgb()

        // 暖光灯笼氛围
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(W / 2f, 520f, 380f, intArrayOf(0xFFFFE0A0.toInt(), 0x33F6C77A, 0x00000000), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        }
        canvas.drawCircle(W / 2f, 520f, 380f, glowPaint)
        val lanternPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE9A23B.toInt() }
        canvas.drawRoundRect(RectF(W / 2f - 96f, 420f, W / 2f + 96f, 610f), 48f, 48f, lanternPaint)
        val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8A501F.toInt() }
        canvas.drawRoundRect(RectF(W / 2f - 56f, 392f, W / 2f + 56f, 424f), 8f, 8f, capPaint)
        canvas.drawRoundRect(RectF(W / 2f - 56f, 606f, W / 2f + 56f, 638f), 8f, 8f, capPaint)
        val tasselPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFC94A3A.toInt(); strokeWidth = 6f; style = Paint.Style.STROKE
        }
        canvas.drawLine(W / 2f, 638f, W / 2f, 730f, tasselPaint)

        drawText(canvas, "祈愿与签语", W / 2f, 140f, 34f, muted, serif = true, center = true)
        drawText(canvas, lamp.label, W / 2f, 820f, 84f, inkDeep, bold = true, serif = true, center = true)
        drawText(canvas, lamp.hint, W / 2f, 892f, 34f, muted, serif = true, center = true)
        if (includeWish && wish.isNotBlank()) {
            drawLine(canvas, 260f, 960f, W - 260f, 960f, gold, 2f)
            drawWrapped(canvas, wish, 140f, 1040f, W - 280f, 42f, ink, 64f, center = true, maxLines = 4)
        }
        drawWrapped(canvas, "留一盏灯，照看心中所愿。", W / 2f, 1240f, W - 200f, 32f, muted, 48f, center = true)
        drawText(canvas, "Bridge 黄历 · 祈愿与签语", W / 2f, 1370f, 26f, muted, center = true)
        return bitmap
    }

    /** 创建 1080×1440 画布位图。 */
    private fun createBitmap(): Bitmap = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)

    /** 绘制暖白宣纸渐变背景与远山装饰。 */
    private fun drawPaperBackground(canvas: Canvas, palette: HuangliPalette) {
        val paper = palette.paper.toArgb()
        val tint = palette.tint.toArgb()
        val bgPaint = Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, H.toFloat(), paper, tint, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, W.toFloat(), H.toFloat(), bgPaint)
        // 底部淡墨远山
        val mountain = Path().apply {
            moveTo(0f, 1320f)
            quadTo(180f, 1210f, 360f, 1290f)
            quadTo(540f, 1170f, 760f, 1280f)
            quadTo(920f, 1200f, W.toFloat(), 1300f)
            lineTo(W.toFloat(), H.toFloat())
            lineTo(0f, H.toFloat())
            close()
        }
        val mountainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.ink.toArgb()
            alpha = 16
        }
        canvas.drawPath(mountain, mountainPaint)
    }

    /** 绘制双层宣纸边框。 */
    private fun drawBorder(canvas: Canvas, palette: HuangliPalette) {
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = palette.ink.toArgb()
            alpha = 70
        }
        canvas.drawRoundRect(RectF(34f, 34f, W - 34f, H - 34f), 26f, 26f, stroke)
        stroke.alpha = 35
        stroke.strokeWidth = 1.5f
        canvas.drawRoundRect(RectF(50f, 50f, W - 50f, H - 50f), 20f, 20f, stroke)
    }

    /** 绘制方印（如「宜」「忌」主题印章）。 */
    private fun drawSeal(canvas: Canvas, x: Float, y: Float, size: Float, text: String, color: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        canvas.drawRoundRect(RectF(x, y, x + size, y + size), 14f, 14f, paint)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = 0xFFFFF6EA.toInt()
            textSize = size * 0.42f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val fm = tp.fontMetrics
        val baseline = y + size / 2f - (fm.ascent + fm.descent) / 2f
        canvas.drawText(text.take(2), x + size / 2f, baseline, tp)
    }

    /** 绘制圆形宜忌徽章。 */
    private fun drawSealBadge(canvas: Canvas, x: Float, y: Float, text: String, color: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        canvas.drawCircle(x + 34f, y - 14f, 34f, paint)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = 0xFFFFFFFF.toInt()
            textSize = 34f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val fm = tp.fontMetrics
        canvas.drawText(text, x + 34f, y - 14f - (fm.ascent + fm.descent) / 2f, tp)
    }

    /** 绘制单行文本。 */
    private fun drawText(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        size: Float,
        color: Int,
        bold: Boolean = false,
        serif: Boolean = false,
        center: Boolean = false,
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = size
            textAlign = if (center) Paint.Align.CENTER else Paint.Align.LEFT
            typeface = Typeface.create(
                if (serif) Typeface.SERIF else Typeface.SANS_SERIF,
                if (bold) Typeface.BOLD else Typeface.NORMAL,
            )
        }
        canvas.drawText(text, x, y, paint)
    }

    /** 绘制横线。 */
    private fun drawLine(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            strokeWidth = width
            alpha = 120
        }
        canvas.drawLine(x1, y1, x2, y2, paint)
    }

    /** 按最大宽度自动换行绘制文本，返回绘制结束后的 y 坐标。 */
    private fun drawWrapped(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        maxWidth: Float,
        size: Float,
        color: Int,
        lineHeight: Float,
        center: Boolean = false,
        maxLines: Int = 6,
    ): Float {
        if (text.isBlank()) return y
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = size
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textAlign = if (center) Paint.Align.CENTER else Paint.Align.LEFT
        }
        val lines = ArrayList<String>()
        var current = StringBuilder()
        for (ch in text) {
            if (ch == '\n') {
                lines.add(current.toString())
                current = StringBuilder()
                continue
            }
            val candidate = current.toString() + ch
            if (paint.measureText(candidate) > maxWidth && current.isNotEmpty()) {
                lines.add(current.toString())
                current = StringBuilder().append(ch)
            } else {
                current.append(ch)
            }
        }
        if (current.isNotEmpty()) lines.add(current.toString())
        var baseline = y
        for ((idx, line) in lines.take(maxLines).withIndex()) {
            val drawLine = if (idx == maxLines - 1 && lines.size > maxLines) line.dropLast(1) + "…" else line
            canvas.drawText(drawLine, x, baseline, paint)
            baseline += lineHeight
        }
        return baseline
    }

    /** 保存到缓存 exports 目录并返回分享 URI。 */
    private fun saveToCache(context: Context, bitmap: Bitmap, fileName: String): Uri {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, fileName)
        FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    /** 分享海报（系统分享面板）。 */
    fun shareBitmap(context: Context, bitmap: Bitmap, fileName: String) {
        val uri = saveToCache(context, bitmap, fileName)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "分享黄历图片").apply {
            if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    /** 保存海报到系统相册（Android 10+ 走 MediaStore，无需存储权限）。 */
    fun saveBitmapToGallery(context: Context, bitmap: Bitmap, fileName: String): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/黄历")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
                resolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "黄历",
                ).apply { mkdirs() }
                val file = File(dir, fileName)
                FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
                MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/png"), null)
                true
            }
        }.getOrDefault(false)
    }

    /** 生成带时间戳的海报文件名。 */
    fun posterFileName(prefix: String): String {
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(java.util.Date())
        return "${prefix}_$stamp.png"
    }
}
