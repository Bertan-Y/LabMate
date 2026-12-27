package com.labmate.app.editor.calc.logic

import java.util.*
import kotlin.math.*

sealed class CalcValue {
    data class Number(val value: Double) : CalcValue()
    data class Str(val value: String) : CalcValue()
    data class Bool(val value: Boolean) : CalcValue()
    data class Error(val type: ErrorType) : CalcValue()
    object Empty : CalcValue()
    data class Range(val values: List<List<CalcValue>>) : CalcValue()

    fun asString(): String = when (this) {
        is Number -> if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
        is Str -> value
        is Bool -> value.toString().uppercase()
        is Error -> type.code
        Empty -> ""
        is Range -> "#VALUE!"
    }
}

enum class ErrorType(val code: String) {
    DIV0("#DIV/0!"),
    VALUE("#VALUE!"),
    REF("#REF!"),
    NAME("#NAME?"),
    NUM("#NUM!"),
    NA("#N/A"),
    NULL("#NULL!")
}

sealed class Token {
    data class Number(val value: Double) : Token()
    data class Str(val value: String) : Token()
    data class Identifier(val name: String) : Token() // Functions or Names
    data class CellRef(val col: Int, val row: Int, val colAbs: Boolean = false, val rowAbs: Boolean = false) : Token()
    data class RangeRef(val start: CellRef, val end: CellRef) : Token()
    data class Op(val op: String) : Token()
    object LParen : Token()
    object RParen : Token()
    object Comma : Token()
    object Semicolon : Token()
    object Equals : Token()
}

class FormulaTokenizer(private val input: String) {
    private var pos = 0

    fun tokenize(): List<Token> {
        val tokens = mutableListOf<Token>()
        if (!input.startsWith("=")) return emptyList()
        pos = 1 // Skip '='

        while (pos < input.length) {
            val char = input[pos]
            when {
                char.isWhitespace() -> pos++
                char.isDigit() || char == '.' -> tokens.add(readNumber())
                char == '"' -> tokens.add(readString())
                char.isLetter() || char == '_' || char == '$' -> {
                    val id = readIdentifier()
                    tokens.add(interpretIdentifier(id))
                }
                char == '(' -> { tokens.add(Token.LParen); pos++ }
                char == ')' -> { tokens.add(Token.RParen); pos++ }
                char == ',' -> { tokens.add(Token.Comma); pos++ }
                char == ';' -> { tokens.add(Token.Semicolon); pos++ }
                "+-*/^&<>=!".contains(char) -> tokens.add(readOp())
                else -> pos++ // Ignore unknown
            }
        }
        return tokens
    }

    private fun readNumber(): Token.Number {
        val start = pos
        while (pos < input.length && (input[pos].isDigit() || input[pos] == '.')) pos++
        return Token.Number(input.substring(start, pos).toDoubleOrNull() ?: 0.0)
    }

    private fun readString(): Token.Str {
        pos++ // skip "
        val start = pos
        while (pos < input.length && input[pos] != '"') pos++
        val str = input.substring(start, pos)
        if (pos < input.length) pos++ // skip "
        return Token.Str(str)
    }

    private fun readIdentifier(): String {
        val start = pos
        while (pos < input.length && (input[pos].isLetterOrDigit() || input[pos] == '_' || input[pos] == '$' || input[pos] == ':')) pos++
        return input.substring(start, pos)
    }

    private fun interpretIdentifier(id: String): Token {
        // Check for range like A1:B2
        if (id.contains(':')) {
            val parts = id.split(':')
            if (parts.size == 2) {
                val start = parseCellRef(parts[0])
                val end = parseCellRef(parts[1])
                if (start != null && end != null) return Token.RangeRef(start, end)
            }
        }
        // Check for single cell ref
        val cellRef = parseCellRef(id)
        if (cellRef != null) return cellRef
        
        return Token.Identifier(id.uppercase())
    }

