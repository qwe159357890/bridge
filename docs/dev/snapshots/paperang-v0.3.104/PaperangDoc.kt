package my.bridge.com.paperang

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * 喵喵机打印的「文档」模型：由多个内容块（文字/图片/二维码/边框卡片/清单/分割线/留白）组成，
 * 排版后渲染成 384 点宽的 1bpp 打印数据。对应原型 v3 的 `layoutDoc` / `paintDoc`。
 *
 * 纸张参数与 Paperang_P1S 一致：宽 384 点、左右边距各 16 点、203dpi。
 * 渲染结果可经 [PaperangProtocol.toPreviewBitmap] 转成预览图，实现「所见即所打」。
 */

/** 文档块类型。 */
enum class BlockType { TEXT, IMAGE, QR, BOX, LIST, DIVIDER, SPACER }

/** 文档内容块。字段名与原型 v3 的 JSON 模型对齐，便于记忆系统序列化。 */
data class DocBlock(
    val type: BlockType,
    // TEXT
    var text: String = "",
    var size: Int = 12,          // 字号（磅 = 「号」）
    var bold: Boolean = false,
    var align: String = "left",  // left / center / right
    // IMAGE
    var src: Bitmap? = null,
    var widthPct: Int = 100,     // 宽度百分比（40–100）
    var dither: Boolean = true,
    // QR
    var qrText: String = "",
    var qrSize: Int = 120,       // 二维码边长（点）
    // BOX
    var title: Boolean = true,   // 第一行作为标题
    // LIST
    var items: List<DocListItem> = emptyList(),
    // DIVIDER
    var style: String = "solid", // solid / thick / dashed
    // SPACER
    var rows: Int = 24,
)

/** 清单项。 */
data class DocListItem(var text: String = "", var done: Boolean = false)

/** 打印文档：名称 + 块列表。 */
data class PrintDoc(val name: String, val blocks: MutableList<DocBlock>)

/** 排版与渲染。 */
object PaperangDoc {

    private const val W = PaperangProtocol.WIDTH_PX          // 384
    private const val M = 16                                  // 左右边距
    private const val CW = W - 2 * M                          // 内容宽 352

    private val FONT = Typeface.create("sans-serif", Typeface.NORMAL)

