package io.github.silverbullet522.diica.download

import io.github.silverbullet522.diica.data.Collection
import io.github.silverbullet522.diica.data.Item
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** File naming rules shared with the desktop app (downloader.py). */

const val ROOT_FOLDER = "DiiCa Images"
const val BACK_FOLDER = "卡背"
const val BACK_INDEX = "backs.json"
const val BACK_PREFIX = "back-"

/** Image MIME types we save, in the order existing files are looked up. */
val IMAGE_EXTENSIONS = linkedMapOf(
    "image/png" to ".png",
    "image/jpeg" to ".jpg",
    "image/webp" to ".webp",
    "image/gif" to ".gif",
    "image/avif" to ".avif",
)

private val INVALID_CHARS = Regex("[<>:\"/\\\\|?*\\x00-\\x1f]")
private val RESERVED = Regex("^(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\\..*)?$", RegexOption.IGNORE_CASE)
// Explicit Unicode classes: Android's ICU regex rejects the (?U) flag, and Java's \s and \d
// are ASCII-only, while Python (the desktop app) treats both as Unicode.
private val WHITESPACE = Regex("[\\s\\p{Z}]+")
private val CARD_CODE = Regex("(?<![A-Za-z0-9])([A-Za-z]+)(\\p{Nd}+)(?![A-Za-z0-9])")
private val PACK_NOTE = Regex("【[^】]*】")
private val DATE_PREFIX = DateTimeFormatter.ofPattern("'['yyMMdd']'")

private fun fold(text: String) = text.lowercase(Locale.ROOT)

private fun takeCodePoints(text: String, limit: Int): String =
    if (text.codePointCount(0, text.length) <= limit) text
    else text.substring(0, text.offsetByCodePoints(0, limit))

fun safeName(value: String?, fallback: String = "未命名", limit: Int = 75): String {
    var result = INVALID_CHARS.replace(value ?: "", "_").trim().trimEnd('.', ' ')
    result = takeCodePoints(WHITESPACE.replace(result, " "), limit).trimEnd('.', ' ')
    if (result.isEmpty()) result = fallback
    if (RESERVED.matches(result)) result = "_$result"
    return result
}

/** "[250101]" for the public date in local time, as the gallery shows it. */
fun datePrefix(timestampMs: Long?): String {
    if (timestampMs == null) return ""
    return runCatching {
        Instant.ofEpochMilli(timestampMs).atZone(ZoneId.systemDefault()).format(DATE_PREFIX)
    }.getOrDefault("")
}

/** 艺人 / [公开日期]卡包名, below the save root. */
fun collectionPath(collection: Collection): List<String> =
    listOf(safeName(collection.artist), datePrefix(collection.publishedAtMs) + safeName(collection.title))

/** File name stems by card ID: the card title, with " (2)", " (3)" for repeats in pack order. */
fun cardFileNames(items: Iterable<Item>): Map<String, String> {
    val names = LinkedHashMap<String, String>()
    val seen = HashMap<String, Int>()
    for (item in items) {
        if (item.id in names) continue
        val base = safeName(item.title)
        val count = (seen[fold(base)] ?: 0) + 1
        seen[fold(base)] = count
        names[item.id] = if (count == 1) base else "$base ($count)"
    }
    return names
}

data class CardParts(val person: String, val code: String, val number: String)

/** Person, code and number of "伊達さゆり UR001【Pack】" or "【Pack】SR001"; null without a code. */
fun cardParts(title: String): CardParts? {
    val text = PACK_NOTE.replace(title, " ")
    val match = CARD_CODE.find(text) ?: return null
    val person = text.substring(0, match.range.first).trim().split(WHITESPACE).filter { it.isNotEmpty() }
        .joinToString(" ").trim(' ', '-', '_', '・')
    return CardParts(person, match.groupValues[1], match.groupValues[2])
}

/** What sets these cards apart: person and rarity code, e.g. "伊達さゆり UR" or "UR". */
fun backLabel(members: List<Item>): String {
    val parts = members.map { cardParts(it.title) }
    if (parts.all { it != null }) {
        val people = parts.map { it!!.person }.toSet()
        val codes = parts.map { it!!.code }.distinct()
        val person = if (people.size == 1) people.first() else ""
        return "$person ${codes.joinToString("・")}".trim()
    }
    val titles = members.map { it.title }.distinct()
    if (titles.size == 1) return titles.first()
    return members.mapNotNull { it.rarity?.takeIf(String::isNotEmpty) }.distinct().joinToString("・")
        .ifEmpty { "其他" }
}

/** File name stems per back design; a card's own back keeps its number when labels clash. */
fun backBases(groups: Map<String, List<Item>>): Map<String, String> {
    val labels = groups.mapValues { (_, members) -> backLabel(members) }
    val uses = labels.values.groupingBy { it }.eachCount()
    return groups.mapValues { (key, members) ->
        var label = labels.getValue(key)
        val parts = if (members.size == 1) cardParts(members[0].title) else null
        if ((uses[label] ?: 0) > 1 && parts != null) label = "${parts.person} ${parts.code}${parts.number}".trim()
        BACK_PREFIX + safeName(label)
    }
}