    private fun parseCellRef(s: String): Token.CellRef? {
        val match = Regex("""(\$)?([A-Z]+)(\$)?(\d+)""").matchEntire(s.uppercase()) ?: return null
        val colAbs = match.groupValues[1] == "$"
        val colStr = match.groupValues[2]
        val rowAbs = match.groupValues[3] == "$"
        val rowStr = match.groupValues[4]
        
        var col = 0
        for (c in colStr) {
            col = col * 26 + (c - 'A' + 1)
        }
        return Token.CellRef(col - 1, rowStr.toInt() - 1, colAbs, rowAbs)
    }

    private fun readOp(): Token.Op {
        val start = pos
        pos++
        if (pos < input.length) {
            val next = input[pos]
            val doubleOp = input.substring(start, pos + 1)
            if (listOf("<>", "<=", ">=").contains(doubleOp)) {
                pos++
                return Token.Op(doubleOp)
            }
        }
        return Token.Op(input.substring(start, pos))
    }
}

sealed class ASTNode {
    data class Number(val value: Double) : ASTNode()
    data class Str(val value: String) : ASTNode()
    data class Bool(val value: Boolean) : ASTNode()
    data class CellRef(val col: Int, val row: Int) : ASTNode()
    data class RangeRef(val startCol: Int, val startRow: Int, val endCol: Int, val endRow: Int) : ASTNode()
    data class FunctionCall(val name: String, val args: List<ASTNode>) : ASTNode()
    data class BinaryOp(val left: ASTNode, val op: String, val right: ASTNode) : ASTNode()
    data class UnaryOp(val op: String, val operand: ASTNode) : ASTNode()

    fun getDependencies(): List<Pair<Int, Int>> {
        val deps = mutableListOf<Pair<Int, Int>>()
        when (this) {
            is CellRef -> deps.add(col to row)
            is RangeRef -> {
                for (r in startRow..endRow) {
                    for (c in startCol..endCol) deps.add(c to r)
                }
            }
            is FunctionCall -> args.forEach { deps.addAll(it.getDependencies()) }
            is BinaryOp -> {
                deps.addAll(left.getDependencies())
                deps.addAll(right.getDependencies())
            }
            is UnaryOp -> deps.addAll(operand.getDependencies())
            else -> {}
        }
        return deps.distinct()
    }
}

class FormulaParser(private val tokens: List<Token>) {
    private var pos = 0

    fun parse(): ASTNode? {
        if (tokens.isEmpty()) return null
        return parseExpression()
    }

    private fun parseExpression(): ASTNode = parseComparison()

    private fun parseComparison(): ASTNode {
        var node = parseAddition()
        while (pos < tokens.size && tokens[pos] is Token.Op && listOf("=", "<>", "<", ">", "<=", ">=").contains((tokens[pos] as Token.Op).op)) {
            val op = (tokens[pos++] as Token.Op).op
            node = ASTNode.BinaryOp(node, op, parseAddition())
        }
        return node
    }

    private fun parseAddition(): ASTNode {
        var node = parseMultiplication()
        while (pos < tokens.size && tokens[pos] is Token.Op && (tokens[pos] as Token.Op).op in listOf("+", "-", "&")) {
            val op = (tokens[pos++] as Token.Op).op
            node = ASTNode.BinaryOp(node, op, parseMultiplication())
        }
        return node
    }

    private fun parseMultiplication(): ASTNode {
        var node = parseExponentiation()
        while (pos < tokens.size && tokens[pos] is Token.Op && (tokens[pos] as Token.Op).op in listOf("*", "/")) {
            val op = (tokens[pos++] as Token.Op).op
            node = ASTNode.BinaryOp(node, op, parseExponentiation())
        }
        return node
    }

    private fun parseExponentiation(): ASTNode {
        var node = parseUnary()
        while (pos < tokens.size && tokens[pos] is Token.Op && (tokens[pos] as Token.Op).op == "^") {
            val op = (tokens[pos++] as Token.Op).op
            node = ASTNode.BinaryOp(node, op, parseUnary())
        }
        return node
    }

