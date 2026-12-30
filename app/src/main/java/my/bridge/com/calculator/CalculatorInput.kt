package my.bridge.com.calculator

/**
 * 计算器按键输入处理（纯函数，便于单测与界面解耦）。
 *
 * 负责 AC/退格/数字/小数点/括号/四则运算符/等号的输入约束、实时预览与错误回显；
 * 按等号后的继续计算规则：按数字或左括号开始新算式，按运算符沿用当前结果继续算，
 * 按右括号忽略，再次按等号不重复入账。
 */
object CalculatorInput {

    /** 算式最大字符数，防止异常超长输入。 */
    private const val MAX_EXPRESSION_LENGTH = 60

    /** 四则运算符集合。 */
    private val OPERATORS = setOf("+", "−", "×", "÷")

    // 判断是否运算符
    /**
     * 判断按键是否为四则运算符。
     *
     * @param key 按键文本
     * @return 是运算符返回 true
     */
    fun isOperator(key: String): Boolean = key in OPERATORS

    // 处理一次按键输入
    /**
     * 处理一次计算器按键，返回新的输入状态。
     *
     * @param state 当前输入状态
     * @param key 按键文本（AC/⌫/数字/./括号/运算符/=）
     * @return 更新后的输入状态
     */
    fun press(state: CalcInputState, key: String): CalcInputState {
        return when {
            key == "AC" -> CalcInputState()
            key == "⌫" -> pressBackspace(state)
            key == "=" -> pressEquals(state)
            key in OPERATORS -> pressOperator(state, key)
            key == "." -> pressDot(state, key)
            key == "(" -> pressLeftParen(state)
            key == ")" -> pressRightParen(state)
            key.length == 1 && key[0].isDigit() -> pressDigit(state, key)
            else -> state
        }
    }

    // 从历史记录取用结果
    /**
     * 把历史记录中的结果填回输入区，便于继续计算。
     *
     * @param value 历史结果文本
     * @return 取用后的输入状态（处于刚计算完成态，可直接按运算符继续）
     */
    fun reuseResult(value: String): CalcInputState {
        return CalcInputState(
            expression = value,
            resultText = value,
            justEvaluated = true,
            error = "",
        )
    }

    // 处理数字键
    /**
     * 处理数字输入：刚按完等号时开始新算式；避免前导零；限制最大长度。
     *
     * @param state 当前输入状态
     * @param digit 数字字符
     * @return 更新后的输入状态
     */
    private fun pressDigit(state: CalcInputState, digit: String): CalcInputState {
        if (state.justEvaluated) {
            return CalcInputState(
                expression = digit,
                resultText = if (digit == "0") "0" else digit,
                justEvaluated = false,
                error = "",
            )
        }
        val expr = state.expression
        if (expr.length >= MAX_EXPRESSION_LENGTH) return state
        val segment = currentNumberSegment(expr)
        val newExpr = when {
            segment == "0" && digit == "0" -> expr
            segment == "0" && digit != "0" -> expr.dropLast(1) + digit
            else -> expr + digit
        }
        return refreshPreview(newExpr, plainResult(newExpr), state)
    }

    // 处理小数点键
    /**
     * 处理小数点输入：当前数字段已有小数点时忽略；空位/运算符/左括号后自动补 0。
     *
     * @param state 当前输入状态
     * @param key 小数点字符
     * @return 更新后的输入状态
     */
    private fun pressDot(state: CalcInputState, key: String): CalcInputState {
        if (state.justEvaluated) {
            return CalcInputState(expression = "0.", resultText = "0", justEvaluated = false, error = "")
        }
        val expr = state.expression
        if (expr.length >= MAX_EXPRESSION_LENGTH) return state
        val segment = currentNumberSegment(expr)
        if (segment.contains('.')) return state
        val last = expr.lastOrNull()
        val newExpr = when {
            expr.isEmpty() || last == '(' || (last != null && last.toString() in OPERATORS) -> expr + "0."
            last == ')' -> expr + "×0."
            else -> expr + key
        }
        return refreshPreview(newExpr, plainResult(newExpr), state)
    }

    // 处理左括号键
    /**
     * 处理左括号输入：刚按完等号时开始新算式；数字或右括号后直接追加（按隐式乘法计算）。
     *
     * @param state 当前输入状态
     * @return 更新后的输入状态
     */
    private fun pressLeftParen(state: CalcInputState): CalcInputState {
        if (state.justEvaluated) {
            return CalcInputState(expression = "(", resultText = "0", justEvaluated = false, error = "")
        }
        val expr = state.expression
        if (expr.length >= MAX_EXPRESSION_LENGTH) return state
        val newExpr = expr + "("
        return refreshPreview(newExpr, plainResult(newExpr), state)
    }

    // 处理右括号键
    /**
     * 处理右括号输入：仅在存在未闭合左括号且前一位不是运算符/左括号时允许输入。
     *
     * @param state 当前输入状态
     * @return 更新后的输入状态
     */
    private fun pressRightParen(state: CalcInputState): CalcInputState {
        if (state.justEvaluated) return state
        val expr = state.expression
        if (expr.length >= MAX_EXPRESSION_LENGTH) return state
        if (openParenCount(expr) <= closeParenCount(expr)) return state
        val last = expr.lastOrNull()
        if (last == null || last == '(' || last.toString() in OPERATORS) return state
        val newExpr = expr + ")"
        return refreshPreview(newExpr, plainResult(newExpr), state)
    }

