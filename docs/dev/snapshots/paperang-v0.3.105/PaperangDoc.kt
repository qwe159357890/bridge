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
 * 排版后渲染成 384 点宽的 1bpp 打印数据。
 *
 * 纸张参数与 Paperang_P1S 一致：宽 384 点、左右边距各 16 点、203dpi。
 *
 * **模型是只读的。** 每种内容块的所有字段都是 val，文档的块列表也是只读列表。
 * 修改内容时生成新的块和新的文档，不原地改任何字段。原因：界面按「新值和旧值是否相同」
 * 决定要不要刷新，原地修改会让界面看到的对象始终是同一个，从而不刷新。
 * 所有修改都走 [reduce]，见 `PaperangEditor.kt`。
 */

/** 对齐方式。 */
enum class Align { LEFT, CENTER, RIGHT }

/** 分割线样式。 */
enum class DividerStyle { SOLID, THICK, DASHED }

/** 内容块类型。 */
enum class BlockType { TEXT, IMAGE, QR, BOX, LIST, DIVIDER, SPACER }

/** 内容块。 */
sealed interface Block {
    val type: BlockType
}

/** 文字。 */
data class TextBlock(
    val text: String = "",
    val size: Int = 12,
    val bold: Boolean = false,
    val align: Align = Align.LEFT,
) : Block {
    override val type get() = BlockType.TEXT
}

/** 图片。[src] 只被读取、不被修改，所以放在只读模型里是安全的。 */
data class ImageBlock(
    val src: Bitmap? = null,
    val widthPct: Int = 100,      // 40–100
    val align: Align = Align.CENTER,
    val dither: Boolean = true,
) : Block {
    override val type get() = BlockType.IMAGE
}

/** 二维码。 */
data class QrBlock(
    val text: String = "",
    val size: Int = 120,          // 边长（点）
) : Block {
    override val type get() = BlockType.QR
}

/** 边框卡片：一个标题加若干行内容。 */
data class BoxBlock(
    val title: String = "",
    val body: String = "",
    val titleAsHeading: Boolean = true,   // 为 false 时标题并入正文
) : Block {
    override val type get() = BlockType.BOX
}

/** 清单的一项。 */
data class ListItem(val text: String = "", val done: Boolean = false)

/** 清单。 */
data class ListBlock(
    val title: String = "",
    val items: List<ListItem> = emptyList(),
) : Block {
    override val type get() = BlockType.LIST
}

/** 分割线。 */
data class DividerBlock(val style: DividerStyle = DividerStyle.SOLID) : Block {
    override val type get() = BlockType.DIVIDER
}

/** 留白，高度以打印行数计（8 行 = 1 毫米）。 */
data class SpacerBlock(val rows: Int = 24) : Block {
    override val type get() = BlockType.SPACER
}

/** 打印文档：名称 + 只读的块列表。 */
data class PrintDoc(val name: String, val blocks: List<Block> = emptyList())

/** 排版与渲染。 */
object PaperangDoc {

    private const val W = PaperangProtocol.WIDTH_PX          // 384
    private const val M = 16                                  // 左右边距
    private const val CW = W - 2 * M                          // 内容宽 352

    /** 纸张上下各留的空白行数。 */
    const val TOP_PAD = 6
    const val BOTTOM_PAD = 6

    /** 边框卡片的线宽和内边距（点）。 */
    private const val BOX_BORDER = 3
    private const val BOX_PAD = 12

    /** 边框卡片与清单的字号（磅）。 */
    const val HEADING_PT = 16
    const val BODY_PT = 14

    private val FONT = Typeface.create("sans-serif", Typeface.NORMAL)
    private val FONT_BOLD = Typeface.create("sans-serif", Typeface.BOLD)

    // ==================================================================
    // 高度
    // ==================================================================

    /** 文档总行数（「预计用纸」「长度」显示用）。 */
    fun measureRows(doc: PrintDoc): Int = TOP_PAD + doc.blocks.sumOf { blockRows(it) } + BOTTOM_PAD

    /**
     * 单个内容块占的行数。整页渲染和逐块预览都按这个高度分配位置，
     * 所以纸上的每一块和打印出来的对应部分总是等高。
     */
    fun blockRows(b: Block): Int = when (b) {
        is TextBlock -> PaperangProtocol.lineHeightPx(b.size) * textLines(b).size
        is ImageBlock -> imageHeight(b)
        is QrBlock -> qrSide(b.text, b.size)
        is DividerBlock -> 12 + dividerThickness(b.style) + 12
        is BoxBlock -> boxHeight(b)
        is ListBlock -> listHeight(b)
        is SpacerBlock -> b.rows
    }

    private fun textLines(b: TextBlock): List<String> =
        PaperangProtocol.wrapText(b.text, textPaint(b.size, b.bold), CW)

    private fun imageWidth(b: ImageBlock): Int =
        Math.max(48, Math.round(CW * b.widthPct.coerceIn(40, 100) / 100f))