    private fun parseUnary(): ASTNode {
        if (pos < tokens.size && tokens[pos] is Token.Op && (tokens[pos] as Token.Op).op in listOf("+", "-")) {
            val op = (tokens[pos++] as Token.Op).op
            return ASTNode.UnaryOp(op, parseUnary())
        }
        return parsePrimary()
    }

    private fun parsePrimary(): ASTNode {
        val token = tokens[pos++]
        return when (token) {
            is Token.Number -> ASTNode.Number(token.value)
            is Token.Str -> ASTNode.Str(token.value)
            is Token.CellRef -> ASTNode.CellRef(token.col, token.row)
            is Token.RangeRef -> ASTNode.RangeRef(token.start.col, token.start.row, token.end.col, token.end.row)
            is Token.Identifier -> {
                if (pos < tokens.size && tokens[pos] == Token.LParen) {
                    pos++ // skip (
                    val args = mutableListOf<ASTNode>()
                    if (pos < tokens.size && tokens[pos] != Token.RParen) {
                        args.add(parseExpression())
                        while (pos < tokens.size && (tokens[pos] == Token.Comma || tokens[pos] == Token.Semicolon)) {
                            pos++
                            args.add(parseExpression())
                        }
                    }
                    if (pos < tokens.size && tokens[pos] == Token.RParen) pos++
                    ASTNode.FunctionCall(token.name, args)
                } else {
                    // Named range or something? For now, treat as error or 0
                    ASTNode.Number(0.0)
                }
            }
            Token.LParen -> {
                val node = parseExpression()
                if (pos < tokens.size && tokens[pos] == Token.RParen) pos++
                node
            }
            else -> ASTNode.Number(0.0)
        }
    }
}

interface SpreadsheetDataProvider {
    fun getCellValue(col: Int, row: Int): CalcValue
    fun getRangeValues(startCol: Int, startRow: Int, endCol: Int, endRow: Int): List<List<CalcValue>>
}

class FormulaEvaluator(private val provider: SpreadsheetDataProvider) {

    fun evaluate(node: ASTNode): CalcValue {
        return when (node) {
            is ASTNode.Number -> CalcValue.Number(node.value)
            is ASTNode.Str -> CalcValue.Str(node.value)
            is ASTNode.Bool -> CalcValue.Bool(node.value)
            is ASTNode.CellRef -> provider.getCellValue(node.col, node.row)
            is ASTNode.RangeRef -> CalcValue.Range(provider.getRangeValues(node.startCol, node.startRow, node.endCol, node.endRow))
            is ASTNode.BinaryOp -> evaluateBinaryOp(node)
            is ASTNode.UnaryOp -> evaluateUnaryOp(node)
            is ASTNode.FunctionCall -> evaluateFunction(node.name, node.args)
        }
    }

    private fun evaluateBinaryOp(node: ASTNode.BinaryOp): CalcValue {
        val left = evaluate(node.left)
        val right = evaluate(node.right)

        if (node.op == "&") {
            return CalcValue.Str(left.asString() + right.asString())
        }

        if (left is CalcValue.Number && right is CalcValue.Number) {
            return when (node.op) {
                "+" -> CalcValue.Number(left.value + right.value)
                "-" -> CalcValue.Number(left.value - right.value)
                "*" -> CalcValue.Number(left.value * right.value)
                "/" -> if (right.value == 0.0) CalcValue.Error(ErrorType.DIV0) else CalcValue.Number(left.value / right.value)
                "^" -> CalcValue.Number(left.value.pow(right.value))
                "=" -> CalcValue.Bool(left.value == right.value)
                "<>" -> CalcValue.Bool(left.value != right.value)
                "<" -> CalcValue.Bool(left.value < right.value)
                ">" -> CalcValue.Bool(left.value > right.value)
                "<=" -> CalcValue.Bool(left.value <= right.value)
                ">=" -> CalcValue.Bool(left.value >= right.value)
                else -> CalcValue.Error(ErrorType.VALUE)
            }
        }
        
        if (left is CalcValue.Str && right is CalcValue.Str) {
            return when (node.op) {
                "=" -> CalcValue.Bool(left.value == right.value)
                "<>" -> CalcValue.Bool(left.value != right.value)
                else -> CalcValue.Error(ErrorType.VALUE)
            }
        }

        return CalcValue.Error(ErrorType.VALUE)
    }

