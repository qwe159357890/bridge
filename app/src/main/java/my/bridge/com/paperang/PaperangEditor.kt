package my.bridge.com.paperang

import android.graphics.Bitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 编辑器的状态与全部修改逻辑。
 *
 * 界面只做两件事：把 [EditorState] 显示出来，把用户的操作变成 [EditEvent] 交回来。
 * 文档怎么改都在 [reduce] 里，它不依赖界面，可以单独测试。
 *
 * 每次修改都生成新的文档对象，所以界面一定能看出「内容变了」。
 */

/** 编辑器状态。[doc] 是当前文档；[past]、[future] 是撤销和重做用的历史文档。 */
data class EditorState(
    val doc: PrintDoc,
    val sel: Int = if (doc.blocks.isEmpty()) -1 else 0,
    val past: List<PrintDoc> = emptyList(),
    val future: List<PrintDoc> = emptyList(),
    /** 每次修改加一。界面用它判断文档是否需要重新保存。 */
    val revision: Long = 0,
    /** 当前选中的块是不是刚添加的（刚添加的文字块会直接把光标放进输入框）。 */
    val inserted: Boolean = false,
    /** 上一次修改的合并标识和时刻，只用于把连续输入合并成一步撤销。 */
    val lastKey: String? = null,
    val lastAt: Long = Long.MIN_VALUE,
) {
    val selected: Block? get() = doc.blocks.getOrNull(sel)
    val canUndo: Boolean get() = past.isNotEmpty()
    val canRedo: Boolean get() = future.isNotEmpty()
}

/** 用户的编辑操作。 */
sealed interface EditEvent {

    /** 选中第 [index] 块；-1 表示不选中。 */
    data class Select(val index: Int) : EditEvent

    // ---- 输入文字（连续输入在撤销里合并成一步）----
    data class SetText(val index: Int, val text: String) : EditEvent
    data class SetBoxTitle(val index: Int, val text: String) : EditEvent
    data class SetBoxBody(val index: Int, val text: String) : EditEvent
    data class SetListTitle(val index: Int, val text: String) : EditEvent
    data class SetItemText(val index: Int, val item: Int, val text: String) : EditEvent
    data class SetQrText(val index: Int, val text: String) : EditEvent

    // ---- 清单 ----
    data class ToggleItem(val index: Int, val item: Int) : EditEvent
    data class AddItem(val index: Int) : EditEvent
    data class RemoveItem(val index: Int, val item: Int) : EditEvent

    // ---- 样式 ----
    // [part] 指明改的是哪一部分的文字：边框卡片、清单的标题（TITLE）或内容、条目（MAIN）。
    // 纯文字块只有一部分，不需要填。
    data class StepTextSize(val index: Int, val delta: Int, val part: Part = Part.MAIN) : EditEvent
    data class SetTextBold(val index: Int, val bold: Boolean, val part: Part = Part.MAIN) : EditEvent
    data class SetTextAlign(val index: Int, val align: Align, val part: Part = Part.MAIN) : EditEvent
    data class ApplyTextStyle(val index: Int, val size: Int, val bold: Boolean, val align: Align, val part: Part = Part.MAIN) : EditEvent
    data class SetQrSize(val index: Int, val size: Int) : EditEvent
    data class SetImage(val index: Int, val bitmap: Bitmap?) : EditEvent
    data class SetImageWidth(val index: Int, val widthPct: Int) : EditEvent
    data class SetImageDither(val index: Int, val dither: Boolean) : EditEvent
    data class SetDividerStyle(val index: Int, val style: DividerStyle) : EditEvent
    data class StepSpacer(val index: Int, val deltaRows: Int) : EditEvent

    // ---- 块的增删和顺序 ----
    /** 在末尾加一块并选中它。 */
    data class Insert(val block: Block) : EditEvent
    data class Duplicate(val index: Int) : EditEvent
    data class Move(val index: Int, val delta: Int) : EditEvent
    data class Delete(val index: Int) : EditEvent
    /** 用给定的内容替换整份文档（恢复模板原样、清空内容）。 */
    data class ReplaceAll(val blocks: List<Block>) : EditEvent

    object Undo : EditEvent
    object Redo : EditEvent
}

/** 一块内容里可以单独设置文字样式的部分。 */
enum class Part { MAIN, TITLE }

/** 连续输入在这个时间内合并成一步撤销（毫秒）。 */
const val TYPE_MERGE_MS = 1500L

/** 最多保留的撤销步数。 */
const val MAX_HISTORY = 60

/** 字号允许的范围（磅）。 */
const val MIN_TEXT_SIZE = 7
const val MAX_TEXT_SIZE = 32

/** 留白高度允许的范围（行，8 行 = 1 毫米）。 */
const val MIN_SPACER_ROWS = 8
const val MAX_SPACER_ROWS = 96

