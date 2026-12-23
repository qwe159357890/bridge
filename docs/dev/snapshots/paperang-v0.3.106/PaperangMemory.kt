package my.bridge.com.paperang

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * 喵喵机打印的「记忆」系统（对应原型 v3 的 localStorage 记忆，四类 + 设置）：
 * - 默认格式：文字（字号/加粗/对齐）、图片（宽度/对齐/抖动）、二维码（尺寸）——「改过即记住」。
 * - 新建草稿：文字/图片/图文/二维码 4 份，各自保留内容与格式。
 * - 常用模板：内容与格式，改动自动保存，可恢复原样。
 * - 最近打印：最多 20 条，每条带完整内容，可重打 / 修改。
 * - 设置：浓度、自动连接、电量刷新周期、低电量提醒值。
 *
 * 用 DataStore 持久化 JSON。位图以 JPEG(Base64) 存进内容里。
 */

private val Context.paperangStore by preferencesDataStore(name = "paperang")

/** 默认格式。 */
data class Defaults(
    val textSize: Int = 12,
    val textBold: Boolean = false,
    val textAlign: Align = Align.LEFT,
    val imageWidthPct: Int = 100,
    val imageAlign: Align = Align.CENTER,
    val imageDither: Boolean = true,
    val qrSize: Int = 120,
)

/** 设置项。 */
data class Settings(
    val density: String = "standard",
    val autoConnect: Boolean = true,
    val battInterval: Int = 30,   // 秒；0 = 关闭
    val lowWarn: Int = 30,        // 百分比
)

/** 最近打印条目。 */
data class HistoryEntry(
    val id: String,
    val name: String,
    val doc: PrintDoc,
    val rows: Int,
    val copies: Int,
    val time: Long,
)

/** 新建入口的初始内容：有上次记住的格式就沿用。 */
private fun newDocDraft(key: String, d: Defaults): PrintDoc = when (key) {
    "text" -> PrintDoc("文字打印", listOf(
        TextBlock("在这里输入要打印的文字", d.textSize, d.textBold, d.textAlign),
    ))
    "image" -> PrintDoc("图片打印", listOf(
        ImageBlock(null, d.imageWidthPct, d.imageAlign, d.imageDither),
    ))
    "mix" -> PrintDoc("图文混排", listOf(
        TextBlock("写一句标题", 18, bold = true),
        ImageBlock(null, d.imageWidthPct, d.imageAlign, d.imageDither),
        TextBlock("补充说明，用小字", 9),
    ))
    "qr" -> PrintDoc("二维码", listOf(
        QrBlock("https://appclient.039039.xyz:15443", d.qrSize),
    ))
    else -> PrintDoc("新建打印")
}

/** 新增内容块时用的初始格式：沿用记住的格式。 */
fun freshBlock(kind: BlockType, d: Defaults): Block = when (kind) {
    BlockType.TEXT -> TextBlock("", d.textSize, d.textBold, d.textAlign)
    BlockType.IMAGE -> ImageBlock(null, d.imageWidthPct, d.imageAlign, d.imageDither)
    BlockType.QR -> QrBlock("https://appclient.039039.xyz:15443", d.qrSize)
    BlockType.BOX -> BoxBlock("标题", "在这里写内容")
    BlockType.LIST -> ListBlock("", listOf(ListItem("新的一项")))
    BlockType.DIVIDER -> DividerBlock()
    BlockType.SPACER -> SpacerBlock()
}

/** 内置模板原件（「恢复模板原样」用）。 */
private val BASE_TEMPLATES: Map<String, Pair<String, (Defaults) -> PrintDoc>> = mapOf(
    "todo" to ("待办清单" to { d ->
        PrintDoc("待办清单", listOf(
            TextBlock("本周待办", 18, bold = true),
            ListBlock("", listOf(
                ListItem("给喵喵机换纸", true), ListItem("整理相册"),
                ListItem("打印测试页"), ListItem("给绿植浇水"),
            )),
            DividerBlock(DividerStyle.DASHED),
            TextBlock("完成一项划掉一项", 9),
        ))
    }),
    "note" to ("留言便签" to { d ->
        PrintDoc("留言便签", listOf(
            BoxBlock("给家人的留言", "饭在锅里，记得先热一下\n我晚上七点回"),
            TextBlock("—— 留于厨房", 9, align = Align.RIGHT),
        ))
    }),
    "label" to ("物品标签" to { d ->
        PrintDoc("物品标签", listOf(
            BoxBlock("投影仪", "资产编号 IT-0231\n2026 年 3 月购入"),
            TextBlock("借用请登记", 9, align = Align.CENTER),
        ))
    }),
    "qr" to ("网址二维码" to { d ->
        PrintDoc("网址二维码", listOf(
            TextBlock("扫码打开 Bridge", 16, bold = true, align = Align.CENTER),
            QrBlock("https://appclient.039039.xyz:15443", 152),
            TextBlock("Bridge · 设备管理面板", 9, align = Align.CENTER),
        ))
    }),
)