    private fun imageHeight(b: ImageBlock): Int {
        val bm = b.src ?: return 60
        val w = imageWidth(b)
        return Math.max(1, Math.round(bm.height.toFloat() * w / bm.width))
    }

    private fun dividerThickness(style: DividerStyle): Int = if (style == DividerStyle.THICK) 5 else 2

    /** 边框卡片的标题行和正文行。 */
    private class BoxLines(val title: List<String>, val body: List<String>)

    private fun boxLines(b: BoxBlock): BoxLines {
        val iw = CW - BOX_BORDER * 2 - BOX_PAD * 2
        val body = if (b.body.isEmpty()) emptyList() else PaperangProtocol.wrapText(b.body, textPaint(BODY_PT, false), iw)
        val heading = if (b.title.isNotBlank() && b.titleAsHeading) PaperangProtocol.wrapText(b.title, textPaint(HEADING_PT, true), iw) else emptyList()
        if (heading.isNotEmpty()) return BoxLines(heading, body)
        // 没有作为标题时，标题文字并到正文第一行
        val merged = if (b.title.isEmpty()) body else listOf(b.title) + body
        return BoxLines(emptyList(), merged)
    }

    private fun boxHeight(b: BoxBlock): Int {
        val l = boxLines(b)
        val titleH = l.title.size * PaperangProtocol.lineHeightPx(HEADING_PT)
        val bodyH = l.body.size * PaperangProtocol.lineHeightPx(BODY_PT)
        val gap = if (titleH > 0 && bodyH > 0) 6 else 0
        val inner = when {
            titleH + bodyH > 0 -> titleH + gap + bodyH
            else -> PaperangProtocol.lineHeightPx(BODY_PT)      // 空卡片至少留一行高，方便在纸上点中
        }
        return BOX_BORDER * 2 + BOX_PAD * 2 + inner
    }

    private fun listHeight(b: ListBlock): Int {
        var h = 0
        if (b.title.isNotEmpty()) h += PaperangProtocol.lineHeightPx(HEADING_PT)
        val p = textPaint(BODY_PT, false)
        for (it in b.items) {
            val lines = PaperangProtocol.wrapText(it.text, p, CW - 32).size
            h += Math.max(26, lines * PaperangProtocol.lineHeightPx(BODY_PT)) + 8
        }
        if (b.items.isEmpty()) h += 30      // 空清单留出一行高，方便在纸上点中
        return h + 6
    }

    // ==================================================================
    // 渲染
    // ==================================================================