/**
 * 根据当前状态和一个操作，算出新状态。这是纯函数：不修改 [s]，也不依赖界面。
 * [now] 是当前时刻（毫秒），只用来判断连续输入是否该合并；测试时可以传入固定的值。
 * 操作对当前文档不适用时（例如序号越界、要改的类型不对），原样返回 [s]。
 */
fun reduce(s: EditorState, e: EditEvent, now: Long = 0L): EditorState {
    val d = s.doc

    return when (e) {
        is EditEvent.Select -> {
            if (e.index == s.sel) return s
            val sel = if (e.index in d.blocks.indices) e.index else -1
            s.copy(sel = sel, lastKey = null, inserted = false)
        }

        is EditEvent.SetText -> editTyped<TextBlock>(s, e.index, "text:${e.index}", now) { it.copy(text = e.text) }
        is EditEvent.SetBoxTitle -> editTyped<BoxBlock>(s, e.index, "boxtitle:${e.index}", now) { it.copy(title = e.text) }
        is EditEvent.SetBoxBody -> editTyped<BoxBlock>(s, e.index, "boxbody:${e.index}", now) { it.copy(body = e.text) }
        is EditEvent.SetListTitle -> editTyped<ListBlock>(s, e.index, "listtitle:${e.index}", now) { it.copy(title = e.text) }
        is EditEvent.SetQrText -> editTyped<QrBlock>(s, e.index, "qr:${e.index}", now) { it.copy(text = e.text) }
        is EditEvent.SetItemText -> editTyped<ListBlock>(s, e.index, "item:${e.index}:${e.item}", now) {
            if (e.item !in it.items.indices) null
            else it.copy(items = it.items.mapIndexed { k, v -> if (k == e.item) v.copy(text = e.text) else v })
        }

        is EditEvent.ToggleItem -> editTyped<ListBlock>(s, e.index, null, now) {
            if (e.item !in it.items.indices) null
            else it.copy(items = it.items.mapIndexed { k, v -> if (k == e.item) v.copy(done = !v.done) else v })
        }
        is EditEvent.AddItem -> editTyped<ListBlock>(s, e.index, null, now) { it.copy(items = it.items + ListItem("", false)) }
        is EditEvent.RemoveItem -> editTyped<ListBlock>(s, e.index, null, now) {
            if (e.item !in it.items.indices) null else it.copy(items = it.items.filterIndexed { k, _ -> k != e.item })
        }

        is EditEvent.StepTextSize -> editStyle(s, e.index, e.part, now) { st ->
            st.copy(size = (st.size + e.delta).coerceIn(MIN_TEXT_SIZE, MAX_TEXT_SIZE))
        }
        is EditEvent.SetTextBold -> editStyle(s, e.index, e.part, now) { st -> st.copy(bold = e.bold) }
        is EditEvent.SetTextAlign -> editStyle(s, e.index, e.part, now) { st -> st.copy(align = e.align) }
        is EditEvent.ApplyTextStyle -> editStyle(s, e.index, e.part, now) { st ->
            st.copy(size = e.size.coerceIn(MIN_TEXT_SIZE, MAX_TEXT_SIZE), bold = e.bold, align = e.align)
        }
        is EditEvent.SetQrSize -> editTyped<QrBlock>(s, e.index, null, now) { it.copy(size = e.size) }
        is EditEvent.SetImage -> editTyped<ImageBlock>(s, e.index, null, now) { it.copy(src = e.bitmap) }
        is EditEvent.SetImageWidth -> editTyped<ImageBlock>(s, e.index, null, now) { it.copy(widthPct = e.widthPct.coerceIn(40, 100)) }
        is EditEvent.SetImageDither -> editTyped<ImageBlock>(s, e.index, null, now) { it.copy(dither = e.dither) }
        is EditEvent.SetDividerStyle -> editTyped<DividerBlock>(s, e.index, null, now) { it.copy(style = e.style) }
        is EditEvent.StepSpacer -> editTyped<SpacerBlock>(s, e.index, null, now) {
            it.copy(rows = (it.rows + e.deltaRows).coerceIn(MIN_SPACER_ROWS, MAX_SPACER_ROWS))
        }

        is EditEvent.Insert -> commit(s, d.copy(blocks = d.blocks + e.block), d.blocks.size, null, now, inserted = true)
        is EditEvent.Duplicate -> {
            val b = d.blocks.getOrNull(e.index) ?: return s
            commit(s, d.copy(blocks = d.blocks + b), d.blocks.size, null, now)
        }
        is EditEvent.Move -> {
            val j = e.index + e.delta
            if (e.index !in d.blocks.indices || j !in d.blocks.indices) return s
            val blocks = d.blocks.toMutableList()
            val t = blocks[e.index]; blocks[e.index] = blocks[j]; blocks[j] = t
            commit(s, d.copy(blocks = blocks), j, null, now)
        }
        is EditEvent.Delete -> {
            if (e.index !in d.blocks.indices) return s
            commit(s, d.copy(blocks = d.blocks.filterIndexed { k, _ -> k != e.index }), -1, null, now)
        }
        is EditEvent.ReplaceAll -> commit(s, d.copy(blocks = e.blocks), if (e.blocks.isEmpty()) -1 else s.sel.coerceAtMost(e.blocks.lastIndex), null, now)

        EditEvent.Undo -> {
            val prev = s.past.lastOrNull() ?: return s
            EditorState(
                doc = prev,
                sel = s.sel.coerceAtMost(prev.blocks.lastIndex),
                past = s.past.dropLast(1),
                future = s.future + d,
                revision = s.revision + 1,
            )
        }
        EditEvent.Redo -> {
            val next = s.future.lastOrNull() ?: return s
            EditorState(
                doc = next,
                sel = s.sel.coerceAtMost(next.blocks.lastIndex),
                past = s.past + d,
                future = s.future.dropLast(1),
                revision = s.revision + 1,
            )
        }
    }
}

