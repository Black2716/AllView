package com.yg.moduread.format



/** /ToUnicode CMap 解析：字符码 -> Unicode。 */
internal object PdfCMap {
    // ── ToUnicode CMap ────────────────────────────────────────

    /**
     * 解析 /ToUnicode CMap，建立「字符码 -> Unicode 字符串」映射。
     *
     * CMap 的 bfchar 段形如：
     *   <0001> <4E00>
     *   <0002> <4E8C>
     * 多字节码用 bfrange：
     *   <0000> <00FF> <E000>
     *
     * 有这张表就能把子集编码还原成可读文字；没有则字符码直接当 Latin-1 用，
     * 这也是 CJK PDF 抽不出正确文字的根本原因。
     */
    /** 从所有已解压的 stream 里收集 CMap 并合并（不同字体的映射表相互独立）。 */
    fun mergeToUnicode(streams: List<String>): Map<Int, String> {
        val merged = HashMap<Int, String>()
        for (s in streams) {
            if (!s.contains("beginbfchar") && !s.contains("beginbfrange")) continue
            merged.putAll(parseToUnicode(s))
        }
        return merged
    }

    fun parseToUnicode(cmap: String): Map<Int, String> {
        val map = HashMap<Int, String>()
        // bfchar 段
        val bfcharRe = Regex("""<([0-9A-Fa-f]+)>\s*<([0-9A-Fa-f]+)>""")
        val sectionRe = Regex("""beginbfchar(.*?)endbfchar""", RegexOption.DOT_MATCHES_ALL)
        for (sec in sectionRe.findAll(cmap)) {
            for (m in bfcharRe.findAll(sec.groupValues[1])) {
                val code = m.groupValues[1].toIntOrNull(16) ?: continue
                map[code] = hexToUnicode(m.groupValues[2])
            }
        }
        // bfrange 段：<lo> <hi> <dst>，dst 逐码递增
        val rangeRe = Regex("""<([0-9A-Fa-f]+)>\s*<([0-9A-Fa-f]+)>\s*<([0-9A-Fa-f]+)>""")
        val rangeSecRe = Regex("""beginbfrange(.*?)endbfrange""", RegexOption.DOT_MATCHES_ALL)
        for (sec in rangeSecRe.findAll(cmap)) {
            for (m in rangeRe.findAll(sec.groupValues[1])) {
                val lo = m.groupValues[1].toIntOrNull(16) ?: continue
                val hi = m.groupValues[2].toIntOrNull(16) ?: continue
                val dst = m.groupValues[3].toIntOrNull(16) ?: continue
                if (hi < lo || hi - lo > 65535) continue
                for (k in lo..hi) map[k] = (dst + (k - lo)).toChar().toString()
            }
        }
        return map
    }

    private fun hexToUnicode(hex: String): String {
        if (hex.length <= 4) {
            val cp = hex.toIntOrNull(16) ?: return ""
            return cp.toChar().toString()
        }
        val sb = StringBuilder()
        var i = 0
        while (i + 4 <= hex.length) {
            val cp = hex.substring(i, i + 4).toIntOrNull(16) ?: break
            sb.append(cp.toChar())
            i += 4
        }
        return sb.toString()
    }
}
