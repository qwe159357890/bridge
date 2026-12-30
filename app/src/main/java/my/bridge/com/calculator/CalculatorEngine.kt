package my.bridge.com.calculator

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * 表达式求值结果（成功值或带中文提示的错误）。
 */
sealed class CalcEval {
    /** 计算成功，携带精确十进制结果。 */
    data class Ok(val value: BigDecimal) : CalcEval()

    /** 计算失败，携带面向用户的中文错误提示。 */
    data class Error(val message: String) : CalcEval()
}

/** 求值中间精度（34 位有效数字）。 */
private val CALC_MATH_CONTEXT = MathContext(34, RoundingMode.HALF_UP)

/**
 * 简易计算器表达式求值引擎。
 *
 * 支持四则运算、小数列、括号、一元负号与隐式乘法（如 `2(3+4)`、`(1+2)3`），
 * 运算优先级按先乘除后加减、括号最优先；全部使用 [BigDecimal] 精确十进制，
 * 避免二进制浮点误差；除零、括号不匹配、数字格式错误等均返回中文错误提示。
 */
object CalculatorEngine {

    /** 最终展示最多保留的小数位数。 */
    private const val DISPLAY_DECIMALS = 12

    /** 超过该绝对值时改用科学计数法展示。 */
    private val SCIENTIFIC_UPPER = BigDecimal("1E15")

    /** 小于该非零绝对值时改用科学计数法展示。 */
    private val SCIENTIFIC_LOWER = BigDecimal("1E-9")

    // 求值表达式
    /**
     * 对输入算式进行求值。
     *
     * @param expression 算式文本，支持 `+ - × ÷ * / ( ) .` 与一元负号 `−`
     * @return 成功返回精确结果，失败返回中文错误提示
     */
    fun evaluate(expression: String): CalcEval {
        val text = expression.trim()
        if (text.isEmpty()) return CalcEval.Error("请输入算式")
        return try {
            val value = ExpressionParser(text).parse()
            CalcEval.Ok(value)
        } catch (e: CalcExpressionException) {
            CalcEval.Error(e.message ?: "算式有误")
        } catch (e: Exception) {
            CalcEval.Error("算式有误")
        }
    }

    // 格式化结果文本
    /**
     * 把精确结果格式化为界面展示文本。
     *
     * 去掉多余末尾 0，最多保留 12 位小数；绝对值过大或过小时改用科学计数法。
     *
     * @param value 精确十进制结果
     * @return 格式化后的结果字符串
     */
    fun format(value: BigDecimal): String {
        if (value.compareTo(BigDecimal.ZERO) == 0) return "0"
        val abs = value.abs()
        if (abs >= SCIENTIFIC_UPPER || abs < SCIENTIFIC_LOWER) {
            return value.round(MathContext(12, RoundingMode.HALF_UP))
                .stripTrailingZeros()
                .toString()
                .replace("E+", "E")
        }
        return value.setScale(DISPLAY_DECIMALS, RoundingMode.HALF_UP)
            .stripTrailingZeros()
            .toPlainString()
    }
}

/** 内部算式错误（由解析器抛出，携带中文提示）。 */
private class CalcExpressionException(message: String) : Exception(message)

/**
 * 递归下降表达式解析器。
 *
 * 文法：expression = term (('+' | '−') term)*；term = unary (('×' | '÷') unary | 隐式乘法)*；
 * unary = ('−' | '-') unary | primary；primary = number | '(' expression ')'。
 *
 * @param text 去空白后的待解析算式
 */
private class ExpressionParser(private val text: String) {

    /** 当前扫描位置。 */
    private var pos = 0

    // 解析完整表达式入口
    /**
     * 解析整个算式并要求消费完所有字符。
     *
     * @return 精确计算结果
     */
    fun parse(): BigDecimal {
        skipSpaces()
        if (pos >= text.length) throw CalcExpressionException("请输入算式")
        val value = parseExpression()
        skipSpaces()
        if (pos < text.length) {
            val c = text[pos]
            if (c == ')') throw CalcExpressionException("括号不匹配")
            throw CalcExpressionException("算式有误：$c")
        }
        return value
    }

