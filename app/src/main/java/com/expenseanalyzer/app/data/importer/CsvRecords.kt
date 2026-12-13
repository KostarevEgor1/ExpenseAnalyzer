package com.expenseanalyzer.app.data.importer

import java.io.PushbackReader
import java.io.Reader

internal data class CsvRecord(val line: Int, val fields: List<String>)

internal class CsvSyntax(val line: Int) : Exception()

/** Читает записи с кавычками, удвоенными кавычками и переносами внутри полей. */
internal class CsvRecords(source: Reader, private val separator: Char) {
    private val reader = PushbackReader(source.buffered())
    private var line = 1

    init {
        val first = reader.read()
        if (first != -1 && first != '\uFEFF'.code) reader.unread(first)
    }

    fun next(): CsvRecord? {
        val start = line
        val fields = mutableListOf<String>()
        val field = StringBuilder()
        var state = FieldState.START
        while (true) {
            val code = readCharacter()
            if (code == -1) {
                if (state == FieldState.QUOTED) throw CsvSyntax(start)
                if (state == FieldState.START && fields.isEmpty()) return null
                return CsvRecord(start, fields + field.toString())
            }
            val char = code.toChar()
            when {
                state == FieldState.QUOTED -> {
                    if (char == '"') state = FieldState.CLOSED else field.append(char)
                }
                char == separator -> {
                    fields.add(field.toString())
                    field.clear()
                    state = FieldState.START
                }
                char == '\n' -> return CsvRecord(start, fields + field.toString())
                char == '"' -> when (state) {
                    FieldState.START -> state = FieldState.QUOTED
                    FieldState.CLOSED -> {
                        field.append('"')
                        state = FieldState.QUOTED
                    }
                    else -> throw CsvSyntax(start)
                }
                state == FieldState.CLOSED -> throw CsvSyntax(start)
                else -> {
                    field.append(char)
                    state = FieldState.BARE
                }
            }
        }
    }

    private fun readCharacter(): Int {
        val code = reader.read()
        if (code == '\r'.code) {
            val following = reader.read()
            if (following != '\n'.code && following != -1) reader.unread(following)
        }
        if (code == '\r'.code || code == '\n'.code) {
            line++
            return '\n'.code
        }
        return code
    }

    private enum class FieldState { START, BARE, QUOTED, CLOSED }
}
