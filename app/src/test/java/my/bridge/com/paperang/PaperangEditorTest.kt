package my.bridge.com.paperang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 编辑逻辑的单元测试。对应设计文档第八节验收清单里可以在电脑上验证的部分。
 * 每个用例都顺带确认：操作之后得到的是一个不同的新状态（界面据此才会刷新）。
 */
class PaperangEditorTest {

    private fun doc(vararg blocks: Block) = PrintDoc("测试", blocks.toList())

    private fun todo() = EditorState(
        doc(
            TextBlock("本周待办", 18, true),
            ListBlock("", listOf(ListItem("给面包机换纸"), ListItem("买菜", true))),
            DividerBlock(),
            TextBlock("小字", 9),
        ),
    )

    /** 执行一个操作，并确认状态确实变了、文档换成了新对象、原来的文档没被改动。 */
    private fun apply(s: EditorState, e: EditEvent, now: Long = 1000L): EditorState {
        val oldBlocks = s.doc.blocks
        val n = reduce(s, e, now)
        assertNotEquals("操作后状态应当变化: $e", s, n)
        assertNotSame("操作后文档应当是新对象: $e", s.doc, n.doc)
        assertEquals("原文档不应被改动", oldBlocks, s.doc.blocks)
        return n
    }

    private inline fun <reified T : Block> EditorState.block(i: Int): T = doc.blocks[i] as T

    // ---------- 1. 改文字 ----------

    @Test
    fun setText_replacesTextOfSelectedBlockOnly() {
        val s = todo()
        val n = apply(s, EditEvent.SetText(0, "今日待办"))
        assertEquals("今日待办", n.block<TextBlock>(0).text)
        assertEquals("文字变了，其他属性要保留", 18, n.block<TextBlock>(0).size)
        assertTrue(n.block<TextBlock>(0).bold)
        // 没动过的块沿用同一个对象
        assertSame(s.doc.blocks[1], n.doc.blocks[1])
        assertSame(s.doc.blocks[3], n.doc.blocks[3])
    }

    @Test
    fun setText_onWrongBlockType_changesNothing() {
        val s = todo()
        val n = reduce(s, EditEvent.SetText(1, "x"))
        assertSame(s, n)
    }

    @Test
    fun setText_outOfRange_changesNothing() {
        val s = todo()
        assertSame(s, reduce(s, EditEvent.SetText(9, "x")))
        assertSame(s, reduce(s, EditEvent.SetText(-1, "x")))
    }

    // ---------- 2. 改样式，连续多次都生效 ----------

    @Test
    fun textSize_changesEveryTime() {
        var s = todo()
        repeat(5) { s = apply(s, EditEvent.StepTextSize(0, +1)) }
        assertEquals(23, s.block<TextBlock>(0).size)
        repeat(30) { s = reduce(s, EditEvent.StepTextSize(0, +1)) }
        assertEquals("字号不超过上限", MAX_TEXT_SIZE, s.block<TextBlock>(0).size)
        repeat(40) { s = reduce(s, EditEvent.StepTextSize(0, -1)) }
        assertEquals("字号不低于下限", MIN_TEXT_SIZE, s.block<TextBlock>(0).size)
    }

    @Test
    fun bold_togglesEveryTime() {
        var s = todo()
        assertTrue(s.block<TextBlock>(0).bold)
        s = apply(s, EditEvent.SetTextBold(0, false)); assertFalse(s.block<TextBlock>(0).bold)
        s = apply(s, EditEvent.SetTextBold(0, true)); assertTrue(s.block<TextBlock>(0).bold)
    }

    @Test
    fun align_changesEveryTime() {
        var s = todo()
        for (a in listOf(Align.CENTER, Align.RIGHT, Align.LEFT)) {
            s = apply(s, EditEvent.SetTextAlign(0, a))
            assertEquals(a, s.block<TextBlock>(0).align)
        }
    }

    @Test
    fun applyTextStyle_setsSizeBoldAlignTogether() {
        val s = apply(todo(), EditEvent.ApplyTextStyle(0, 26, true, Align.CENTER))
        val b = s.block<TextBlock>(0)
        assertEquals(TextBlock("本周待办", 26, true, Align.CENTER), b)
    }

    // ---------- 3. 清单 ----------

    @Test
    fun toggleItem_switchesDoneBackAndForth() {
        var s = todo()
        assertFalse(s.block<ListBlock>(1).items[0].done)
        s = apply(s, EditEvent.ToggleItem(1, 0)); assertTrue("点一下变成完成", s.block<ListBlock>(1).items[0].done)
        s = apply(s, EditEvent.ToggleItem(1, 0)); assertFalse("再点一下取消完成", s.block<ListBlock>(1).items[0].done)
        assertTrue("其他项不受影响", s.block<ListBlock>(1).items[1].done)
    }

