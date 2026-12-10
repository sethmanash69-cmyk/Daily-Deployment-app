package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

@Keep
@IgnoreExtraProperties
data class DeploymentEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val date: String = "",
    val name: String = "",
    val duty: String = "",
    val location: String = "",
    val shift: String = "",
    val notes: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class DeploymentDraft(
    val date: String,
    val name: String,
    val duty: String,
    val location: String,
    val shift: String,
    val notes: String? = null
) {
    fun normalized(): DeploymentDraft = copy(
        date = date.trim(),
        name = name.trim(),
        duty = duty.trim(),
        location = location.trim(),
        shift = shift.trim(),
        notes = notes?.trim()?.takeIf { it.isNotEmpty() }
    )

    fun validationError(): String? {
        val clean = normalized()
        if (!DeploymentDateUtils.isValidIsoDate(clean.date)) {
            return "Date must be in YYYY-MM-DD format"
        }
        if (clean.name.isEmpty() || clean.name.length > 100) {
            return "Name must be 1–100 characters"
        }
        if (clean.duty.isEmpty() || clean.duty.length > 120) {
            return "Duty must be 1–120 characters"
        }
        if (clean.location.isEmpty() || clean.location.length > 120) {
            return "Location must be 1–120 characters"
        }
        if (clean.shift.isEmpty() || clean.shift.length > 60) {
            return "Shift must be 1–60 characters"
        }
        if ((clean.notes?.length ?: 0) > 300) {
            return "Notes must be 300 characters or fewer"
        }
        return null
    }
}

data class UploadSummary(
    val uploadedCount: Int,
    val replacedCount: Int,
    val affectedDates: List<String>
)

data class BulkParseResult(
    val rows: List<DeploymentDraft>,
    val skippedLines: List<String>,
    val affectedDates: List<String>
)

data class DateRosterSummary(
    val date: String,
    val totalCount: Int,
    val shiftCounts: Map<String, Int>,
    val uniqueLocationsCount: Int
)

object DeploymentDateUtils {
    private val ISO_REGEX = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")

    fun todayIso(): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        formatter.timeZone = TimeZone.getDefault()
        return formatter.format(Calendar.getInstance().time)
    }

    fun isValidIsoDate(value: String): Boolean {
        if (!ISO_REGEX.matches(value)) return false
        return try {
            val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                isLenient = false
            }
            formatter.parse(value) != null
        } catch (_: Exception) {
            false
        }
    }

    fun shiftDays(isoDate: String, deltaDays: Int): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            isLenient = false
            timeZone = TimeZone.getDefault()
        }
        val parsed = try {
            formatter.parse(isoDate)
        } catch (_: Exception) {
            null
        } ?: Calendar.getInstance().time

        val cal = Calendar.getInstance().apply {
            time = parsed
            add(Calendar.DAY_OF_MONTH, deltaDays)
        }
        return formatter.format(cal.time)
    }

    fun formatMillisToIsoUtc(millis: Long): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return formatter.format(java.util.Date(millis))
    }

    fun parseIsoToUtcMillis(isoDate: String): Long? {
        if (!isValidIsoDate(isoDate)) return null
        return try {
            val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                isLenient = false
                timeZone = TimeZone.getTimeZone("UTC")
            }
            formatter.parse(isoDate)?.time
        } catch (_: Exception) {
            null
        }
    }

    fun formatPrettyDate(isoDate: String): String {
        return try {
            val input = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
            val parsed = input.parse(isoDate) ?: return isoDate
            val output = SimpleDateFormat("EEE, dd MMM yyyy", Locale.getDefault())
            output.format(parsed)
        } catch (_: Exception) {
            isoDate
        }
    }

    fun tryNormalizeDate(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (isValidIsoDate(trimmed)) return trimmed

        val candidatePatterns = listOf(
            "yyyy/MM/dd",
            "dd-MM-yyyy",
            "dd/MM/yyyy",
            "d/M/yyyy",
            "d-M-yyyy",
            "MM/dd/yyyy"
        )
        for (pattern in candidatePatterns) {
            try {
                val parser = SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
                val date = parser.parse(trimmed)
                if (date != null) {
                    val out = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                    val formatted = out.format(date)
                    if (isValidIsoDate(formatted)) return formatted
                }
            } catch (_: Exception) {
                // Try next pattern
            }
        }
        return null
    }
}

