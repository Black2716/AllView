package com.yg.moduread.format

import org.w3c.dom.Element

/** PPTX XML 访问工具：local() 统一小写标签，避免调用方写驼峰导致静默跳过。 */
internal object PptxXml {
    internal fun local(el: Element): String = el.tagName.lowercase().substringAfter(':')

    internal fun firstChild(parent: Element, name: String): Element? {
        val target = normalize(name)
        val kids = parent.childNodes
        for (i in 0 until kids.length) {
            val n = kids.item(i)
            if (n.nodeType != org.w3c.dom.Node.ELEMENT_NODE) continue
            val e = n as Element
            if (local(e) == target) return e
        }
        return null
    }

    internal fun directChildren(parent: Element, name: String): List<Element> {
        val target = normalize(name)
        val out = ArrayList<Element>()
        val kids = parent.childNodes
        for (i in 0 until kids.length) {
            val n = kids.item(i)
            if (n.nodeType != org.w3c.dom.Node.ELEMENT_NODE) continue
            val e = n as Element
            if (local(e) == target) out.add(e)
        }
        return out
    }

    internal fun findDescendant(parent: Element, name: String): Element? {
        val target = normalize(name)
        val all = parent.getElementsByTagName("*")
        for (i in 0 until all.length) {
            val e = all.item(i) as? Element ?: continue
            if (local(e) == target) return e
        }
        return null
    }

    internal fun collectText(el: Element): String {
        val sb = StringBuilder()
        val ts = el.getElementsByTagName("a:t")
        for (i in 0 until ts.length) sb.append(ts.item(i).textContent)
        return sb.toString()
    }

    internal fun attr(el: Element, name: String): String =
        el.getAttribute(name).ifEmpty { el.getAttribute(name.substringAfter(':')) }

    private fun normalize(name: String): String = name.substringAfter(':').lowercase()
}
