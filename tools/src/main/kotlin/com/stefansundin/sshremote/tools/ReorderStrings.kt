package com.stefansundin.sshremote.tools

import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.PrintStream
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.system.exitProcess

/*
 * Reorders the translated strings.xml files to match the reference (English) strings.xml,
 * and prints AI prompts for the strings that are still pending translation.
 *
 * Run from Android Studio (gutter icon next to main) or from the terminal:
 *
 *   ./gradlew -q :tools:run
 *   ./gradlew -q :tools:run --args="--dry-run --languages=de,fr"
 *   ./gradlew -q :tools:run --args="--help"
 *
 * What it does for every translated strings.xml (values-xx directories):
 *  - Resources appear in the same order as the reference.
 *  - Comments, trailing (same-line) comments and blank lines are copied from the reference.
 *  - Resources that are not in the reference are removed.
 *  - Resources missing from the translation are skipped; their comments and blank lines are
 *    carried forward to the next present resource so section headers are not lost.
 *  - Resource XML is copied verbatim.
 *
 * Languages missing the same strings are combined into one prompt (at most --max-languages per
 * prompt). Progress and prompts are written to stderr, and the prompts are also saved to
 * build/translation-prompts.md.
 */

private val out = PrintStream(FileOutputStream(FileDescriptor.out), true, "UTF-8")
private val err = PrintStream(FileOutputStream(FileDescriptor.err), true, "UTF-8")

private const val INDENT = "    "
private val RESOURCE_TAGS = setOf("string", "string-array", "plurals")

private val HELP = """
Usage: ReorderStrings [OPTIONS]

Options:
  --reference=PATH     Reference strings.xml (default: app/src/main/res/values/strings.xml)
  --res-dir=PATH       res/ directory to scan for translations (default: app/src/main/res)
  --languages=LIST     Comma separated languages to process, e.g. "de,pt-rPT" (default: all)
  --dry-run            Do not write any files
  --no-pending         Do not print the translation prompts
  --max-languages=N    Max languages per translation prompt (default: 10)
  --verbose            Also report unchanged files
  --help               Show this help
""".trimIndent()

private enum class Kind { COMMENT, RESOURCE, OTHER }

/** A top-level node inside <resources>. [gap] is the whitespace preceding it. */
private class Node(val kind: Kind, val raw: String, val name: String?, val gap: String)

private class ParsedFile(val openingTag: String, val nodes: List<Node>, val closingGap: String)

private class Entry(
    val name: String,
    val raw: String,
    val comments: List<String>,
    val blankBefore: Boolean,
    var trailingComment: String?,
) {
    val translatable: Boolean get() = !Regex("""^<[^>]*\btranslatable\s*=\s*["']false["']""").containsMatchIn(raw)
}

// ---------------------------------------------------------------------------
// Parsing
// ---------------------------------------------------------------------------

/** Returns the index just after the tag starting at [start], and whether it is self-closing. */
private fun skipTag(s: String, start: Int): Pair<Int, Boolean> {
    var i = start + 1
    var quote = '\u0000'
    while (i < s.length) {
        val c = s[i]
        if (quote != '\u0000') {
            if (c == quote) quote = '\u0000'
        } else if (c == '"' || c == '\'') {
            quote = c
        } else if (c == '>') {
            return Pair(i + 1, s[i - 1] == '/')
        }
        i++
    }
    error("Unterminated tag at offset $start")
}

private fun skipUntil(s: String, from: Int, terminator: String): Int {
    val i = s.indexOf(terminator, from)
    if (i < 0) error("Missing '$terminator' after offset $from")
    return i + terminator.length
}

private fun skipElement(s: String, start: Int): Int {
    val (tagEnd, selfClosing) = skipTag(s, start)
    if (selfClosing) return tagEnd
    var i = tagEnd
    var depth = 1
    while (depth > 0) {
        i = s.indexOf('<', i)
        if (i < 0) error("Unterminated element at offset $start")
        when {
            s.startsWith("<!--", i) -> i = skipUntil(s, i + 4, "-->")
            s.startsWith("<![CDATA[", i) -> i = skipUntil(s, i + 9, "]]>")
            s.startsWith("<?", i) -> i = skipUntil(s, i + 2, "?>")
            s.startsWith("</", i) -> {
                i = skipUntil(s, i, ">")
                depth--
            }
            else -> {
                val (end, closed) = skipTag(s, i)
                i = end
                if (!closed) depth++
            }
        }
    }
    return i
}