    @Test
    fun itemText_canBeChanged() {
        val s = apply(todo(), EditEvent.SetItemText(1, 0, "给打印机换纸"))
        val items = s.block<ListBlock>(1).items
        assertEquals("给打印机换纸", items[0].text)
        assertEquals(ListItem("买菜", true), items[1])
    }

    @Test
    fun addAndRemoveItem() {
        var s = todo()
        s = apply(s, EditEvent.AddItem(1))
        assertEquals(3, s.block<ListBlock>(1).items.size)
        assertEquals(ListItem("", false), s.block<ListBlock>(1).items[2])
        s = apply(s, EditEvent.RemoveItem(1, 0))
        assertEquals(listOf("买菜", ""), s.block<ListBlock>(1).items.map { it.text })
        assertSame(s, reduce(s, EditEvent.RemoveItem(1, 9)))
    }

    // ---------- 4、5. 边框卡片和二维码 ----------

    @Test
    fun box_titleAndBodyAreEditedSeparately() {
        var s = EditorState(doc(BoxBlock("标题", "内容")))
        s = apply(s, EditEvent.SetBoxTitle(0, "新标题"))
        s = apply(s, EditEvent.SetBoxBody(0, "第一行\n第二行"))
        assertEquals(BoxBlock("新标题", "第一行\n第二行", true), s.doc.blocks[0])
    }

    @Test
    fun qr_textAndSize() {
        var s = EditorState(doc(QrBlock("https://a.example", 120)))
        s = apply(s, EditEvent.SetQrText(0, "https://b.example"))
        s = apply(s, EditEvent.SetQrSize(0, 152))
        assertEquals(QrBlock("https://b.example", 152), s.doc.blocks[0])
    }

    // ---------- 6. 上移、下移、复制、删除 ----------

    @Test
    fun move_swapsWithNeighbourAndKeepsSelection() {
        val s = todo()
        val up = apply(s, EditEvent.Move(2, -1))
        assertEquals(listOf(BlockType.TEXT, BlockType.DIVIDER, BlockType.LIST, BlockType.TEXT), up.doc.blocks.map { it.type })
        assertEquals("选中项跟着移动", 1, up.sel)
        val down = apply(up, EditEvent.Move(1, +1))
        assertEquals(s.doc.blocks, down.doc.blocks)
        assertSame("已经在顶部，不能再上移", s, reduce(s, EditEvent.Move(0, -1)))
        assertSame("已经在底部，不能再下移", s, reduce(s, EditEvent.Move(3, +1)))
    }

    @Test
    fun duplicate_appendsCopyAndSelectsIt() {
        val s = apply(todo(), EditEvent.Duplicate(1))
        assertEquals(5, s.doc.blocks.size)
        assertEquals(s.doc.blocks[1], s.doc.blocks[4])
        assertEquals(4, s.sel)
    }

    @Test
    fun delete_removesBlockAndClearsSelection() {
        val s = todo().copy(sel = 1)
        val n = apply(s, EditEvent.Delete(1))
        assertEquals(listOf(BlockType.TEXT, BlockType.DIVIDER, BlockType.TEXT), n.doc.blocks.map { it.type })
        assertEquals(-1, n.sel)
    }

    // ---------- 7. 撤销、重做 ----------

    @Test
    fun undo_returnsToEveryEarlierStep_andRedoMovesForwardAgain() {
        val start = todo()
        val s1 = reduce(start, EditEvent.SetText(0, "今日待办"))
        val s2 = reduce(s1, EditEvent.StepTextSize(0, +1))
        val s3 = reduce(s2, EditEvent.SetTextBold(0, false))

        var u = reduce(s3, EditEvent.Undo)
        assertEquals(s2.doc, u.doc)
        u = reduce(u, EditEvent.Undo)
        assertEquals(s1.doc, u.doc)
        u = reduce(u, EditEvent.Undo)
        assertEquals("退回到最初", start.doc, u.doc)
        assertSame("没有更多步骤时撤销不再变化", u, reduce(u, EditEvent.Undo))

        var r = reduce(u, EditEvent.Redo)
        assertEquals(s1.doc, r.doc)
        r = reduce(r, EditEvent.Redo)
        assertEquals(s2.doc, r.doc)
        r = reduce(r, EditEvent.Redo)
        assertEquals(s3.doc, r.doc)
        assertSame(r, reduce(r, EditEvent.Redo))
    }

    @Test
    fun newEdit_afterUndo_clearsRedoHistory() {
        val s1 = reduce(todo(), EditEvent.SetText(0, "今日待办"))
        val u = reduce(s1, EditEvent.Undo)
        val n = reduce(u, EditEvent.SetText(0, "明日待办"))
        assertFalse(n.canRedo)
    }

