package com.yg.moduread.format

/** PDF 页面/目录结构解析。 */
internal object PdfOutline {
    fun countPages(text: String): Int {
        if (text.isEmpty()) return 1
        var n = 0
        var i = 0
        while (true) {
            val p2 = text.indexOf("/Type", i)
            if (p2 < 0) break
            var j = p2 + 5
            while (j < text.length) {
                val c = text[j]
                if (c == 0x20.toChar() || c == 0x09.toChar() || c == 0x0D.toChar() || c == 0x0A.toChar()) j++ else break
            }
            if (text.startsWith("/Page", j)) {
                val after = j + 5
                if (after >= text.length || (text[after] != 0x73.toChar() && !text[after].isLetterOrDigit())) n++
                i = after
            } else {
                i = p2 + 5
            }
        }
        return if (n > 0) n else 1
    }

        /**
     * 解析 /Outlines 目录。
     *
     * 按「对象块」而不是「Title 之后找 Dest」来解析：
     * 这份文档里 /Dest 出现在 /Title **之前**
     *   281 0 obj <</Dest [272 0 R /XYZ ...] /Title (...) >>
     * 之前假设 Title 在前，导致 Dest 全部匹配失败、页码退化成顺序编号。
     *
     * 用对象号在页面树里的位置换算真实页序。
     */
    fun parseOutline(bytes: ByteArray, text: String): List<Triple<Int, Int, String>> {
        // 改走 /First-Next 树序遍历：物理字节顺序与阅读顺序无关，
        // 按扫描顺序输出会让目录错乱（4.2.1 排在 4.1 前面）。
        return parseOutlineV2(text)
    }