    // 解析加减表达式
    /**
     * 解析加减层级（最低优先级）。
     *
     * @return 加减结果
     */
    private fun parseExpression(): BigDecimal {
        var value = parseTerm()
        while (true) {
            skipSpaces()
            if (pos >= text.length) break
            val c = text[pos]
            when {
                c == '+' -> {
                    pos++
                    value = value.add(parseTerm(), CALC_MATH_CONTEXT)
                }
                c == '-' || c == '−' -> {
                    pos++
                    value = value.subtract(parseTerm(), CALC_MATH_CONTEXT)
                }
                else -> break
            }
        }
        return value
    }

    // 解析乘除表达式
    /**
     * 解析乘除层级与隐式乘法（如 `2(3+4)`、`(1+2)3`）。
     *
     * @return 乘除结果
     */
    private fun parseTerm(): BigDecimal {
        var value = parseUnary()
        while (true) {
            skipSpaces()
            if (pos >= text.length) break
            val c = text[pos]
            when {
                c == '×' || c == '*' -> {
                    pos++
                    value = value.multiply(parseUnary(), CALC_MATH_CONTEXT)
                }
                c == '÷' || c == '/' -> {
                    pos++
                    val divisor = parseUnary()
                    if (divisor.compareTo(BigDecimal.ZERO) == 0) {
                        throw CalcExpressionException("除数不能为 0")
                    }
                    value = value.divide(divisor, CALC_MATH_CONTEXT)
                }
                c == '(' || c.isDigit() || c == '.' -> {
                    // 数字或左括号紧跟在已有值之后，按隐式乘法处理
                    value = value.multiply(parsePrimary(), CALC_MATH_CONTEXT)
                }
                else -> break
            }
        }
        return value
    }

    // 解析一元负号与基础因子
    /**
     * 解析一元负号（可连续）与基础因子。
     *
     * @return 带符号的基础因子值
     */
    private fun parseUnary(): BigDecimal {
        skipSpaces()
        if (pos < text.length && (text[pos] == '-' || text[pos] == '−')) {
            pos++
            return parseUnary().negate(CALC_MATH_CONTEXT)
        }
        return parsePrimary()
    }

    // 解析数字或括号表达式
    /**
     * 解析括号分组或数字字面量。
     *
     * @return 括号内结果或数字值
     */
    private fun parsePrimary(): BigDecimal {
        skipSpaces()
        if (pos >= text.length) throw CalcExpressionException("算式不完整")
        val c = text[pos]
        if (c == '(') {
            pos++
            val value = parseExpression()
            skipSpaces()
            if (pos >= text.length || text[pos] != ')') {
                throw CalcExpressionException("括号未闭合")
            }
            pos++
            return value
        }
        if (c == ')') throw CalcExpressionException("括号不匹配")
        return parseNumber()
    }

    // 解析数字字面量
    /**
     * 解析整数或小数（允许前导小数点，如 `.5`）。
     *
     * @return 数字对应的精确十进制值
     */
    private fun parseNumber(): BigDecimal {
        skipSpaces()
        val start = pos
        var dotCount = 0
        while (pos < text.length) {
            val c = text[pos]
            if (c.isDigit()) {
                pos++
            } else if (c == '.') {
                dotCount++
                pos++
            } else {
                break
            }
        }
        if (pos == start) throw CalcExpressionException("算式不完整")
        if (dotCount > 1) throw CalcExpressionException("数字格式错误")
        val token = text.substring(start, pos)
        val normalized = when {
            token == "." -> "0"
            token.startsWith(".") -> "0$token"
            token.endsWith(".") -> token.dropLast(1)
            else -> token
        }
        return try {
            BigDecimal(normalized)
        } catch (e: NumberFormatException) {
            throw CalcExpressionException("数字格式错误")
        }
    }

    // 跳过空格
    /**
     * 跳过当前位置的空白字符。
     */
    private fun skipSpaces() {
        while (pos < text.length && text[pos].isWhitespace()) pos++
    }
}