private fun parseFile(file: File): ParsedFile {
    // Validate well-formedness first so the scanner below can assume valid XML.
    DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)

    val s = file.readText(Charsets.UTF_8)
    var i = 0
    while (true) {
        i = s.indexOf('<', i)
        if (i < 0) error("No <resources> element found")
        i = when {
            s.startsWith("<?", i) -> skipUntil(s, i + 2, "?>")
            s.startsWith("<!--", i) -> skipUntil(s, i + 4, "-->")
            s.startsWith("<!", i) -> skipUntil(s, i + 2, ">")
            else -> break
        }
    }
    val (bodyStart, selfClosing) = skipTag(s, i)
    val openingTag = s.substring(i, bodyStart)
    if (selfClosing) return ParsedFile(openingTag, emptyList(), "")

    val nodes = mutableListOf<Node>()
    var pos = bodyStart
    while (true) {
        val next = s.indexOf('<', pos)
        if (next < 0) error("Missing </resources>")
        val gap = s.substring(pos, next)
        if (s.startsWith("</", next)) return ParsedFile(openingTag, nodes, gap)
        when {
            s.startsWith("<!--", next) -> {
                pos = skipUntil(s, next + 4, "-->")
                nodes += Node(Kind.COMMENT, s.substring(next, pos), null, gap)
            }
            s.startsWith("<?", next) -> {
                pos = skipUntil(s, next + 2, "?>")
                nodes += Node(Kind.OTHER, s.substring(next, pos), null, gap)
            }
            else -> {
                pos = skipElement(s, next)
                val raw = s.substring(next, pos)
                val tag = Regex("""^<([^\s/>]+)""").find(raw)!!.groupValues[1]
                val name = Regex("""^<[^>]*?\sname\s*=\s*(?:"([^"]*)"|'([^']*)')""")
                    .find(raw)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }
                val kind = if (tag in RESOURCE_TAGS && name != null) Kind.RESOURCE else Kind.OTHER
                nodes += Node(kind, raw, name, gap)
            }
        }
    }
}

private fun hasBlankLine(gap: String) = gap.count { it == '\n' } >= 2

// ---------------------------------------------------------------------------
// Reference
// ---------------------------------------------------------------------------

private fun buildOrder(nodes: List<Node>): List<Entry> {
    val order = mutableListOf<Entry>()
    var pendingComments = mutableListOf<String>()
    var pendingBlank = false
    var prev: Node? = null

    for (node in nodes) {
        val blankHere = hasBlankLine(node.gap)
        when (node.kind) {
            Kind.COMMENT -> {
                if (prev?.kind == Kind.RESOURCE && '\n' !in node.gap && order.isNotEmpty()) {
                    // Same line as the previous resource, so it belongs to that resource.
                    order.last().trailingComment = node.raw
                } else {
                    pendingBlank = pendingBlank || blankHere
                    pendingComments += node.raw
                }
            }
            Kind.RESOURCE -> {
                if (blankHere && pendingComments.isEmpty()) pendingBlank = true
                order += Entry(node.name!!, node.raw, pendingComments, pendingBlank, null)
                pendingComments = mutableListOf()
                pendingBlank = false
            }
            Kind.OTHER -> {
                pendingComments = mutableListOf()
                pendingBlank = false
            }
        }
        prev = node
    }
    return order
}

// ---------------------------------------------------------------------------
// Rebuilding
// ---------------------------------------------------------------------------