    private fun evaluateUnaryOp(node: ASTNode.UnaryOp): CalcValue {
        val operand = evaluate(node.operand)
        if (operand is CalcValue.Number) {
            return if (node.op == "-") CalcValue.Number(-operand.value) else operand
        }
        return CalcValue.Error(ErrorType.VALUE)
    }

    private fun evaluateFunction(name: String, args: List<ASTNode>): CalcValue {
        return when (name) {
            "SUM" -> sum(args)
            "AVERAGE" -> average(args)
            "MIN" -> minFunc(args)
            "MAX" -> maxFunc(args)
            "COUNT" -> count(args)
            "IF" -> ifFunc(args)
            "AND" -> andFunc(args)
            "OR" -> orFunc(args)
            "NOT" -> notFunc(args)
            "ABS" -> absFunc(args)
            "SQRT" -> sqrtFunc(args)
            "ROUND" -> roundFunc(args)
            "LEN" -> lenFunc(args)
            "UPPER" -> upperFunc(args)
            "LOWER" -> lowerFunc(args)
            "CONCATENATE" -> concatenate(args)
            "TODAY" -> CalcValue.Number(System.currentTimeMillis() / (24 * 60 * 60 * 1000.0) + 25569.0) // Serial date approx
            else -> CalcValue.Error(ErrorType.NAME)
        }
    }

    private fun flattenArgs(args: List<ASTNode>): Sequence<CalcValue> = sequence {
        for (arg in args) {
            val eval = evaluate(arg)
            if (eval is CalcValue.Range) {
                eval.values.forEach { row -> yieldAll(row) }
            } else {
                yield(eval)
            }
        }
    }

    private fun sum(args: List<ASTNode>): CalcValue {
        var sum = 0.0
        flattenArgs(args).forEach { if (it is CalcValue.Number) sum += it.value }
        return CalcValue.Number(sum)
    }

    private fun average(args: List<ASTNode>): CalcValue {
        var sum = 0.0
        var count = 0
        flattenArgs(args).forEach { 
            if (it is CalcValue.Number) {
                sum += it.value
                count++
            }
        }
        return if (count == 0) CalcValue.Error(ErrorType.DIV0) else CalcValue.Number(sum / count)
    }

    private fun minFunc(args: List<ASTNode>): CalcValue {
        var minVal = Double.MAX_VALUE
        var found = false
        flattenArgs(args).forEach { 
            if (it is CalcValue.Number) {
                minVal = min(minVal, it.value)
                found = true
            }
        }
        return if (!found) CalcValue.Number(0.0) else CalcValue.Number(minVal)
    }

    private fun maxFunc(args: List<ASTNode>): CalcValue {
        var maxVal = -Double.MAX_VALUE
        var found = false
        flattenArgs(args).forEach { 
            if (it is CalcValue.Number) {
                maxVal = max(maxVal, it.value)
                found = true
            }
        }
        return if (!found) CalcValue.Number(0.0) else CalcValue.Number(maxVal)
    }

    private fun count(args: List<ASTNode>): CalcValue {
        var count = 0
        flattenArgs(args).forEach { if (it is CalcValue.Number) count++ }
        return CalcValue.Number(count.toDouble())
    }

