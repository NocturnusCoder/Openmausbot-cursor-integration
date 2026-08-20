package com.openmausbot.companion.core

sealed class MarkdownBlock {
    data class Paragraph(val text: String) : MarkdownBlock()
    data class Bullet(val indent: Int, val text: String) : MarkdownBlock()
    data class Ordered(val indent: Int, val number: Int, val text: String) : MarkdownBlock()
    data class Heading(val level: Int, val text: String) : MarkdownBlock()
    data class Code(val language: String?, val text: String) : MarkdownBlock()
    data class Quote(val text: String) : MarkdownBlock()
    data object Rule : MarkdownBlock()
}

object Markdown {
    fun blocks(source: String): List<MarkdownBlock> {
        val blocks = mutableListOf<MarkdownBlock>()
        val paragraph = mutableListOf<String>()

        fun flushParagraph() {
            if (paragraph.isEmpty()) return
            blocks.add(MarkdownBlock.Paragraph(paragraph.joinToString(" ")))
            paragraph.clear()
        }

        val normalised = source.replace("\r\n", "\n").replace("\r", "\n")
        val lines = normalised.split("\n").toMutableList()
        var index = 0
        while (index < lines.size) {
            val line = lines[index]
            index += 1
            val trimmed = line.trim()

            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                flushParagraph()
                val marker = trimmed.take(3)
                val language = trimmed.drop(3).trim().ifEmpty { null }
                val body = mutableListOf<String>()
                while (index < lines.size) {
                    val next = lines[index]
                    index += 1
                    if (next.trim().startsWith(marker)) break
                    body.add(next)
                }
                blocks.add(MarkdownBlock.Code(language, body.joinToString("\n")))
                continue
            }

            if (trimmed.isEmpty()) {
                flushParagraph()
                continue
            }

            if (trimmed.length >= 3 && trimmed[0] in "-*_" && trimmed.all { it == trimmed[0] }) {
                flushParagraph()
                blocks.add(MarkdownBlock.Rule)
                continue
            }

                    val headingBlock = heading(trimmed)
                    if (headingBlock != null) {
                        flushParagraph()
                        blocks.add(headingBlock)
                        continue
                    }

                    if (trimmed.startsWith(">")) {
                        flushParagraph()
                        blocks.add(MarkdownBlock.Quote(trimmed.drop(1).trim()))
                        continue
                    }

                    val item = listItem(line)
                    if (item != null) {
                        flushParagraph()
                        blocks.add(item)
                        continue
                    }

            paragraph.add(trimmed)
        }
        flushParagraph()
        return blocks
    }

    private fun heading(trimmed: String): MarkdownBlock.Heading? {
        val hashes = trimmed.takeWhile { it == '#' }.length
        if (hashes !in 1..6) return null
        val rest = trimmed.drop(hashes)
        if (!rest.startsWith(" ")) return null
        return MarkdownBlock.Heading(hashes, rest.trim())
    }

    private fun listItem(line: String): MarkdownBlock? {
        val leading = line.takeWhile { it == ' ' || it == '\t' }.length
        val indent = minOf(leading / 2, 4)
        val trimmed = line.trim()
        for (marker in listOf("- ", "* ", "+ ")) {
            if (trimmed.startsWith(marker)) {
                return MarkdownBlock.Bullet(indent, trimmed.drop(2))
            }
        }
        val digits = trimmed.takeWhile { it.isDigit() }
        if (digits.isNotEmpty() && digits.length <= 9) {
            val rest = trimmed.drop(digits.length)
            if (rest.startsWith(". ") || rest.startsWith(") ")) {
                return MarkdownBlock.Ordered(indent, digits.toInt(), rest.drop(2))
            }
        }
        return null
    }
}
