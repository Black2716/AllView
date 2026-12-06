package com.yg.moduread.format



/** 从 PDF 内容流抽取 Tj/TJ 文字。 */
internal object PdfTextExtractor {
    private val WHITESPACE = Regex("""\s+""")

    /** 从解压后的内容流里抽 Tj / TJ 字符串。 */
    /**
     * 从内容流抽文字。
     *
     * [cmap] 非空时按 CMap 把字符码还原成 Unicode —— 这是 CJK 子集编码
     * 能读出正确文字的唯一途径；为空时退回 Latin-1 直读（ASCII PDF 够用）。
     */
    fun extractStringsFromContent(content: String, cmap: Map<Int, String> = emptyMap()): String {
        val sb = StringBuilder()
        val literalRe = Regex("""[(]([^()]*)[)]\s*Tj""")
        for (m in literalRe.findAll(content)) {
            sb.append(decodeText(m.groupValues[1], cmap)).append(' ')
        }
        val arrayRe = Regex("""\[(.*?)\]\s*TJ""")
        val innerRe = Regex("""[(]([^()]*)[)]""")
        for (m in arrayRe.findAll(content)) {
            for (im in innerRe.findAll(m.value)) {
                sb.append(decodeText(im.groupValues[1], cmap))
            }
            sb.append(' ')
        }
        return sb.toString().replace(WHITESPACE, " ").trim()
    }

    /**
     * 解码括号内的一段文字。
     *
     * 有 CMap 时按「每 2 字节一个码」切分（CJK 复合字体常见 2 字节编码），
     * 逐码查表；查不到就保留原字符，避免整段丢失。
     * 无 CMap 时按 PDF 字面转义解码后直读。
     */
    fun decodeText(raw: String, cmap: Map<Int, String>): String {
        if (cmap.isEmpty()) return decodePdfString(raw)
        val decoded = decodePdfString(raw)
        if (decoded.isEmpty()) return ""
        // 先假设 2 字节编码（CJK 复合字体常见）：若有任意一个码命中 CMap 就采用
        if (decoded.length >= 2) {
            var hits = 0
            var i = 0
            val sb = StringBuilder()
            while (i + 1 < decoded.length) {
                val code = (decoded[i].code shl 8) or decoded[i + 1].code
                val mapped = cmap[code]
                if (mapped != null) { hits++; sb.append(mapped) }
                else sb.append(decoded[i]).append(decoded[i + 1])
                i += 2
            }
            if (i < decoded.length) sb.append(decoded[i])
            if (hits > 0) return sb.toString()
        }
        // 退回 1 字节编码：逐字符查表
        val out = StringBuilder()
        var singleHits = 0
        for (ch in decoded) {
            val mapped = cmap[ch.code]
            if (mapped != null) { singleHits++; out.append(mapped) } else out.append(ch)
        }
        return if (singleHits > 0) out.toString() else decoded
    }

    fun decodePdfString(raw: String): String {
        // 以 FEFF 开头的字面串是 UTF-16BE（PDF 里 CJK 标题的标准写法）。
        // 必须先处理：否则字节被当作 Latin-1 单字符，
        // 结果就是 "þÿN..." 这类乱码（用户截图里正是这种）。
        if (raw.length >= 2 && raw[0].code == 0xFE && raw[1].code == 0xFF) {
            // 先按 UTF-16BE 正常解码字节，再清理结果里的字面转义。
            //
            // 不在字节层处理转义：反斜杠在 UTF-16 里是高位 0x5C，
            // 提前跳过会把码元撞坏，反而产生 "(1" 这类残缺标题。
            // 长度可能是奇数：PDF 里 "\(" 只占 1 字节，与 2 字节的汉字混排后
            // 总长就不是偶数了。补一个 0 凑齐码元，否则整条标题会掉进兜底分支
            // 变成 "þÿ ( 1 " 这种更乱的形式（实测踩过）。
            val bodyLen = raw.length - 2
            val padded = if (bodyLen % 2 == 0) bodyLen else bodyLen + 1
            val bytes = ByteArray(padded)
            for (k in 2 until raw.length) bytes[k - 2] = raw[k].code.toByte()
            if (padded > 0) {
                val decoded = runCatching { String(bytes, Charsets.UTF_16BE) }.getOrNull()
                if (!decoded.isNullOrEmpty()) {
                    // 清理可能残留的 LaTeX 风格转义（\( \) \ 等）
                    // 去掉残留的反斜杠：PDF 标题里常把括号写作 \( \)，
                    // 解码后这些反斜杠就成了可见字符（截图里的 "ば(3\" 就是这样）。
                    // 逐字符过滤比正则更不容易出错。
                    // 有些文件带 BOM 但正文是单字节 ASCII（例如 "(1\"），
                    // 按 UTF-16 解出来会是全角怪字符。此时退回逐字节读取。
                    if (!isMostlyReadable(decoded)) {
                        val sb3 = StringBuilder(raw.length)
                        var z = 2
                        while (z < raw.length) {
                            val c = raw[z]
                            if (c == 0x5C.toChar() && z + 1 < raw.length) {
                                sb3.append(raw[z + 1])
                                z += 2
                            } else {
                                sb3.append(c)
                                z++
                            }
                        }
                        return sb3.toString().replace("\u0000", "").trimEnd(0x5C.toChar()).trim()
                    }
                    val sb2 = StringBuilder(decoded.length)
                    var q = 0
                    while (q < decoded.length) {
                        val ch = decoded[q]
                        if (ch == 0x5C.toChar() && q + 1 < decoded.length) {
                            sb2.append(decoded[q + 1])
                            q += 2
                        } else {
                            sb2.append(ch)
                            q++
                        }
                    }
                    return sb2.toString().trim()
                }
            }
        }
        val sb = StringBuilder()
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && i + 1 < raw.length) {
                when (val n = raw[i + 1]) {
                    'n' -> { sb.append('\n'); i += 2 }
                    'r' -> { sb.append('\r'); i += 2 }
                    't' -> { sb.append('\t'); i += 2 }
                    '(', ')', '\\' -> { sb.append(n); i += 2 }
                    else -> {
                        // 八进制 \ddd
                        var j = i + 1
                        val oct = StringBuilder()
                        while (j < raw.length && oct.length < 3 && raw[j] in '0'..'7') {
                            oct.append(raw[j]); j++
                        }
                        if (oct.isNotEmpty()) {
                            oct.toString().toIntOrNull(8)?.let { sb.append(it.toChar()) }
                            i = j
                        } else {
                            sb.append(n); i += 2
                        }
                    }
                }
            } else {
                sb.append(c); i++
            }
        }
        return sb.toString()
    }

    /** UTF-16BE 解出的字符应大多是可见文本；否则退回单字节读取。 */
    private fun isMostlyReadable(s: String): Boolean {
        if (s.isEmpty()) return false
        var readable = 0
        for (ch in s) {
            if (ch.isLetterOrDigit() || ch.isWhitespace() || ch in '\u0020'..'\u007e' || ch.code >= 0x4E00) {
                readable++
            }
        }
        return readable.toDouble() / s.length >= 0.7
    }
}