    private fun ifFunc(args: List<ASTNode>): CalcValue {
        if (args.size < 2) return CalcValue.Error(ErrorType.VALUE)
        val condition = evaluate(args[0])
        val condBool = when (condition) {
            is CalcValue.Bool -> condition.value
            is CalcValue.Number -> condition.value != 0.0
            else -> false
        }
        return if (condBool) evaluate(args[1]) else if (args.size > 2) evaluate(args[2]) else CalcValue.Bool(false)
    }

    private fun andFunc(args: List<ASTNode>): CalcValue {
        val vals = flattenArgs(args)
        var result = true
        var hasValues = false
        for (v in vals) {
            hasValues = true
            val b = when (v) {
                is CalcValue.Bool -> v.value
                is CalcValue.Number -> v.value != 0.0
                else -> false
            }
            if (!b) { result = false; break }
        }
        if (!hasValues) return CalcValue.Error(ErrorType.VALUE)
        return CalcValue.Bool(result)
    }

    private fun orFunc(args: List<ASTNode>): CalcValue {
        val vals = flattenArgs(args)
        var result = false
        var hasValues = false
        for (v in vals) {
            hasValues = true
            val b = when (v) {
                is CalcValue.Bool -> v.value
                is CalcValue.Number -> v.value != 0.0
                else -> false
            }
            if (b) { result = true; break }
        }
        if (!hasValues) return CalcValue.Error(ErrorType.VALUE)
        return CalcValue.Bool(result)
    }

    private fun notFunc(args: List<ASTNode>): CalcValue {
        if (args.isEmpty()) return CalcValue.Error(ErrorType.VALUE)
        val v = evaluate(args[0])
        val b = when (v) {
            is CalcValue.Bool -> v.value
            is CalcValue.Number -> v.value != 0.0
            else -> false
        }
        return CalcValue.Bool(!b)
    }

    private fun absFunc(args: List<ASTNode>): CalcValue {
        if (args.isEmpty()) return CalcValue.Error(ErrorType.VALUE)
        val v = evaluate(args[0])
        return if (v is CalcValue.Number) CalcValue.Number(abs(v.value)) else CalcValue.Error(ErrorType.VALUE)
    }

    private fun sqrtFunc(args: List<ASTNode>): CalcValue {
        if (args.isEmpty()) return CalcValue.Error(ErrorType.VALUE)
        val v = evaluate(args[0])
        return if (v is CalcValue.Number) {
            if (v.value < 0) CalcValue.Error(ErrorType.NUM) else CalcValue.Number(sqrt(v.value))
        } else CalcValue.Error(ErrorType.VALUE)
    }

    private fun roundFunc(args: List<ASTNode>): CalcValue {
        if (args.size < 2) return CalcValue.Error(ErrorType.VALUE)
        val v = evaluate(args[0])
        val d = evaluate(args[1])
        if (v is CalcValue.Number && d is CalcValue.Number) {
            val factor = 10.0.pow(d.value)
            return CalcValue.Number(round(v.value * factor) / factor)
        }
        return CalcValue.Error(ErrorType.VALUE)
    }

    private fun lenFunc(args: List<ASTNode>): CalcValue {
        if (args.isEmpty()) return CalcValue.Error(ErrorType.VALUE)
        return CalcValue.Number(evaluate(args[0]).asString().length.toDouble())
    }

    private fun upperFunc(args: List<ASTNode>): CalcValue {
        if (args.isEmpty()) return CalcValue.Error(ErrorType.VALUE)
        return CalcValue.Str(evaluate(args[0]).asString().uppercase())
    }

    private fun lowerFunc(args: List<ASTNode>): CalcValue {
        if (args.isEmpty()) return CalcValue.Error(ErrorType.VALUE)
        return CalcValue.Str(evaluate(args[0]).asString().lowercase())
    }

    private fun concatenate(args: List<ASTNode>): CalcValue {
        val sb = StringBuilder()
        flattenArgs(args).forEach { sb.append(it.asString()) }
        return CalcValue.Str(sb.toString())
    }
}
