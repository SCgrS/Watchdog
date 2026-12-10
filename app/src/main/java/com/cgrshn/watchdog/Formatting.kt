package com.cgrshn.watchdog

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The check intervals to choose from, and the default. */
object Intervals {
    /** Check interval in minutes: 1 hour, 6 hours, 1 day, 2 days, 3 days, 1 week. */
    val CHECK_MINUTES = intArrayOf(60, 360, 1_440, 2_880, 4_320, 10_080)

    const val DEFAULT_MINUTES = 10_080
}

/**
 * The app's languages. Until one is chosen in the app, the phone's language is used if the app has it, otherwise English
 * ([forPhone]). Each name is written in its own language, which is how it appears in the language picker.
 */
enum class Language(val code: String, val displayName: String, val locale: Locale) {
    ENGLISH("en", "English", Locale.forLanguageTag("en-GB")),
    TURKISH("tr", "Türkçe", Locale.forLanguageTag("tr-TR")),
    ;

    companion object {
        val DEFAULT = ENGLISH

        fun fromCode(code: String?): Language = entries.firstOrNull { it.code == code } ?: DEFAULT

        /**
         * The language for a phone whose languages are [phoneLanguages] (language codes, most preferred first): The
         * first one the app has, otherwise English. The same way Android picks a language from the phone's list (the
         * owner's request, 2026-11-30: The app should open in the phone's language).
         */
        fun forPhone(phoneLanguages: List<String>): Language =
            phoneLanguages.firstNotNullOfOrNull { code -> entries.firstOrNull { it.code == code } } ?: DEFAULT
    }
}

/** Interval, date and list formats used on the screen and in notifications. */
object Format {
    /**
     * A formatter is built when it is needed and not kept: A check in the background uses [list] only, so it loads no
     * date formatting at all. Turkish spelling rules (TDK) separate hours and minutes with a dot.
     */
    private fun format(ms: Long, language: Language, zone: ZoneId, english: String, turkish: String): String =
        DateTimeFormatter.ofPattern(if (language == Language.TURKISH) turkish else english, language.locale)
            .format(Instant.ofEpochMilli(ms).atZone(zone))

    /**
     * English: "Every hour", "Every 6 hours", "Every day", "Every 3 days", "Every week".
     * Turkish: "Saatte bir", "6 saatte bir", "Günde bir", "3 günde bir", "Haftada bir".
     */
    fun interval(minutes: Int, language: Language = Language.DEFAULT): String {
        val (count, unit) = when {
            minutes >= 10_080 && minutes % 10_080 == 0 -> minutes / 10_080 to IntervalUnit.WEEK
            minutes >= 1_440 && minutes % 1_440 == 0 -> minutes / 1_440 to IntervalUnit.DAY
            minutes >= 60 && minutes % 60 == 0 -> minutes / 60 to IntervalUnit.HOUR
            else -> minutes to IntervalUnit.MINUTE
        }
        return when (language) {
            Language.ENGLISH -> if (count == 1) "Every ${unit.english}" else "Every $count ${unit.english}s"
            Language.TURKISH -> if (count == 1 && unit != IntervalUnit.MINUTE) unit.turkishSingle else "$count ${unit.turkish} bir"
        }
    }

    private enum class IntervalUnit(val english: String, val turkishSingle: String, val turkish: String) {
        MINUTE("minute", "Dakikada bir", "dakikada"),
        HOUR("hour", "Saatte bir", "saatte"),
        DAY("day", "Günde bir", "günde"),
        WEEK("week", "Haftada bir", "haftada"),
    }

    /** "Sunday, 15 November at 14:30", "15 Kasım Pazar 14.30". */
    fun date(ms: Long, language: Language = Language.DEFAULT, zone: ZoneId = ZoneId.systemDefault()): String =
        format(ms, language, zone, "EEEE, d MMMM 'at' HH:mm", "d MMMM EEEE HH.mm")

    /** "14:32", "14.32". */
    fun time(ms: Long, language: Language = Language.DEFAULT, zone: ZoneId = ZoneId.systemDefault()): String =
        format(ms, language, zone, "HH:mm", "HH.mm")

    /** "27 November 10:45", "27 Kasım 10.45": A date short enough for one line under a setting's name. */
    fun shortDate(ms: Long, language: Language = Language.DEFAULT, zone: ZoneId = ZoneId.systemDefault()): String =
        format(ms, language, zone, "d MMMM HH:mm", "d MMMM HH.mm")

    /**
     * The last check, as it reads after "Last check:": "Today 14:30", "Yesterday 09:05", "12 November 14:30" or "Bugün
     * 14.30", "Dün 09.05", "12 Kasım 14.30".
     */
    fun lastCheck(ms: Long, now: Long, language: Language = Language.DEFAULT, zone: ZoneId = ZoneId.systemDefault()): String {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val day = when (Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()) {
            today -> if (language == Language.TURKISH) "Bugün" else "Today"
            today.minusDays(1) -> if (language == Language.TURKISH) "Dün" else "Yesterday"
            else -> return shortDate(ms, language, zone)
        }
        return day + " " + time(ms, language, zone)
    }

    /** "A", "A and B", "A, B and C" or "A ve B", "A, B ve C". */
    fun list(items: List<String>, language: Language = Language.DEFAULT): String {
        val and = if (language == Language.TURKISH) " ve " else " and "
        return when (items.size) {
            0 -> ""
            1 -> items[0]
            else -> items.dropLast(1).joinToString(", ") + and + items.last()
        }
    }
}