    /** 把文档排版成整页 1bpp 数据（每行 lineBytes 字节，宽 384 点）。 */
    fun render(doc: PrintDoc): ByteArray {
        val canvas = Canvas(Bitmap.createBitmap(W, 1, Bitmap.Config.ARGB_8888))
        // 先量出总行数
        val totalRows = measureRows(doc)
        val bmp = Bitmap.createBitmap(W, totalRows, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        paint(c, doc)
        return PaperangProtocol.to1bpp(bmp, dither = false)
    }

    /** 计算文档总行数（供「预计用纸」「长度」显示）。 */
    fun measureRows(doc: PrintDoc): Int = TOP_PAD + doc.blocks.sumOf { blockRows(it) } + BOTTOM_PAD

    /** 纸张上下各留的空白行数。 */
    const val TOP_PAD = 6
    const val BOTTOM_PAD = 6

    /**
     * 单个内容块占的行数。排版、预览高亮、点击命中共用这一份计算，
     * 三处必须一致，否则点中的块和高亮的块会错位。
     */
    fun blockRows(b: DocBlock): Int = when (b.type) {
        BlockType.TEXT -> PaperangProtocol.lineHeightPx(b.size) * PaperangProtocol.wrapText(b.text, textPaint(b.size, b.bold), CW).size
        BlockType.IMAGE -> imageHeight(b)
        BlockType.QR -> qrSide(b.qrText, b.qrSize)
        BlockType.DIVIDER -> 12 + (if (b.style == "thick") 5 else 2) + 12
        BlockType.BOX -> boxHeight(b)
        BlockType.LIST -> listHeight(b)
        BlockType.SPACER -> b.rows
    }

    private fun paint(c: Canvas, doc: PrintDoc) {
        var y = TOP_PAD.toFloat()
        for (b in doc.blocks) {
            when (b.type) {
                BlockType.TEXT -> y = paintText(c, b, y)
                BlockType.IMAGE -> y = paintImage(c, b, y)
                BlockType.QR -> y = paintQr(c, b, y)
                BlockType.DIVIDER -> y = paintDivider(c, b, y)
                BlockType.BOX -> y = paintBox(c, b, y)
                BlockType.LIST -> y = paintList(c, b, y)
                BlockType.SPACER -> y += b.rows
            }
        }
    }

    // ---------------- 文字 ----------------

    private fun textPaint(size: Int, bold: Boolean): Paint {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.typeface = if (bold) Typeface.create("sans-serif", Typeface.BOLD) else FONT
        p.textSize = PaperangProtocol.ptToPx(size).toFloat()
        p.color = Color.BLACK
        return p
    }

    private fun paintText(c: Canvas, b: DocBlock, top: Float): Float {
        val px = PaperangProtocol.ptToPx(b.size)
        val lh = PaperangProtocol.lineHeightPx(b.size)
        val p = textPaint(b.size, b.bold)
        val x = when (b.align) {
            "center" -> W / 2f
            "right" -> (W - M).toFloat()
            else -> M.toFloat()
        }
        p.textAlign = when (b.align) {
            "center" -> Paint.Align.CENTER
            "right" -> Paint.Align.RIGHT
            else -> Paint.Align.LEFT
        }
        val baseline = (px * 1.08f)
        var y = top
        for (ln in PaperangProtocol.wrapText(b.text, p, CW)) {
            c.drawText(ln, x, y + baseline, p)
            y += lh
        }
        return y
    }

    // ---------------- 图片 ----------------

    private fun imageWidth(b: DocBlock): Int = Math.max(48, Math.round(CW * (b.widthPct.coerceIn(40, 100)) / 100f))

    private fun imageHeight(b: DocBlock): Int {
        val bm = b.src ?: return 60
        val w = imageWidth(b)
        return Math.max(1, Math.round(bm.height.toFloat() * w / bm.width))
    }

    private fun paintImage(c: Canvas, b: DocBlock, top: Float): Float {
        val bm = b.src ?: return top + 60
        val w = imageWidth(b)
        val h = imageHeight(b)
        val x = when (b.align) {
            "center" -> (W - w) / 2f
            "right" -> (W - M - w).toFloat()
            else -> M.toFloat()
        }
        // 缩放到位后先画到临时位图，再二值化（抖动由调用方决定整体统一处理，
        // 但这里需要保留灰度，所以先画灰度图，最终整页统一二值化）
        val tmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(tmp).drawBitmap(bm, null, android.graphics.Rect(0, 0, w, h), null)
        c.drawBitmap(tmp, x, top, null)
        return top + h
    }

    // ---------------- 二维码 ----------------

    private fun qrMatrix(text: String): BooleanArray? {
        val data = text.ifEmpty { " " }
        return try {
            val hints = mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN to 1,
            )
            val matrix = QRCodeWriter().encode(data, BarcodeFormat.QR_CODE, 0, 0, hints)
            val n = matrix.width
            val out = BooleanArray(n * n)
            for (r in 0 until n) for (c in 0 until n) out[r * n + c] = matrix.get(c, r)
            out
        } catch (e: Exception) {
            null
        }
    }

    /** 二维码边长（点）：每个模块取整数点，四周留 4 个模块的白边。模块数取决于二维码内容。 */
    private fun qrSide(text: String, size: Int): Int {
        val m = qrMatrix(text)
        val n = if (m == null) 21 else Math.sqrt(m.size.toDouble()).toInt()
        val q = 4
        val mod = Math.max(2, size / (n + q * 2))
        return mod * (n + q * 2)
    }

    private fun paintQr(canvas: Canvas, b: DocBlock, top: Float): Float {
        val m = qrMatrix(b.qrText)
        val n = if (m == null) 21 else Math.sqrt(m.size.toDouble()).toInt()
        val q = 4
        val side = qrSide(b.qrText, b.qrSize)
        val mod = side / (n + q * 2)
        val x = ((W - side) / 2).toFloat()
        val p = Paint().apply { color = Color.BLACK }
        if (m != null) {
            for (r in 0 until n) for (col in 0 until n) {
                if (m[r * n + col]) {
                    canvas.drawRect(x + (col + q) * mod, top + (r + q) * mod, x + (col + q + 1) * mod, top + (r + q + 1) * mod, p)
                }
            }
        }
        return top + side
    }

    // ---------------- 分割线 ----------------