object RosterCsvParser {

    fun parse(rawInput: String): BulkParseResult {
        if (rawInput.isBlank()) {
            return BulkParseResult(emptyList(), emptyList(), emptyList())
        }

        val rows = mutableListOf<DeploymentDraft>()
        val skipped = mutableListOf<String>()
        val lines = rawInput.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()

        lines.forEachIndexed { index, line ->
            val fields = splitLine(line)
            if (index == 0 && isHeaderRow(fields)) {
                return@forEachIndexed
            }
            if (fields.size < 5) {
                skipped.add("Line ${index + 1}: Needs 5 columns (Date, Name, Duty, Location, Shift)")
                return@forEachIndexed
            }

            val normalizedDate = DeploymentDateUtils.tryNormalizeDate(fields[0])
            if (normalizedDate == null) {
                skipped.add("Line ${index + 1}: Invalid date \"${fields[0]}\" (use YYYY-MM-DD)")
                return@forEachIndexed
            }

            val draft = DeploymentDraft(
                date = normalizedDate,
                name = fields[1],
                duty = fields[2],
                location = fields[3],
                shift = fields[4],
                notes = fields.getOrNull(5)
            ).normalized()

            val validationError = draft.validationError()
            if (validationError != null) {
                skipped.add("Line ${index + 1}: $validationError")
            } else {
                rows.add(draft)
            }
        }

        val affectedDates = rows.map { it.date }.distinct().sorted()
        return BulkParseResult(
            rows = rows,
            skippedLines = skipped,
            affectedDates = affectedDates
        )
    }

    fun formatShareText(date: String, entries: List<DeploymentEntry>): String {
        val sb = StringBuilder()
        sb.appendLine("Daily Duty Deployment — ${DeploymentDateUtils.formatPrettyDate(date)} ($date)")
        sb.appendLine("Total Deployed: ${entries.size}")
        sb.appendLine()
        entries.groupBy { it.shift.ifBlank { "General" } }.forEach { (shift, shiftEntries) ->
            sb.appendLine("[$shift — ${shiftEntries.size}]")
            shiftEntries.forEachIndexed { idx, entry ->
                sb.append("${idx + 1}. ${entry.name} • ${entry.duty} @ ${entry.location}")
                if (!entry.notes.isNullOrBlank()) {
                    sb.append(" (${entry.notes})")
                }
                sb.appendLine()
            }
            sb.appendLine()
        }
        return sb.toString().trim()
    }

    fun sampleTemplate(todayIso: String): String {
        return buildString {
            appendLine("Date, Name, Duty, Location, Shift")
            appendLine("$todayIso, Rajesh Kumar, Main Gate Check, Gate 1, Morning")
            appendLine("$todayIso, Priya Sharma, Control Desk, Block A Lobby, Morning")
            appendLine("$todayIso, Amit Verma, Patrol Round, East Perimeter, Evening")
            append("$todayIso, Sunita Devi, Night Watch, North Tower, Night")
        }
    }

    private fun isHeaderRow(fields: List<String>): Boolean {
        if (fields.size < 4) return false
        val first = fields[0].lowercase(Locale.US)
        val second = fields[1].lowercase(Locale.US)
        return (first.contains("date") || first.contains("tarikh")) &&
            (second.contains("name") || second.contains("staff") || second.contains("personnel"))
    }

    private fun splitLine(line: String): List<String> {
        // Detect tab-separated paste from Google Sheets / Excel
        if (line.contains('\t')) {
            return line.split('\t').map { it.trim().trim('"') }
        }
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                c == ',' && !inQuotes -> {
                    result.add(current.toString().trim())
                    current.clear()
                }
                else -> current.append(c)
            }
            i++
        }
        result.add(current.toString().trim())
        return result
    }
}