    /** 把整份文档排版成 1bpp 打印数据（每行 [PaperangProtocol.lineBytes] 字节，宽 384 点）。 */
    fun render(doc: PrintDoc): ByteArray {
        val rows = measureRows(doc).coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(W, rows, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        var y = TOP_PAD
        for (b in doc.blocks) {
            c.save()
            c.translate(0f, y.toFloat())
            paintBlock(c, b)
            c.restore()
            y += blockRows(b)
        }
        return PaperangProtocol.to1bpp(bmp, dither = false)
    }

    /**
     * 单独渲染一个内容块，得到它在纸上显示用的预览图（宽 384 点、高 [blockRows] 行）。
     * 和 [render] 调用同一个 [paintBlock]，所以纸上的显示和打印结果出自同一份绘制。
     */
    fun renderBlock(b: Block): Bitmap? {
        val rows = blockRows(b)
        if (rows <= 0) return null
        val bmp = Bitmap.createBitmap(W, rows, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        paintBlock(c, b)
        return PaperangProtocol.toPreviewBitmap(PaperangProtocol.to1bpp(bmp, dither = false))
    }

    /** 在画布上绘制一个内容块，块的顶边在画布的 y = 0 处。 */
    private fun paintBlock(c: Canvas, b: Block) {
        when (b) {
            is TextBlock -> paintText(c, b)
            is ImageBlock -> paintImage(c, b)
            is QrBlock -> paintQr(c, b)
            is DividerBlock -> paintDivider(c, b)
            is BoxBlock -> paintBox(c, b)
            is ListBlock -> paintList(c, b)
            is SpacerBlock -> {}
        }
    }

    private fun textPaint(size: Int, bold: Boolean): Paint {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.typeface = if (bold) FONT_BOLD else FONT
        p.textSize = PaperangProtocol.ptToPx(size).toFloat()
        p.color = Color.BLACK
        return p
    }

    /** 给定对齐方式下的 x 坐标（点）与对应的绘制对齐方式。 */
    private fun alignX(align: Align): Float = when (align) {
        Align.CENTER -> W / 2f
        Align.RIGHT -> (W - M).toFloat()
        Align.LEFT -> M.toFloat()
    }

    private fun paintText(c: Canvas, b: TextBlock) {
        val px = PaperangProtocol.ptToPx(b.size)
        val lh = PaperangProtocol.lineHeightPx(b.size)
        val p = textPaint(b.size, b.bold)
        val x = alignX(b.align)
        p.textAlign = when (b.align) {
            Align.CENTER -> Paint.Align.CENTER
            Align.RIGHT -> Paint.Align.RIGHT
            Align.LEFT -> Paint.Align.LEFT
        }
        val baseline = px * 1.08f
        var y = 0f
        for (ln in textLines(b)) {
            c.drawText(ln, x, y + baseline, p)
            y += lh
        }
    }

    private fun paintImage(c: Canvas, b: ImageBlock) {
        val bm = b.src ?: return
        val w = imageWidth(b)
        val h = imageHeight(b)
        val x = when (b.align) {
            Align.CENTER -> (W - w) / 2f
            Align.RIGHT -> (W - M - w).toFloat()
            Align.LEFT -> M.toFloat()
        }
        val tmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(tmp).drawBitmap(bm, null, android.graphics.Rect(0, 0, w, h), null)
        c.drawBitmap(tmp, x, 0f, null)
    }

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
            for (r in 0 until n) for (col in 0 until n) out[r * n + col] = matrix.get(col, r)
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

    private fun paintQr(c: Canvas, b: QrBlock) {
        val m = qrMatrix(b.text)
        val n = if (m == null) 21 else Math.sqrt(m.size.toDouble()).toInt()
        val q = 4
        val side = qrSide(b.text, b.size)
        val mod = side / (n + q * 2)
        val x = ((W - side) / 2).toFloat()
        val p = Paint().apply { color = Color.BLACK }
        if (m != null) {
            for (r in 0 until n) for (col in 0 until n) {
                if (m[r * n + col]) {
                    c.drawRect(x + (col + q) * mod, ((r + q) * mod).toFloat(), x + (col + q + 1) * mod, ((r + q + 1) * mod).toFloat(), p)
                }
            }
        }
    }

    private fun paintDivider(c: Canvas, b: DividerBlock) {
        val y = 12f
        val th = dividerThickness(b.style)
        val p = Paint().apply { color = Color.BLACK }
        when (b.style) {
            DividerStyle.DASHED -> {
                var x = M
                while (x < W - M) {
                    c.drawRect(x.toFloat(), y, Math.min(x + 12, W - M).toFloat(), y + th, p)
                    x += 20
                }
            }
            else -> c.drawRect(M.toFloat(), y, (W - M).toFloat(), y + th, p)
        }
    }

    private fun paintBox(c: Canvas, b: BoxBlock) {
        val h = boxHeight(b)
        val l = boxLines(b)
        val tlh = PaperangProtocol.lineHeightPx(HEADING_PT)
        val lh = PaperangProtocol.lineHeightPx(BODY_PT)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = BOX_BORDER.toFloat()
            color = Color.BLACK
        }
        val left = (M + BOX_BORDER).toFloat()
        val topY = BOX_BORDER.toFloat()
        val right = (W - M - BOX_BORDER).toFloat()
        val bottom = (h - BOX_BORDER).toFloat()
        c.drawRect(left, topY, right, bottom, stroke)
        val tx = (M + BOX_BORDER + BOX_PAD).toFloat()
        val topText = topY + BOX_PAD
        val tp = textPaint(HEADING_PT, true)
        tp.textAlign = Paint.Align.LEFT
        l.title.forEachIndexed { i, ln -> c.drawText(ln, tx, topText + 21f + i * tlh, tp) }
        val p = textPaint(BODY_PT, false)
        p.textAlign = Paint.Align.LEFT
        val bodyTop = if (l.title.isEmpty()) topText else topText + l.title.size * tlh + 6
        l.body.forEachIndexed { i, ln -> c.drawText(ln, tx, bodyTop + 16f + i * lh, p) }
    }

    private fun paintList(c: Canvas, b: ListBlock) {
        var y = 0f
        val lh = PaperangProtocol.lineHeightPx(BODY_PT)
        if (b.title.isNotEmpty()) {
            val p = textPaint(HEADING_PT, true)
            p.textAlign = Paint.Align.LEFT
            c.drawText(b.title, M.toFloat(), y + 24f, p)
            y += PaperangProtocol.lineHeightPx(HEADING_PT)
        }
        val p = textPaint(BODY_PT, false)
        p.textAlign = Paint.Align.LEFT
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = Color.BLACK
        }
        val fill = Paint().apply { color = Color.BLACK }
        for (it in b.items) {
            val ls = PaperangProtocol.wrapText(it.text, p, CW - 32)
            val h = Math.max(26, ls.size * lh)
            c.drawRect(M + 1.5f, y + 1.5f, M + 22.5f, y + 22.5f, stroke)
            if (it.done) {
                c.drawLine(M + 5f, y + 12f, M + 10f, y + 17f, stroke)
                c.drawLine(M + 10f, y + 17f, M + 19f, y + 6f, stroke)
            }
            ls.forEachIndexed { i, ln ->
                val yy = y + i * lh + 22f
                c.drawText(ln, (M + 32).toFloat(), yy, p)
                if (it.done) c.drawRect((M + 32).toFloat(), yy - 9f, (M + 32).toFloat() + p.measureText(ln), yy - 7f, fill)
            }
            y += h + 8
        }
    }
}