    @Test
    fun typing_isMergedIntoOneUndoStep_butSeparatePausesAreSeparateSteps() {
        val start = todo()
        var s = reduce(start, EditEvent.SetText(0, "今"), 1000L)
        s = reduce(s, EditEvent.SetText(0, "今日"), 1300L)
        s = reduce(s, EditEvent.SetText(0, "今日待"), 1700L)
        assertEquals("连续输入只占一步撤销", 1, s.past.size)
        assertEquals("今日待", s.block<TextBlock>(0).text)

        // 停顿超过合并时间后再输入，是另一步
        s = reduce(s, EditEvent.SetText(0, "今日待办"), 1700L + TYPE_MERGE_MS + 1)
        assertEquals(2, s.past.size)

        // 中间做了别的操作，之后的输入也是另一步
        s = reduce(s, EditEvent.SetTextAlign(0, Align.CENTER), 1800L)
        s = reduce(s, EditEvent.SetText(0, "今日待办！"), 1900L)
        assertEquals(4, s.past.size)
        assertEquals("样式修改仍然保留", Align.CENTER, s.block<TextBlock>(0).align)

        val u = reduce(s, EditEvent.Undo)
        assertEquals("今日待办", u.block<TextBlock>(0).text)
    }

    @Test
    fun styleChange_isNotMergedWithTyping() {
        var s = reduce(todo(), EditEvent.SetText(0, "今日待办"), 1000L)
        s = reduce(s, EditEvent.StepTextSize(0, +1), 1100L)
        assertEquals(2, s.past.size)
    }

    @Test
    fun undo_restoresContentOfEveryKind() {
        val start = todo()
        var s = reduce(start, EditEvent.ToggleItem(1, 0))
        s = reduce(s, EditEvent.Delete(0))
        s = reduce(s, EditEvent.Insert(SpacerBlock(16)))
        s = reduce(s, EditEvent.ReplaceAll(emptyList()))
        assertTrue(s.doc.blocks.isEmpty())
        assertEquals(-1, s.sel)
        s = reduce(s, EditEvent.Undo)
        assertEquals(4, s.doc.blocks.size)
        s = reduce(s, EditEvent.Undo)
        assertEquals(3, s.doc.blocks.size)
        s = reduce(s, EditEvent.Undo)
        assertEquals(start.doc.blocks.size, s.doc.blocks.size)
        s = reduce(s, EditEvent.Undo)
        assertEquals(start.doc, s.doc)
    }

    // ---------- 8. 选择与添加 ----------

    @Test
    fun select_andDeselect() {
        val s = todo()
        assertEquals("进入编辑器时选中第一块", 0, s.sel)
        assertEquals(2, reduce(s, EditEvent.Select(2)).sel)
        assertEquals(-1, reduce(s, EditEvent.Select(-1)).sel)
        assertEquals("越界的序号按不选中处理", -1, reduce(s, EditEvent.Select(99)).sel)
        assertNull(reduce(s, EditEvent.Select(-1)).selected)
    }

    @Test
    fun insert_appendsAndSelects_andEmptyDocStartsUnselected() {
        val empty = EditorState(doc())
        assertEquals(-1, empty.sel)
        val s = apply(empty, EditEvent.Insert(TextBlock()))
        assertEquals(1, s.doc.blocks.size)
        assertEquals(0, s.sel)
        assertEquals(TextBlock(), s.selected)
        assertTrue("刚添加的块标记为 inserted", s.inserted)
        assertFalse("之后换成别的块，标记清除", reduce(s, EditEvent.Select(-1)).inserted)
        assertFalse(reduce(s, EditEvent.SetText(0, "x")).inserted)
    }

    // ---------- 其余内容类型 ----------

    @Test
    fun dividerSpacerAndImage_settings() {
        var s = EditorState(doc(DividerBlock(), SpacerBlock(24), ImageBlock(null, 100, Align.CENTER, true)))
        s = apply(s, EditEvent.SetDividerStyle(0, DividerStyle.DASHED))
        s = apply(s, EditEvent.StepSpacer(1, +16))
        s = apply(s, EditEvent.StepSpacer(1, +1000))
        s = apply(s, EditEvent.SetImageWidth(2, 60))
        s = apply(s, EditEvent.SetImageDither(2, false))
        assertEquals(DividerBlock(DividerStyle.DASHED), s.doc.blocks[0])
        assertEquals("留白不超出上限", MAX_SPACER_ROWS, (s.doc.blocks[1] as SpacerBlock).rows)
        assertEquals(ImageBlock(null, 60, Align.CENTER, false), s.doc.blocks[2])
    }