    /**
     * 解析目录：按 /First + /Next 树序遍历。
     *
     * 为什么必须走树：scanObjects 返回的是「对象在文件里的物理顺序」，
     * 与阅读顺序无关。之前直接按它输出，目录就乱了
     * （4.2.1 排在 4.1 前面，用户实测反馈）。
     * /First 指向首个子项，/Next 指向下一个兄弟，
     * 递归下去既得到正确的文档顺序，也天然得到层级。
     */
    private fun parseOutlineV2(text: String): List<Triple<Int, Int, String>> {
        if (!text.contains("/Outlines")) return emptyList()

        val pageOrder = collectPageOrder(text)
        val objs = HashMap<Int, String>()
        for ((num, body) in scanObjects(text, 4000)) objs[num] = body

        // 找 Outlines 根：必须从 Catalog 的 /Outlines 引用进来。
        // 真正的根对象里并没有 "/Outlines" 字样
        // （全文只出现一次，在 Catalog 里），
        // 所以按关键字搜对象永远搜不到。
        var rootFirst: Int? = null
        val rootRef = Regex("""/Outlines\s+(\d+)\s+0\s+R""").find(text)
            ?.groupValues?.get(1)?.toIntOrNull()
        if (rootRef != null) {
            val rootBody = objs[rootRef]
            if (rootBody != null) rootFirst = refOf(rootBody, "First")
        }
        // 兜底：某些生成器直接内联，退化为找带 /First 且被 /Title 索引的对象
        if (rootFirst == null) {
            for ((num, body) in objs) {
                if (body.contains("/First") && !body.contains("/Title")) {
                    val f = refOf(body, "First")
                    if (f != null && objs.containsKey(f)) { rootFirst = f; break }
                }
            }
        }
        if (rootFirst == null) return emptyList()

        val out = ArrayList<Triple<Int, Int, String>>()
        // 与 out 等长：每条的页内 y 坐标（PDF 坐标系，值越大越靠上）
        val destYs = ArrayList<Double>()

        fun walk(firstObj: Int, depth: Int) {
            var cur: Int? = firstObj
            var siblings = 0
            while (cur != null && siblings < 400 && out.size < 600) {
                val body = objs[cur] ?: break

                // 标题
                val tm = Regex("""/Title\s*(\((?:[^()\\\\]|\\\\.)*\)|<[0-9A-Fa-f]+>)""").find(body)
                if (tm != null) {
                    val raw = tm.groupValues[1]
                    val title = if (raw.startsWith("<")) {
                        PdfTitleDecoder.decodeHexTitle(raw.trim('<', '>'))
                    } else {
                        PdfTitleDecoder.decodeTitleBytes(raw.substring(1, raw.length - 1))
                    }
                    if (title.isNotEmpty() && title.length <= 120 &&
                        title.none { it == 0xFFFD.toChar() || it.code in 0xE000..0xF8FF } &&
                        PdfTitleDecoder.isMostlyReadable(title)
                    ) {
                        // 目标页 + 页内 Y 坐标。
                        // /Dest [obj 0 R /XYZ x y z] 里的 y 是页内位置：
                        // 同一页常挂多个标题（实测第 7 页有 3 个），
                        // 只用页号无法区分，高亮和跳转都会落到页首那一条。
                        var pageIdx = -1
                        var destY = -1.0
                        val dm = Regex("""/Dest\s*\[?\s*(\d+)\s+0\s+R(?:\s*/XYZ\s+[-\d.]+\s+([-\d.]+))?""")
                            .find(body)
                        if (dm != null) {
                            dm.groupValues[1].toIntOrNull()?.let { po ->
                                pageIdx = pageOrder.indexOf(po)
                            }
                            destY = dm.groupValues.getOrNull(2)?.toDoubleOrNull() ?: -1.0
                        }
                        if (pageIdx < 0) pageIdx = out.lastOrNull()?.first ?: 0
                        val prevPage = out.lastOrNull()?.first ?: 0
                        if (pageIdx < prevPage) pageIdx = prevPage
                        out.add(Triple(pageIdx, depth.coerceIn(1, 6), title))
                        // 记录每条的页内高度：PDF 的 y 轴向上，越大越靠上。
                        // 用于同页多条目的排序与「当前页首个条目」判定。
                        destYs.add(destY)
                    }
                }

                // 先下钻子项，再走兄弟 —— 这保持了文档顺序
                refOf(body, "First")?.let { walk(it, depth + 1) }
                cur = refOf(body, "Next")
                siblings++
            }
        }

        walk(rootFirst, 1)
        // 同页多条目按 y 降序排列：PDF 的 y 越大越靠上，
        // 这样「该页第一条」就是页面上方的那条标题，
        // 与阅读时「先看到它」的顺序一致。
        // 页序不能动，所以只在同一页内重排。
        if (destYs.size == out.size && out.size > 1) {
            val grouped = LinkedHashMap<Int, MutableList<Int>>()
            out.indices.forEach { i -> grouped.getOrPut(out[i].first) { ArrayList() }.add(i) }
            val reordered = ArrayList<Triple<Int, Int, String>>(out.size)
            for ((_, idxs) in grouped) {
                idxs.sortedByDescending { destYs[it] }.forEach { reordered.add(out[it]) }
            }
            out.clear()
            out.addAll(reordered)
        }
        return out
    }

    /** 取字典里的对象引用，如 /First 282 0 R -> 282。 */
    private fun refOf(body: String, key: String): Int? =
        Regex("/" + key + "\\s+(\\d+)\\s+0\\s+R").find(body)
            ?.groupValues?.get(1)?.toIntOrNull()

    /**
     * 从标题编号推断层级。
     *
     * "1." → 1，"1.1" → 2，"1.1.1" → 3。
     * 只读开头连续的「数字 + 点」段，遇到别的字符就停，
     * 避免把 "1.1 登录（v2.0）" 里的版本号也算成层级。
     */
    private fun countSectionDots(title: String): Int {
        val t = title.trimStart()
        var dots = 0
        var i = 0
        var expectDigit = true
        while (i < t.length) {
            val c = t[i]
            if (expectDigit) {
                if (!c.isDigit()) break
                expectDigit = false
                i++
            } else {
                if (c == '.') {
                    dots++
                    expectDigit = true
                    i++
                } else {
                    break
                }
            }
        }
        return if (dots > 0) dots + 1 else 0
    }

