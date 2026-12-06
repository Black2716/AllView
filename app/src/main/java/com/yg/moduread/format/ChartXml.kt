package com.yg.moduread.format

import org.w3c.dom.Element

/** Chart XML 访问工具：与 PptxXml 共享同一套小写标签规则。 */
internal object ChartXml {
    internal fun local(el: Element): String = el.tagName.lowercase().substringAfter(':')

    internal fun firstChild(parent: Element, name: String): Element? = PptxXml.firstChild(parent, name)

    internal fun directChildren(parent: Element, name: String): List<Element> = PptxXml.directChildren(parent, name)

    internal fun findDescendant(parent: Element, name: String): Element? = PptxXml.findDescendant(parent, name)

    internal fun collectText(el: Element): String = PptxXml.collectText(el)

    internal fun attr(el: Element, name: String): String = PptxXml.attr(el, name)
}