/** 记忆系统。单例，DataStore 读一次缓存到内存，写时同步落盘。 */
class PaperangMemory(private val context: Context) {

    private val gson: Gson = GsonBuilder().create()

    private val _state = MutableStateFlow(MemoryState())
    val state: StateFlow<MemoryState> = _state.asStateFlow()

    data class MemoryState(
        val defaults: Defaults = Defaults(),
        val settings: Settings = Settings(),
        val templates: Map<String, PrintDoc> = emptyMap(),
        val history: List<HistoryEntry> = emptyList(),
        val loaded: Boolean = false,
    )

    private var defaults = Defaults()
    private var settings = Settings()
    private var templates: LinkedHashMap<String, PrintDoc> = linkedMapOf()
    private var history: MutableList<HistoryEntry> = mutableListOf()
    private var drafts: MutableMap<String, PrintDoc> = mutableMapOf()

    init {
        load()
    }

    private fun emit() {
        _state.value = MemoryState(
            defaults = defaults,
            settings = settings,
            templates = templates.toMap(),
            history = history.toList(),
            loaded = true,
        )
    }

    private fun load() {
        try {
            val prefs = kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                context.paperangStore.data.first().toPreferences()
            }
            val key = stringPreferencesKey("paperang_state")
            val raw = prefs[key] ?: ""
            if (raw.isNotEmpty()) {
                val obj: Map<String, Any?> = gson.fromJson(raw, object : TypeToken<Map<String, Any?>>() {}.type)
                defaults = decodeDefaults(obj["defaults"]) ?: Defaults()
                settings = decodeSettings(obj["settings"]) ?: Settings()
                templates = decodeTemplates(obj["templates"])
                history = decodeHistory(obj["history"])
                drafts = decodeDrafts(obj["drafts"])
            } else {
                seedTemplates()
            }
        } catch (e: Exception) {
            defaults = Defaults()
            settings = Settings()
            templates = linkedMapOf()
            history = mutableListOf()
            seedTemplates()
        }
        emit()
    }

    private fun seedTemplates() {
        templates = linkedMapOf()
        BASE_TEMPLATES.forEach { (k, v) -> templates[k] = v.second(defaults) }
    }

    fun resetAll() {
        defaults = Defaults()
        settings = Settings()
        templates = linkedMapOf()
        history = mutableListOf()
        drafts = mutableMapOf()
        seedTemplates()
        persist()
        emit()
    }

    // ---------------- 默认格式 ----------------

    fun resetDefaults() {
        defaults = Defaults()
        persist()
        emit()
    }

    fun rememberText(size: Int, bold: Boolean, align: Align) {
        defaults = defaults.copy(textSize = size, textBold = bold, textAlign = align)
        persist()
        emit()
    }

    fun rememberImage(widthPct: Int, align: Align, dither: Boolean) {
        defaults = defaults.copy(imageWidthPct = widthPct, imageAlign = align, imageDither = dither)
        persist()
        emit()
    }

    fun rememberQr(size: Int) {
        defaults = defaults.copy(qrSize = size)
        persist()
        emit()
    }

    /** 把某一块的格式记为「记住的格式」，下次新增同类内容时沿用。只对文字、图片、二维码有效。 */
    fun syncDefaults(b: Block) {
        when (b) {
            is TextBlock -> rememberText(b.size, b.bold, b.align)
            is ImageBlock -> rememberImage(b.widthPct, b.align, b.dither)
            is QrBlock -> rememberQr(b.size)
            else -> {}
        }
    }

    // ---------------- 设置 ----------------

    fun setDensity(v: String) { settings = settings.copy(density = v); persist(); emit() }
    fun setAutoConnect(v: Boolean) { settings = settings.copy(autoConnect = v); persist(); emit() }
    fun setBattInterval(v: Int) { settings = settings.copy(battInterval = v); persist(); emit() }
    fun setLowWarn(v: Int) { settings = settings.copy(lowWarn = v); persist(); emit() }

    // ---------------- 草稿 ----------------

    /** 打开某份草稿：有上次的内容就恢复，没有就用初始内容。 */
    fun openDraft(key: String): PrintDoc = drafts[key] ?: newDocDraft(key, defaults)

    /** 保存某份草稿（内容与格式都保留，下次接着改）。 */
    fun saveDraft(key: String, doc: PrintDoc) {
        drafts[key] = doc
        persist()
        emit()
    }

    fun clearDraft(key: String) {
        drafts.remove(key)
        persist()
        emit()
    }

    fun newDocDraft(key: String): PrintDoc = newDocDraft(key, defaults)

    // ---------------- 模板 ----------------

    fun templateKeys(): List<String> = templates.keys.toList()

    fun template(key: String): PrintDoc? = templates[key]

    fun saveTemplate(name: String, doc: PrintDoc) {
        val key = "c" + System.currentTimeMillis()
        templates[key] = doc.copy(name = name)
        persist()
        emit()
    }

    fun updateTemplate(key: String, doc: PrintDoc) {
        if (templates.containsKey(key)) {
            templates[key] = doc
            persist()
            emit()
        }
    }

    fun restoreTemplate(key: String): PrintDoc? {
        val base = BASE_TEMPLATES[key] ?: return null
        val doc = base.second(defaults)
        templates[key] = doc
        persist()
        emit()
        return doc
    }

    // ---------------- 历史 ----------------

    fun addHistory(doc: PrintDoc, rows: Int, copies: Int) {
        val now = System.currentTimeMillis()
        history.add(0, HistoryEntry("h$now${(Math.random() * 1000).toInt()}", doc.name, doc, rows, copies, now))
        if (history.size > 20) history = history.subList(0, 20).toMutableList()
        persist()
        emit()
    }

    fun updateHistory(id: String, doc: PrintDoc, rows: Int, copies: Int) {
        val i = history.indexOfFirst { it.id == id }
        if (i >= 0) {
            val h = history.removeAt(i)
            history.add(0, h.copy(doc = doc, rows = rows, copies = copies, time = System.currentTimeMillis()))
            persist()
            emit()
        }
    }

    fun historyEntry(id: String): HistoryEntry? = history.firstOrNull { it.id == id }

    fun removeHistory(id: String) {
        history.removeAll { it.id == id }
        persist()
        emit()
    }

    // ---------------- 序列化 ----------------

    /** 写盘专用线程：只开一个，保证后写的快照不会被先写的覆盖。 */
    private val disk = Executors.newSingleThreadExecutor { r -> Thread(r, "paperang-store").apply { isDaemon = true } }
        .asCoroutineDispatcher()

    /**
     * 落盘。内存状态已在调用前改好，这里只负责写到本机：先把当前状态转成文本，
     * 再交给后台线程去写，调用方（通常是界面线程）不等待。
     */
    private fun persist() {
        val obj = mapOf(
            "defaults" to encodeDefaults(defaults),
            "settings" to encodeSettings(settings),
            "templates" to templates.mapValues { encodeDoc(it.value) },
            "history" to history.map { encodeHistory(it) },
            "drafts" to drafts.mapValues { encodeDoc(it.value) },
        )
        val raw = gson.toJson(obj)
        CoroutineScope(disk).launch {
            try {
                context.paperangStore.edit { it[stringPreferencesKey("paperang_state")] = raw }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 写盘失败不影响本次使用，下次修改时会再写一遍
            }
        }
    }

    private fun encodeDefaults(d: Defaults): Map<String, Any?> = mapOf(
        "textSize" to d.textSize, "textBold" to d.textBold, "textAlign" to d.textAlign.name,
        "imageWidthPct" to d.imageWidthPct, "imageAlign" to d.imageAlign.name, "imageDither" to d.imageDither,
        "qrSize" to d.qrSize,
    )

    private fun decodeDefaults(o: Any?): Defaults? {
        val m = o as? Map<*, *> ?: return null
        fun i(k: String, d: Int) = (m[k] as? Number)?.toInt() ?: d
        fun s(k: String, d: String) = m[k] as? String ?: d
        fun b(k: String, d: Boolean) = m[k] as? Boolean ?: d
        // 对齐方式现在存枚举名（LEFT/CENTER/RIGHT），早期版本存的是 left/center/right
        fun al(k: String, d: Align): Align {
            val raw = m[k] as? String ?: return d
            return Align.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: d
        }
        return Defaults(i("textSize", 12), b("textBold", false), al("textAlign", Align.LEFT),
            i("imageWidthPct", 100), al("imageAlign", Align.CENTER), b("imageDither", true), i("qrSize", 120))
    }

    private fun encodeSettings(s: Settings): Map<String, Any?> = mapOf(
        "density" to s.density, "autoConnect" to s.autoConnect,
        "battInterval" to s.battInterval, "lowWarn" to s.lowWarn,
    )

    private fun decodeSettings(o: Any?): Settings? {
        val m = o as? Map<*, *> ?: return null
        fun i(k: String, d: Int) = (m[k] as? Number)?.toInt() ?: d
        fun s(k: String, d: String) = m[k] as? String ?: d
        fun b(k: String, d: Boolean) = m[k] as? Boolean ?: d
        return Settings(s("density", "standard"), b("autoConnect", true), i("battInterval", 30), i("lowWarn", 30))
    }

    private fun encodeDoc(d: PrintDoc): Map<String, Any?> = mapOf(
        "name" to d.name,
        "blocks" to d.blocks.map { encodeBlock(it) },
    )

    private fun decodeDoc(o: Any?): PrintDoc? {
        val m = o as? Map<*, *> ?: return null
        val name = m["name"] as? String ?: "打印"
        val blocks = (m["blocks"] as? List<*>)?.mapNotNull { decodeBlock(it) }?.toList() ?: emptyList()
        return PrintDoc(name, blocks)
    }

    /** 写出一个内容块。字段名与早期版本相同，新旧版本可以互相读取对方保存的内容。 */
    private fun encodeBlock(b: Block): Map<String, Any?> {
        val m = linkedMapOf<String, Any?>("type" to b.type.name)
        when (b) {
            is TextBlock -> { m["text"] = b.text; m["size"] = b.size; m["bold"] = b.bold; m["align"] = b.align.name }
            is ImageBlock -> { m["src"] = b.src?.let { encodeBitmap(it) }; m["widthPct"] = b.widthPct; m["align"] = b.align.name; m["dither"] = b.dither }
            is QrBlock -> { m["qrText"] = b.text; m["qrSize"] = b.size }
            is BoxBlock -> {
                m["text"] = b.title + "\n" + b.body; m["title"] = b.titleAsHeading
                m["titleStyle"] = encodeStyle(b.titleStyle); m["bodyStyle"] = encodeStyle(b.bodyStyle)
            }
            is ListBlock -> {
                m["title"] = b.title; m["items"] = b.items.map { mapOf("text" to it.text, "done" to it.done) }
                m["titleStyle"] = encodeStyle(b.titleStyle); m["itemStyle"] = encodeStyle(b.itemStyle)
            }
            is DividerBlock -> m["style"] = b.style.name
            is SpacerBlock -> m["rows"] = b.rows
        }
        return m
    }

    private fun decodeBlock(o: Any?): Block? {
        val m = o as? Map<*, *> ?: return null
        val type = runCatching { BlockType.valueOf(m["type"] as? String ?: "") }.getOrNull() ?: return null
        fun s(k: String, d: String) = m[k] as? String ?: d
        fun n(k: String, d: Int) = (m[k] as? Number)?.toInt() ?: d
        fun b(k: String, d: Boolean) = m[k] as? Boolean ?: d
        // 对齐方式：新版本存枚举名，早期版本存 left/center/right
        fun al(k: String, d: Align): Align {
            val raw = m[k] as? String ?: return d
            return Align.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: d
        }
        return when (type) {
            BlockType.TEXT -> TextBlock(s("text", ""), n("size", 12), b("bold", false), al("align", Align.LEFT))
            BlockType.IMAGE -> ImageBlock((m["src"] as? String)?.let { decodeBitmap(it) }, n("widthPct", 100), al("align", Align.CENTER), b("dither", true))
            BlockType.QR -> QrBlock(s("qrText", ""), n("qrSize", 120))
            BlockType.BOX -> {
                // 早期版本把标题和内容放在同一个字段里，第一行是标题
                val raw = s("text", "")
                val cut = raw.indexOf('\n')
                val asHeading = b("title", true)
                val titleStyle = decodeStyle(m["titleStyle"], PaperangDoc.HEADING_PT, true)
                val bodyStyle = decodeStyle(m["bodyStyle"], PaperangDoc.BODY_PT, false)
                if (cut < 0) BoxBlock(raw, "", titleAsHeading = false, titleStyle = titleStyle, bodyStyle = bodyStyle)
                else BoxBlock(raw.substring(0, cut), raw.substring(cut + 1), asHeading, titleStyle, bodyStyle)
            }
            BlockType.LIST -> ListBlock(
                s("title", ""), items = (m["items"] as? List<*>)?.mapNotNull { itm ->
                    val im = itm as? Map<*, *> ?: return@mapNotNull null
                    ListItem(im["text"] as? String ?: "", im["done"] as? Boolean ?: false)
                } ?: emptyList(),
                titleStyle = decodeStyle(m["titleStyle"], PaperangDoc.HEADING_PT, true),
                itemStyle = decodeStyle(m["itemStyle"], PaperangDoc.BODY_PT, false),
            )
            BlockType.DIVIDER -> DividerBlock(runCatching { DividerStyle.valueOf(s("style", "SOLID")) }.getOrDefault(DividerStyle.SOLID))
            BlockType.SPACER -> SpacerBlock(n("rows", 24))
        }
    }

    /** 标题、内容、条目的文字样式。升级前保存的内容没有这一项，读取时用默认值。 */
    private fun encodeStyle(st: TextStyleSpec): Map<String, Any?> =
        mapOf("size" to st.size, "bold" to st.bold, "align" to st.align.name)

    private fun decodeStyle(o: Any?, defSize: Int, defBold: Boolean): TextStyleSpec {
        val m = o as? Map<*, *> ?: return TextStyleSpec(defSize, defBold)
        val raw = m["align"] as? String
        val align = Align.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: Align.LEFT
        return TextStyleSpec(
            ((m["size"] as? Number)?.toInt() ?: defSize).coerceIn(MIN_TEXT_SIZE, MAX_TEXT_SIZE),
            m["bold"] as? Boolean ?: defBold,
            align,
        )
    }

    private fun encodeHistory(h: HistoryEntry): Map<String, Any?> = mapOf(
        "id" to h.id, "name" to h.name, "doc" to encodeDoc(h.doc),
        "rows" to h.rows, "copies" to h.copies, "time" to h.time,
    )

    private fun decodeHistory(o: Any?): MutableList<HistoryEntry> {
        val list = o as? List<*> ?: return mutableListOf()
        val out = mutableListOf<HistoryEntry>()
        for (it in list) {
            val m = it as? Map<*, *> ?: continue
            val doc = decodeDoc(m["doc"]) ?: continue
            out += HistoryEntry(
                m["id"] as? String ?: "h${System.currentTimeMillis()}",
                m["name"] as? String ?: doc.name,
                doc,
                (m["rows"] as? Number)?.toInt() ?: 0,
                (m["copies"] as? Number)?.toInt() ?: 1,
                (m["time"] as? Number)?.toLong() ?: 0L,
            )
        }
        return out
    }

    private fun decodeTemplates(o: Any?): LinkedHashMap<String, PrintDoc> {
        val map = o as? Map<*, *> ?: return linkedMapOf()
        val out = LinkedHashMap<String, PrintDoc>()
        for ((k, v) in map) {
            val doc = decodeDoc(v) ?: continue
            out[k as String] = doc
        }
        return out
    }

    private fun decodeDrafts(o: Any?): MutableMap<String, PrintDoc> {
        val map = o as? Map<*, *> ?: return mutableMapOf()
        val out = mutableMapOf<String, PrintDoc>()
        for ((k, v) in map) {
            val doc = decodeDoc(v) ?: continue
            out[k as String] = doc
        }
        return out
    }

    private fun encodeBitmap(bmp: Bitmap): String {
        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 85, baos)
        return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
    }

    private fun decodeBitmap(s: String): Bitmap? {
        return try {
            val bytes = Base64.decode(s, Base64.NO_WRAP)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (e: Exception) {
            null
        }
    }
}