    /**
     * 线性扫描出所有 "N 0 obj << ... >>" 对象块。
     *
     * 不用正则 ""(\d+)\s+0\s+obj\s*<<([\s\S]{0,3000}?)>>""：
     * 非贪婪跨行匹配在 15MB 文本上会反复回溯，
     * 设备端实测要几十秒（JVM 预热看不出，冷启动才暴露）。
     * indexOf 定位边界是纯线性扫描。
     */
    private fun scanObjects(text: String, maxBody: Int = 3000): List<Pair<Int, String>> {
        val out = ArrayList<Pair<Int, String>>()
        var i = 0
        while (true) {
            val objAt = text.indexOf("obj", i)
            if (objAt < 0) break
            // 对象号在 "obj" 之前，形如 "5 0 obj" 或 "1068 0 obj"。
            // 必须跳过中间的 "0"（generation 号）再取序号；
            // 之前从 " obj" 往前连着读数字，读到的其实是 "0"，
            // 所有对象号都变成 0（实测踩过，目录因此完全找不到）。
            var k = objAt - 1
            while (k >= 0 && (text[k] == ' ' || text[k] == '\t')) k--
            // 跳过 generation
            while (k >= 0 && text[k].isDigit()) k--
            var genEnd = k
            while (genEnd >= 0 && (text[genEnd] == ' ' || text[genEnd] == '\t')) genEnd--
            k = genEnd
            while (k >= 0 && text[k].isDigit()) k--
            val num = if (k < genEnd) {
                text.substring(k + 1, genEnd + 1).toIntOrNull()
            } else null
            val lt = text.indexOf("<<", objAt)
            if (num != null && lt >= 0 && lt - objAt < 40) {
                val end = text.indexOf(">>", lt)
                if (end > lt && end - lt <= maxBody) {
                    out.add(num to text.substring(lt + 2, end))
                    i = end + 2
                    continue
                }
            }
            i = objAt + 4
        }
        return out
    }

    /**
     * 收集页面对象号的顺序。
     *
     * 优先用页面树的 /Kids —— PDF 里唯一的权威页序来源。
     * 之前用 "<<" 紧跟 /Type /Page 的正则，但页面对象里常有嵌套字典
     * （/Resources << ... >>），[^>]*? 会提前截断，导致大量页面匹配不到、
     * 页序错乱（目录页码与内容不对应就是这么来的）。
     */
    private fun collectPageOrder(text: String): List<Int> {
        // 1) /Kids 扁平化
        val kids = ArrayList<Int>()
        for (objPair in scanObjects(text, 4000)) {
            val body = objPair.second
            if (!body.contains("/Type") || !body.contains("/Pages")) continue
            val kidsMatch = Regex("""/Kids\s*\[([^\]]*)\]""").find(body) ?: continue
            val refRe = Regex("""(\d+)\s+0\s+R""")
            for (k in refRe.findAll(kidsMatch.groupValues[1])) {
                val v = k.groupValues[1].toIntOrNull() ?: continue
                if (!kids.contains(v)) kids.add(v)
            }
        }
        if (kids.isNotEmpty()) return kids

        // 2) 兜底：按对象出现顺序
        val out = ArrayList<Int>()
        val fallback = Regex("""(\d+)\s+0\s+obj\s*<<([\s\S]{0,600}?)>>""")
        for (m in fallback.findAll(text)) {
            if (Regex("""/Type\s*/Page\b""").containsMatchIn(m.groupValues[2])) {
                m.groupValues[1].toIntOrNull()?.let { out.add(it) }
            }
        }
        return out
    }

            /**
     * 解码 PDF 标题。
     *
     * 关键：字节流里同时有两层编码 —— PDF 字符串转义 与 UTF-16BE。
     * PDF 规范要求字面量里的 ( ) \ 必须转义，所以 UTF-16 码元中
     * 恰好含这些字节时会被写成 "5c XX"：
     *
     *   "用" = 7528 → 字节 28 是 '(' → 落盘为 75 5c 28
     *   "(1)" = 0028 0031 0029 → 落盘为 00 5c 28 00 31 00 5c 29
     *
     * 因此必须「先反转义，再按 UTF-16BE 解码」。
     * 之前直接在字节流上按固定宽度读，遇到转义就错位，才会出现零星乱码。
     */
}