private fun rebuild(
    order: List<Entry>,
    translation: ParsedFile,
    blankAtEnd: Boolean,
): String {
    val resources = translation.nodes
        .filter { it.kind == Kind.RESOURCE }
        .associate { it.name!! to it.raw }

    val sb = StringBuilder(translation.openingTag)
    var carriedComments = mutableListOf<String>()
    var carriedBlank = false
    var wrote = false

    fun line(raw: String, blank: Boolean) {
        sb.append(if (blank) "\n\n" else "\n").append(INDENT).append(raw)
        wrote = true
    }

    for (entry in order) {
        val raw = resources[entry.name]
        if (raw == null) {
            // Keep the comments and separator for the next resource that is present.
            carriedBlank = carriedBlank || entry.blankBefore
            carriedComments.addAll(entry.comments)
            continue
        }
        val blank = carriedBlank || entry.blankBefore
        val comments = carriedComments + entry.comments
        carriedComments = mutableListOf()
        carriedBlank = false

        comments.forEachIndexed { i, comment -> line(comment, blank && i == 0) }
        line(raw, blank && comments.isEmpty())
        entry.trailingComment?.let { sb.append(' ').append(it) }
    }

    sb.append(if (!wrote) "\n" else if (blankAtEnd) "\n\n" else "\n")
    sb.append("</resources>\n")
    return sb.toString()
}

// ---------------------------------------------------------------------------
// Discovery and reporting
// ---------------------------------------------------------------------------

private fun findRepoRoot(): File? {
    var dir: File? = File("").absoluteFile
    while (dir != null) {
        if (File(dir, "settings.gradle.kts").isFile) return dir
        dir = dir.parentFile
    }
    return null
}

private val LANGUAGE_QUALIFIER = Regex("""^(?:[a-z]{2,3}(?:-r[A-Z]{2})?|b\+[A-Za-z0-9+]+)$""")

private fun matchesLanguage(qualifier: String, languages: Set<String>?): Boolean =
    LANGUAGE_QUALIFIER.matches(qualifier) &&
        (languages == null || qualifier in languages || qualifier.substringBefore('-') in languages)

private fun languageName(qualifier: String): String {
    val m = Regex("""^([a-z]{2,3})(?:-r([A-Z]{2}))?$""").find(qualifier) ?: return qualifier
    val locale = Locale.Builder()
        .setLanguage(m.groupValues[1])
        .setRegion(m.groupValues[2])
        .build()
    val name = locale.getDisplayName(Locale.ENGLISH)
    return name.ifBlank { qualifier }
}

private class Pending(val qualifier: String, val file: File, val entries: List<Entry>)

private fun displayPath(file: File, root: File?): String {
    if (root == null) return file.path
    return runCatching { file.canonicalFile.relativeTo(root.canonicalFile).path }.getOrDefault(file.path)
}

/**
 * Prints one prompt per batch of languages that are missing the same strings. Each prompt is
 * self-contained so an AI agent can edit the files in place; the new strings are appended at
 * the end of the files and the next run of this script moves them to the correct place.
 */
private fun buildPrompts(pending: List<Pending>, maxLanguages: Int, root: File?): String {
    val sb = StringBuilder()
    val batches = pending
        .groupBy { p -> p.entries.map { it.name } }
        .values
        .flatMap { group -> group.sortedBy { it.qualifier }.chunked(maxLanguages) }
    batches.forEachIndexed { index, batch ->
        sb.appendLine("=== Prompt ${index + 1}/${batches.size} ===")
        sb.appendLine(
            "Add missing translations to Android strings.xml files. For each file below, insert the " +
                "translated strings right before </resources> (order and blank lines do not matter). " +
                "Keep placeholders and XML structure, escape apostrophes as \\'. " +
                "Do not run shell commands. Use only the edit tool, anchored on </resources>, and do not read files first."
        )
        sb.appendLine("Files (language):")
        for (p in batch) {
            sb.appendLine("${displayPath(p.file, root)} (${languageName(p.qualifier)})")
        }
        sb.appendLine("Strings:")
        for (e in batch.first().entries) {
            val hint = e.trailingComment?.let { " $it" } ?: ""
            sb.appendLine("${e.raw}$hint")
        }
        sb.appendLine()
    }
    return sb.toString()
}

// ---------------------------------------------------------------------------
// Entry point
// ---------------------------------------------------------------------------

private fun fail(message: String): Nothing {
    err.println("ERROR: $message")
    exitProcess(1)
}