    private fun paintDivider(c: Canvas, b: DocBlock, top: Float): Float {
        var y = top + 12
        val th = if (b.style == "thick") 5 else 2
        val p = Paint().apply { color = Color.BLACK }
        when (b.style) {
            "dashed" -> {
                var x = M
                while (x < W - M) {
                    c.drawRect(x.toFloat(), y, (x + 12).toFloat(), y + th, p)
                    x += 20
                }
            }
            else -> c.drawRect(M.toFloat(), y, (W - M).toFloat(), y + th, p)
        }
        y += th + 12
        return y
    }

    // ---------------- 边框卡片 ----------------

    private fun boxHeight(b: DocBlock): Int {
        val bw = 3
        val pad = 12
        val iw = CW - bw * 2 - pad * 2
        val lh = Math.round(14 * 203f / 72f * 1.42f)
        val tlh = Math.round(16 * 203f / 72f * 1.42f)
        val p = textPaint(14, false)
        val ls = PaperangProtocol.wrapText(b.text, p, iw)
        val useT = b.title && ls.size > 1
        return bw * 2 + pad * 2 + (if (useT) tlh + 6 + (ls.size - 1) * lh else ls.size * lh)
    }

    private fun paintBox(c: Canvas, b: DocBlock, top: Float): Float {
        val bw = 3
        val pad = 12
        val iw = CW - bw * 2 - pad * 2
        val lh = Math.round(14 * 203f / 72f * 1.42f)
        val tlh = Math.round(16 * 203f / 72f * 1.42f)
        val p = textPaint(14, false)
        val ls = PaperangProtocol.wrapText(b.text, p, iw)
        val useT = b.title && ls.size > 1
        val h = boxHeight(b)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = bw.toFloat()
            color = Color.BLACK
        }
        val left = (M + bw).toFloat()
        val topY = top + bw
        c.drawRect(left, topY, (W - M - bw).toFloat(), top + h - bw, stroke)
        val tx = (M + bw + pad).toFloat()
        if (useT) {
            val tp = textPaint(16, true)
            c.drawText(ls[0], tx, topY + pad + 21, tp)
            p.textAlign = Paint.Align.LEFT
            ls.drop(1).forEachIndexed { i, ln -> c.drawText(ln, tx, topY + pad + tlh + 6 + i * lh + 16, p) }
        } else {
            p.textAlign = Paint.Align.LEFT
            ls.forEachIndexed { i, ln -> c.drawText(ln, tx, topY + pad + i * lh + 16, p) }
        }
        return top + h
    }

    // ---------------- 清单 ----------------

    private fun listHeight(b: DocBlock): Int {
        var h = 0
        if (b.text.isNotEmpty()) h += Math.round(16 * 203f / 72f * 1.42f)
        val p = textPaint(14, false)
        for (it in b.items) {
            val lh = Math.round(14 * 203f / 72f * 1.42f)
            val ls = PaperangProtocol.wrapText(it.text, p, CW - 32)
            h += Math.max(26, ls.size * lh) + 8
        }
        return h + 6
    }

    private fun paintList(c: Canvas, b: DocBlock, top: Float): Float {
        var y = top
        if (b.text.isNotEmpty()) {
            val lh = Math.round(16 * 203f / 72f * 1.42f)
            val p = textPaint(16, true)
            p.textAlign = Paint.Align.LEFT
            c.drawText(b.text, M.toFloat(), y + 24, p)
            y += lh
        }
        val p = textPaint(14, false)
        p.textAlign = Paint.Align.LEFT
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = Color.BLACK
        }
        val fill = Paint().apply { color = Color.BLACK }
        for (it in b.items) {
            val ls = PaperangProtocol.wrapText(it.text, p, CW - 32)
            val lh = Math.round(14 * 203f / 72f * 1.42f)
            val h = Math.max(26, ls.size * lh)
            c.drawRect(M + 1.5f, y + 1.5f, M + 22.5f, y + 22.5f, stroke)
            if (it.done) {
                val check = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 3f
                    color = Color.BLACK
                }
                c.drawLine(M + 5f, y + 12f, M + 10f, y + 17f, check)
                c.drawLine(M + 10f, y + 17f, M + 19f, y + 6f, check)
            }
            ls.forEachIndexed { i, ln ->
                val yy = y + i * lh + 22
                c.drawText(ln, (M + 32).toFloat(), yy, p)
                if (it.done) c.drawRect((M + 32).toFloat(), yy - 9, (M + 32).toFloat() + p.measureText(ln), yy - 7, fill)
            }
            y += h + 8
        }
        return y + 6
    }
}
