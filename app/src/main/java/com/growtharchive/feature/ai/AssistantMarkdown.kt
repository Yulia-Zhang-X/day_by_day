package com.growtharchive.feature.ai

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import org.commonmark.node.*
import org.commonmark.parser.Parser

private val markdown = Parser.builder().build()
private val codeStyle = SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp)

internal fun renderReply(source: String): AnnotatedString = buildAnnotatedString {
    renderNode(markdown.parse(source))
}

private fun AnnotatedString.Builder.renderNode(node: Node) {
    fun children() {
        var child = node.firstChild
        var number = (node as? OrderedList)?.markerStartNumber ?: 1
        while (child != null) {
            if (child.previous != null && child is Block) {
                append(if (node is ListBlock) "\n" else "\n\n")
            }
            if (child is ListItem) {
                if (node.parent is ListItem) append("    ")
                append(if (node is OrderedList) "${number++}. " else "•  ")
            }
            renderNode(child)
            child = child.next
        }
    }
    when (node) {
        is Text -> append(node.literal)
        is Heading -> withStyle(SpanStyle(fontSize = (21 - node.level).sp, fontWeight = FontWeight.Bold)) { children() }
        is StrongEmphasis -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { children() }
        is Emphasis -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { children() }
        is SoftLineBreak, is HardLineBreak -> append("\n")
        is Code -> withStyle(codeStyle) { append(node.literal) }
        is FencedCodeBlock -> withStyle(codeStyle) { append(node.literal.removeSuffix("\n")) }
        is IndentedCodeBlock -> withStyle(codeStyle) { append(node.literal.removeSuffix("\n")) }
        is BlockQuote -> { append("│  "); children() }
        is ThematicBreak -> append("────────")
        is Link -> {
            withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) { children() }
            if (node.firstChild?.let { (it as? Text)?.literal } != node.destination) append(" (${node.destination})")
        }
        is HtmlInline -> append(node.literal)
        is HtmlBlock -> append(node.literal)
        else -> children()
    }
}
