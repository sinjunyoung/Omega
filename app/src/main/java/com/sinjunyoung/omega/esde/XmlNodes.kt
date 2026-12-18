package com.sinjunyoung.omega.esde

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

object XmlNodes {
    fun parse(file: File): Element? = runCatching {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isValidating = false
            isCoalescing = true
            isIgnoringComments = true
        }
        factory.newDocumentBuilder().parse(file).documentElement
    }.getOrNull()

    fun parseOrThrow(file: File): Element {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isValidating = false
            isCoalescing = true
            isIgnoringComments = true
        }
        return try {
            factory.newDocumentBuilder().parse(file).documentElement
        } catch (e: Exception) {
            throw ThemeException("XML parsing error: ${e.message}")
        }
    }

    fun elements(parent: Element): List<Element> {
        val result = ArrayList<Element>()
        var node = parent.firstChild
        while (node != null) {
            if (node.nodeType == Node.ELEMENT_NODE) {
                result += node as Element
            }
            node = node.nextSibling
        }
        return result
    }

    fun children(parent: Element, name: String): List<Element> = elements(parent).filter { it.nodeName == name }

    fun child(parent: Element, name: String): Element? = elements(parent).firstOrNull { it.nodeName == name }

    fun text(element: Element): String {
        val builder = StringBuilder()
        var node = element.firstChild
        while (node != null) {
            if (node.nodeType == Node.TEXT_NODE || node.nodeType == Node.CDATA_SECTION_NODE) {
                builder.append(node.nodeValue)
            }
            node = node.nextSibling
        }
        return builder.toString().trim()
    }
}
