package dev.xkaper.tagalong.core.ndef

import kotlinx.serialization.Serializable

/** Reads CSV as RFC 4180 describes it, and also accepts semicolons or tabs between columns. */
object Csv {
    class Table(val header: List<String>, val rows: List<List<String>>)

    fun parse(text: String): Table {
        val input = text.removePrefix("\uFEFF")
        val firstLine = input.lineSequence().firstOrNull().orEmpty()
        val separator = listOf(',', ';', '\t').maxBy { s -> firstLine.count { it == s } }
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        fun endCell() { row.add(cell.toString().trim()); cell.clear() }
        fun endRow() { endCell(); if (row.any { it.isNotEmpty() }) rows.add(row); row = ArrayList() }
        while (i < input.length) {
            val c = input[i]
            when {
                quoted && c == '"' && input.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                quoted && c == '"' -> quoted = false
                quoted -> cell.append(c)
                c == '"' && cell.isBlank() -> { cell.clear(); quoted = true }
                c == separator -> endCell()
                c == '\n' -> endRow()
                c == '\r' -> Unit
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) endRow()
        val header = rows.firstOrNull() ?: return Table(emptyList(), emptyList())
        return Table(header, rows.drop(1).map { r -> List(header.size) { r.getOrElse(it) { "" } } })
    }
}

/** Sends one CSV column into one field. Columns that share a type fill the same record. */
@Serializable
data class ColumnMapping(val column: Int, val type: RecordType, val field: FieldId)

object CsvMapper {
    /** Types that make sense as one value per column. */
    val simpleTypes = listOf(RecordType.Link, RecordType.Text, RecordType.Call, RecordType.Email, RecordType.WebSearch, RecordType.Address, RecordType.CustomUri)

    fun mainField(type: RecordType): FieldId = type.fields.first { it.required }.id

    /** Guesses from the values: addresses become links, everything else text. */
    fun guess(table: Csv.Table): List<ColumnMapping> = table.header.indices.map { column ->
        val values = table.rows.map { it[column] }.filter(String::isNotEmpty)
        fun all(test: (String) -> Boolean) = values.isNotEmpty() && values.all(test)
        val type = when {
            all { it.startsWith("http://") || it.startsWith("https://") || Regex("""[\w-]+(\.[\w-]+)+(/\S*)?""").matches(it) && !it.all { c -> c.isDigit() || c == '.' } } -> RecordType.Link
            all { Regex("""[^@\s]+@[^@\s]+\.[^@\s]+""").matches(it) } -> RecordType.Email
            all { Regex("""\+[0-9 ()-]{6,}""").matches(it) } -> RecordType.Call
            else -> RecordType.Text
        }
        ColumnMapping(column, type, mainField(type))
    }

    fun drafts(row: List<String>, mappings: List<ColumnMapping>): List<Draft> =
        mappings.filter { row.getOrElse(it.column) { "" }.isNotBlank() }.map { Draft.blank(it.type).with(it.field, row[it.column]) }

    /** Row numbers, from 0, whose content cannot be written as it is. */
    fun badRows(table: Csv.Table, mappings: List<ColumnMapping>): List<Int> = table.rows.indices.filter { i ->
        val drafts = drafts(table.rows[i], mappings)
        drafts.isEmpty() || drafts.any { RecordCodec.problems(it).isNotEmpty() }
    }
}