/**
 * 替换第 [index] 块：只有它是 [T] 类型、并且 [fn] 返回了不同的新块时才修改。
 * [coalesceKey] 不为空表示这是连续输入，撤销时与上一步合并。
 */
private inline fun <reified T : Block> editTyped(
    s: EditorState,
    index: Int,
    coalesceKey: String?,
    now: Long,
    fn: (T) -> Block?,
): EditorState {
    val d = s.doc
    val cur = d.blocks.getOrNull(index) as? T ?: return s
    val next = fn(cur) ?: return s
    if (next == cur) return s
    val blocks = d.blocks.toMutableList()
    blocks[index] = next
    return commit(s, d.copy(blocks = blocks), s.sel, coalesceKey, now)
}

/**
 * 改第 [index] 块里 [part] 那部分文字的样式（字号、加粗、对齐）。
 * 纯文字块只有一部分，对它指定 [Part.TITLE] 时不做任何事；图片、二维码等没有文字的块也不做任何事。
 */
private fun editStyle(
    s: EditorState,
    index: Int,
    part: Part,
    now: Long,
    fn: (TextStyleSpec) -> TextStyleSpec,
): EditorState {
    val d = s.doc
    val cur = d.blocks.getOrNull(index) ?: return s
    val next = when (cur) {
        is TextBlock -> if (part == Part.MAIN) {
            val n = fn(TextStyleSpec(cur.size, cur.bold, cur.align))
            cur.copy(size = n.size, bold = n.bold, align = n.align)
        } else return s
        is BoxBlock -> if (part == Part.TITLE) cur.copy(titleStyle = fn(cur.titleStyle)) else cur.copy(bodyStyle = fn(cur.bodyStyle))
        is ListBlock -> if (part == Part.TITLE) cur.copy(titleStyle = fn(cur.titleStyle)) else cur.copy(itemStyle = fn(cur.itemStyle))
        else -> return s
    }
    if (next == cur) return s
    val blocks = d.blocks.toMutableList()
    blocks[index] = next
    return commit(s, d.copy(blocks = blocks), s.sel, null, now)
}

/** 把一块内容里各部分的样式写成一行，用于日志。标题、内容、条目分开列出。 */
fun describeStyles(b: Block?): String = when (b) {
    null -> "未选中"
    is TextBlock -> "文字：${fmt(TextStyleSpec(b.size, b.bold, b.align))}"
    is BoxBlock -> "边框卡片 标题：${fmt(b.titleStyle)} ｜ 内容：${fmt(b.bodyStyle)}"
    is ListBlock -> "清单 标题：${fmt(b.titleStyle)} ｜ 条目：${fmt(b.itemStyle)}"
    else -> "类型 ${b.type}（没有文字样式）"
}

private fun fmt(st: TextStyleSpec): String = (if (st.bold) "加粗" else "常规") + " " + st.align + " 字号 " + st.size

/** 生成修改后的状态：必要时把修改前的文档记入撤销历史。 */
private fun commit(s: EditorState, doc: PrintDoc, sel: Int, coalesceKey: String?, now: Long, inserted: Boolean = false): EditorState {
    val merge = coalesceKey != null && s.lastKey == coalesceKey && now - s.lastAt in 0 until TYPE_MERGE_MS
    return EditorState(
        doc = doc,
        sel = sel,
        past = if (merge) s.past else (s.past + s.doc).takeLast(MAX_HISTORY),
        future = emptyList(),
        revision = s.revision + 1,
        lastKey = coalesceKey,
        lastAt = if (coalesceKey != null) now else Long.MIN_VALUE,
        inserted = inserted,
    )
}

/**
 * 编辑器的状态持有者。界面通过 [dispatch] 提交操作，通过 [state] 读取当前状态。
 * 文档只保存在这里，界面不留副本。
 */
class PaperangEditor(initial: PrintDoc) {
    private val _state = MutableStateFlow(EditorState(initial))
    val state: StateFlow<EditorState> = _state.asStateFlow()

    /** 当前状态。 */
    val current: EditorState get() = _state.value

    fun dispatch(e: EditEvent) {
        _state.value = reduce(_state.value, e, System.currentTimeMillis())
    }
}