    // ---------- 9. 边框卡片、清单的标题和内容分别改样式 ----------

    @Test
    fun box_titleAndBodyHaveSeparateStyles() {
        var s = EditorState(doc(BoxBlock("给家人的留言", "饭在锅里")))
        s = apply(s, EditEvent.StepTextSize(0, +2, Part.TITLE))
        s = apply(s, EditEvent.SetTextAlign(0, Align.CENTER, Part.TITLE))
        s = apply(s, EditEvent.SetTextBold(0, false, Part.TITLE))
        val b = s.block<BoxBlock>(0)
        assertEquals(TextStyleSpec(18, false, Align.CENTER), b.titleStyle)
        assertEquals("改标题样式不影响内容样式", TextStyleSpec(PaperangDoc.BODY_PT, false), b.bodyStyle)
        assertEquals("文字不变", "给家人的留言", b.title)

        s = apply(s, EditEvent.ApplyTextStyle(0, 9, false, Align.RIGHT, Part.MAIN))
        val b2 = s.block<BoxBlock>(0)
        assertEquals(TextStyleSpec(9, false, Align.RIGHT), b2.bodyStyle)
        assertEquals("改内容样式不影响标题样式", TextStyleSpec(18, false, Align.CENTER), b2.titleStyle)
    }

    @Test
    fun list_titleAndItemsHaveSeparateStyles() {
        var s = todo()
        s = apply(s, EditEvent.StepTextSize(1, +1, Part.MAIN))
        assertEquals(TextStyleSpec(PaperangDoc.BODY_PT + 1, false), s.block<ListBlock>(1).itemStyle)
        assertEquals(TextStyleSpec(PaperangDoc.HEADING_PT, true), s.block<ListBlock>(1).titleStyle)
        s = apply(s, EditEvent.SetTextBold(1, false, Part.TITLE))
        s = apply(s, EditEvent.SetTextAlign(1, Align.CENTER, Part.TITLE))
        assertEquals(TextStyleSpec(PaperangDoc.HEADING_PT, false, Align.CENTER), s.block<ListBlock>(1).titleStyle)
        assertEquals("清单的条目内容不受影响", listOf("给面包机换纸", "买菜"), s.block<ListBlock>(1).items.map { it.text })
    }

    @Test
    fun styleOnWrongPartOrBlockType_changesNothing() {
        val s = todo()
        assertSame("纯文字块没有「标题」这一部分", s, reduce(s, EditEvent.StepTextSize(0, +1, Part.TITLE)))
        assertSame("分割线没有文字", s, reduce(s, EditEvent.SetTextBold(2, true)))
        assertSame("图片没有文字", s, reduce(s, EditEvent.SetTextAlign(2, Align.CENTER, Part.TITLE)))
        val sel = s.copy(sel = 1)
        assertSame("已经是这个样式时不产生修改", sel, reduce(sel, EditEvent.SetTextBold(1, true, Part.TITLE)))
    }

    @Test
    fun styleChange_onBoxAndList_canBeUndone() {
        val start = EditorState(doc(BoxBlock("标题", "内容"), ListBlock("", listOf(ListItem("一件事")))))
        val s = reduce(start, EditEvent.StepTextSize(0, +3, Part.TITLE))
        val n = reduce(s, EditEvent.StepTextSize(1, -3, Part.MAIN))
        val u1 = reduce(n, EditEvent.Undo)
        assertEquals("撤销一步：清单条目的字号退回", s.doc, u1.doc)
        val u2 = reduce(u1, EditEvent.Undo)
        assertEquals("再撤销一步：回到最初", start.doc, u2.doc)
        assertEquals("重做一步", s.doc, reduce(u2, EditEvent.Redo).doc)
        assertEquals("再重做一步", n.doc, reduce(reduce(u2, EditEvent.Redo), EditEvent.Redo).doc)
    }

    @Test
    fun describeStyles_listsEachPartSeparately() {
        val s = reduce(todo(), EditEvent.StepTextSize(1, +2, Part.MAIN))
        val text = describeStyles(s.block<ListBlock>(1))
        assertTrue("条目的字号变成 16", text.contains("条目：常规 LEFT 字号 16"))
        assertTrue("标题的字号仍是 16，并且加粗", text.contains("标题：加粗 LEFT 字号 16"))
        assertEquals("未选中", describeStyles(null))
    }

    @Test
    fun history_isCapped() {
        var s = todo()
        repeat(100) { s = reduce(s, EditEvent.StepTextSize(3, if (it % 2 == 0) +1 else -1)) }
        assertEquals(MAX_HISTORY, s.past.size)
    }
}