    // 处理四则运算符
    /**
     * 处理运算符输入：连按运算符替换为后者；乘除后按减号保留为一元负号；
     * 刚按完等号时沿用当前结果继续计算。
     *
     * @param state 当前输入状态
     * @param op 运算符（+ − × ÷）
     * @return 更新后的输入状态
     */
    private fun pressOperator(state: CalcInputState, op: String): CalcInputState {
        if (state.justEvaluated) {
            val base = state.resultText.ifEmpty { "0" }
            return CalcInputState(
                expression = base + op,
                resultText = state.resultText,
                justEvaluated = false,
                error = "",
            )
        }
        val expr = state.expression
        if (expr.length >= MAX_EXPRESSION_LENGTH) return state
        if (expr.isEmpty()) {
            // 空算式仅允许一元负号开头
            if (op == "−") {
                return CalcInputState(expression = "−", resultText = "0", justEvaluated = false, error = "")
            }
            return state
        }
        val last = expr.last()
        val newExpr = if (last.toString() in OPERATORS) {
            when {
                // 乘除后按减号视为一元负号（如 5×−3）
                op == "−" && (last == '×' || last == '÷') -> expr + "−"
                // 单独的一元负号开头不允许被其他运算符覆盖
                expr.length == 1 && last == '−' -> return state
                else -> expr.dropLast(1) + op
            }
        } else {
            expr + op
        }
        return refreshPreview(newExpr, state.resultText, state)
    }

    // 处理退格键
    /**
     * 处理退格删除：删除算式最后一个字符并重新预览；刚出结果时退格视为编辑原算式。
     *
     * @param state 当前输入状态
     * @return 更新后的输入状态
     */
    private fun pressBackspace(state: CalcInputState): CalcInputState {
        val expr = state.expression
        if (expr.isEmpty()) {
            return CalcInputState()
        }
        val newExpr = expr.dropLast(1)
        return refreshPreview(newExpr, "0", state).copy(justEvaluated = false, error = "")
    }

    // 处理等号键
    /**
     * 处理等号：求值成功则显示最终结果并进入刚计算完成态；失败则显示中文错误提示。
     *
     * @param state 当前输入状态
     * @return 更新后的输入状态
     */
    private fun pressEquals(state: CalcInputState): CalcInputState {
        if (state.justEvaluated) return state
        val expr = state.expression
        if (expr.isEmpty()) {
            return state.copy(error = "请输入算式", resultText = "")
        }
        return when (val eval = CalculatorEngine.evaluate(expr)) {
            is CalcEval.Ok -> state.copy(
                resultText = CalculatorEngine.format(eval.value),
                justEvaluated = true,
                error = "",
            )
            is CalcEval.Error -> state.copy(
                resultText = "",
                justEvaluated = false,
                error = eval.message,
            )
        }
    }

    // 刷新实时预览结果
    /**
     * 算式变化后刷新预览结果：可求值则显示格式化预览，否则沿用兜底文本。
     *
     * @param expression 新算式
     * @param fallback 无法求值时显示的兜底结果
     * @param previous 变化前状态（用于保留正常结果）
     * @return 更新后的输入状态
     */
    private fun refreshPreview(
        expression: String,
        fallback: String,
        previous: CalcInputState,
    ): CalcInputState {
        if (expression.isEmpty()) {
            return CalcInputState()
        }
        val preview = when (val eval = CalculatorEngine.evaluate(expression)) {
            is CalcEval.Ok -> CalculatorEngine.format(eval.value)
            is CalcEval.Error -> fallback.ifEmpty { previous.resultText }.ifEmpty { "0" }
        }
        return CalcInputState(
            expression = expression,
            resultText = preview,
            justEvaluated = false,
            error = "",
        )
    }

    // 计算新算式兜底结果
    /**
     * 计算精确值时无错误则取格式化值，否则返回空串。
     *
     * @param expression 算式
     * @return 格式化结果或空串
     */
    private fun plainResult(expression: String): String {
        return when (val eval = CalculatorEngine.evaluate(expression)) {
            is CalcEval.Ok -> CalculatorEngine.format(eval.value)
            is CalcEval.Error -> ""
        }
    }

    // 取当前数字段
    /**
     * 获取算式末尾正在输入的数字段（最后一个左括号或运算符之后的部分）。
     *
     * @param expression 当前算式
     * @return 末尾数字段文本
     */
    private fun currentNumberSegment(expression: String): String {
        var index = expression.length - 1
        while (index >= 0) {
            val c = expression[index]
            if (c.isDigit() || c == '.') {
                index--
            } else {
                break
            }
        }
        return expression.substring(index + 1)
    }

    // 统计未闭合左括号数量
    /**
     * 统计算式中的左括号数量。
     *
     * @param expression 当前算式
     * @return 左括号个数
     */
    private fun openParenCount(expression: String): Int = expression.count { it == '(' }

    // 统计右括号数量
    /**
     * 统计算式中的右括号数量。
     *
     * @param expression 当前算式
     * @return 右括号个数
     */
    private fun closeParenCount(expression: String): Int = expression.count { it == ')' }
}
