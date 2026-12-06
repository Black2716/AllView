package com.yg.moduread.format

/** PDF 目录标题解码：UTF-16BE、十六进制和可读文本判定。 */
internal object PdfTitleDecoder {
    fun decodeTitleBytes(raw: String): String {
        if (raw.length < 2) return ""
        val hasBom = raw[0].code == 0xFE && raw[1].code == 0xFF
        val body = if (hasBom) raw.substring(2) else raw
        val bytes = ArrayList<Byte>(body.length)
        var i = 0
        while (i < body.length) {
            val c = body[i].code
            if (c == 0x5C && i + 1 < body.length) {
                bytes.add(body[i + 1].code.toByte())
                i += 2
            } else {
                bytes.add(c.toByte())
                i++
            }
        }
        if (bytes.isEmpty()) return ""
        val len = if (bytes.size % 2 == 0) bytes.size else bytes.size - 1
        if (len <= 0) return ""
        val arr = ByteArray(len) { bytes[it] }
        val decoded = runCatching { String(arr, Charsets.UTF_16BE) }.getOrNull().orEmpty()
        val sb = StringBuilder(decoded.length)
        for (ch in decoded) {
            val code = ch.code
            if (code == 0xFFFD) continue
            if (code in 0xE000..0xF8FF) continue
            if (code < 0x20 && code != 0x09) continue
            sb.append(ch)
        }
        return sb.toString().trim()
    }

    fun isMostlyReadable(s: String): Boolean {
        if (s.isEmpty()) return false
        var good = 0
        for (c in s) {
            if (c.isLetterOrDigit() || c.isWhitespace() || c in "，。、（）()[]-.:：_") good++
        }
        return good >= s.length * 0.7
    }

    fun decodeHexTitle(hex: String): String {
        if (hex.length % 4 != 0) return ""
        val bytes = ByteArray(hex.length / 2)
        var i = 0
        while (i + 1 < hex.length) {
            val b = hex.substring(i, i + 2).toIntOrNull(16) ?: return ""
            bytes[i / 2] = b.toByte()
            i += 2
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE).trim()
        }
        val guess = runCatching { String(bytes, Charsets.UTF_16BE).trim() }.getOrNull().orEmpty()
        return if (guess.isNotEmpty() && isReadable(guess)) guess else ""
    }

    private fun isReadable(s: String): Boolean {
        var good = 0
        for (c in s) {
            if (c.isLetterOrDigit() || c.isWhitespace() || c in "，。、（）()-.：:") good++
        }
        return good >= s.length * 0.6
    }
}