fun main(args: Array<String>) {
    var reference: File? = null
    var resDir: File? = null
    var languages: Set<String>? = null
    var dryRun = false
    var listPending = true
    var verbose = false
    var maxLanguages = 10

    for (arg in args) {
        val key = arg.substringBefore('=')
        val value = if ('=' in arg) arg.substringAfter('=') else null
        when (key) {
            "--reference" -> reference = File(value ?: fail("--reference needs a value"))
            "--res-dir" -> resDir = File(value ?: fail("--res-dir needs a value"))
            "--languages" -> languages = (value ?: fail("--languages needs a value"))
                .split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            "--dry-run" -> dryRun = true
            "--no-pending" -> listPending = false
            "--verbose" -> verbose = true
            "--max-languages" -> maxLanguages = value?.toIntOrNull()?.takeIf { it > 0 }
                ?: fail("--max-languages needs a positive number")
            "--help", "-h" -> {
                out.println(HELP)
                return
            }
            else -> fail("Unknown option: $arg\n\n$HELP")
        }
    }

    val defaultRes = findRepoRoot()?.let { File(it, "app/src/main/res") } ?: File("app/src/main/res")
    val res = resDir ?: defaultRes
    val ref = reference ?: File(res, "values/strings.xml")
    if (!ref.isFile) fail("Reference file not found: $ref")
    if (!res.isDirectory) fail("res directory not found: $res")

    val refParsed = try {
        parseFile(ref)
    } catch (e: Exception) {
        fail("Could not parse reference file: ${e.message}")
    }
    val order = buildOrder(refParsed.nodes)
    val blankAtEnd = hasBlankLine(refParsed.closingGap)
    err.println("Reference : $ref")
    err.println("  Found ${order.size} resource keys in reference.")

    val files = res.listFiles { f -> f.isDirectory && f.name.startsWith("values-") }.orEmpty()
        .sortedBy { it.name }
        .filter { matchesLanguage(it.name.removePrefix("values-"), languages) }
        .map { File(it, "strings.xml") }
        .filter { it.isFile && it.canonicalFile != ref.canonicalFile }
    if (files.isEmpty()) {
        err.println("No translation files found. Nothing to do.")
        return
    }

    err.println("\nProcessing ${files.size} translation file(s)${if (dryRun) " (dry run)" else ""}:")
    var changed = 0
    val pending = mutableListOf<Pending>()
    for (file in files) {
        val parsed = try {
            parseFile(file)
        } catch (e: Exception) {
            err.println("  ERROR parsing $file: ${e.message}")
            continue
        }
        val updated = rebuild(order, parsed, blankAtEnd)
        if (updated != file.readText(Charsets.UTF_8)) {
            changed++
            if (!dryRun) file.writeText(updated, Charsets.UTF_8)
            err.println("  ${if (dryRun) "would update" else "updated"}  $file")
        } else if (verbose) {
            err.println("  unchanged  $file")
        }

        val present = parsed.nodes.mapNotNull { if (it.kind == Kind.RESOURCE) it.name else null }.toSet()
        val missing = order.filter { it.translatable && it.name !in present }
        if (missing.isNotEmpty()) {
            pending += Pending(file.parentFile.name.removePrefix("values-"), file, missing)
        }
    }

    val noun = if (changed == 1) "file" else "files"
    err.println("\nDone. $changed $noun ${if (dryRun) "would be updated" else "updated"}.")

    if (listPending) {
        if (pending.isEmpty()) {
            err.println("\nNo strings are pending translation.")
            return
        }
        val root = findRepoRoot()
        val prompts = buildPrompts(pending, maxLanguages, root)
        val promptsFile = File(root ?: File("").absoluteFile, "build/translation-prompts.md")
        if (dryRun) {
            err.println("\nTranslation prompts:\n")
        } else {
            promptsFile.parentFile.mkdirs()
            promptsFile.writeText(prompts, Charsets.UTF_8)
            err.println("\nTranslation prompts (also saved to $promptsFile):\n")
        }
        err.print(prompts)
        err.print("===\n")
        err.print("After translations have been made, run this again to format the updated files.\n")
        err.flush()
    }
}
