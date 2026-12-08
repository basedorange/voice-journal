package app.voicejournal.checkin

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import app.voicejournal.data.CheckIn
import app.voicejournal.data.CheckInSource
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Check-ins as CSV (for a spreadsheet) or plain text (to read or print for therapy). */
object CheckInExport {
    private val zone get() = ZoneId.systemDefault()
    private val dateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")
    private val dayFmt = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy")
    private val clockFmt = DateTimeFormatter.ofPattern("h:mm a")

    private fun at(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone)

    fun csv(list: List<CheckIn>): String = buildString {
        append("date,time,feeling,core,middle,outer,body,intensity,context,source\n")
        list.sortedBy { it.createdAt }.forEach { c ->
            val t = at(c.createdAt)
            listOf(
                t.format(dateFmt), t.format(timeFmt), c.feeling, c.core.orEmpty(), c.middle.orEmpty(), c.outer.orEmpty(),
                c.body, c.intensity.toString(), c.context,
                if (c.source == CheckInSource.PROMPT) "prompted" else "manual",
            ).joinTo(this, ",") { quote(it) }
            append('\n')
        }
    }

    private fun quote(s: String) =
        if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    fun text(list: List<CheckIn>): String = buildString {
        append("Emotional check-ins\n")
        val days = list.sortedBy { it.createdAt }.groupBy { at(it.createdAt).toLocalDate() }
        days.forEach { (day, items) ->
            append('\n').append(day.format(dayFmt)).append('\n')
            items.forEach { c ->
                append("  ").append(at(c.createdAt).format(clockFmt)).append("  ").append(c.feeling)
                val parents = listOfNotNull(c.core, c.middle, c.outer).dropLast(1)
                if (parents.isNotEmpty()) append(" (").append(parents.joinToString(" > ")).append(")")
                append(" · ").append(c.intensity).append("/10")
                if (c.body.isNotBlank()) append(" · ").append(c.body)
                if (c.context.isNotBlank()) append("\n      ").append(c.context)
                append('\n')
            }
        }
    }

    /** Opens the share sheet with the export as a file (Drive, email, messages…). */
    fun share(context: Context, list: List<CheckIn>, asCsv: Boolean) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val name = "check-ins-${LocalDate.now()}.${if (asCsv) "csv" else "txt"}"
        val content = if (asCsv) csv(list) else text(list)
        val file = File(dir, name).apply { writeText(content) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType(if (asCsv) "text/csv" else "text/plain")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, "Emotional check-ins")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (!asCsv) send.putExtra(Intent.EXTRA_TEXT, content)
        context.startActivity(Intent.createChooser(send, "Export check-ins").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
