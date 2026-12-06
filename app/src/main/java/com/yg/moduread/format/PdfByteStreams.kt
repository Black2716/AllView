package com.yg.moduread.format

import java.io.ByteArrayOutputStream
import java.util.zip.Inflater

/** PDF 字节流扫描与 FlateDecode 解压。 */
internal object PdfByteStreams {
    /** 解压所有 FlateDecode 流。 */
    fun decodeAllStreams(bytes: ByteArray): List<String> {
        val out = ArrayList<String>()
        var i = 0
        val needle = "stream".toByteArray(Charsets.ISO_8859_1)
        while (i < bytes.size - 6) {
            if (!matchesAt(bytes, i, needle)) { i++; continue }
            var dataStart = i + 6
            if (dataStart < bytes.size && bytes[dataStart] == 13.toByte()) dataStart++
            if (dataStart < bytes.size && bytes[dataStart] == 10.toByte()) dataStart++
            val endIdx = indexOf(bytes, "endstream".toByteArray(Charsets.ISO_8859_1), dataStart)
            if (endIdx < 0) break
            val slice = bytes.copyOfRange(dataStart, endIdx)

            // 跳过图片流：DCTDecode(JPEG) / JPXDecode 的内容无法也不需当文本解析。
            // 14MB 的文档里图片流占绝大部分，全解压一遍就是「一直转圈」的主因。
            // 用字节判断图片流：JPEG 以 FF D8 开头。
            // 注意不能写成 head.startsWith("") —— 空前缀恒为 true，
            // 会把所有流（含内容流）全跳过，文字层直接消失（实测踩过）。
            val isJpeg = slice.size >= 2 &&
                (slice[0].toInt() and 0xFF) == 0xFF &&
                (slice[1].toInt() and 0xFF) == 0xD8
            if (isJpeg) {
                i = endIdx + 9
                continue
            }


            val inflated = inflate(slice)
            // 未压缩的内容流（老 PDF 与手写生成器常见）：Inflate 失败时按原文收下，
            // 否则这类文件的文字层直接丢失（这是端到端测试抓到的真实缺陷）。
            val content = inflated ?: slice
            out.add(String(content, Charsets.ISO_8859_1))
            i = endIdx + 9
        }
        return out
    }

    private fun inflate(data: ByteArray): ByteArray? = runCatching {
        val inflater = Inflater()
        inflater.setInput(data)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        // 循环到 finished()；needsInput 时说明流读到尾了，但已解出的部分要保留。
        while (!inflater.finished()) {
            val n = inflater.inflate(buf)
            if (n > 0) {
                out.write(buf, 0, n)
                continue
            }
            // n == 0：既没产出又没结束，说明输入不足或需要字典，停止避免死循环
            if (inflater.needsInput() || inflater.needsDictionary()) break
        }
        inflater.end()
        out.toByteArray().takeIf { it.isNotEmpty() }
    }.getOrNull()

    private fun matchesAt(hay: ByteArray, at: Int, needle: ByteArray): Boolean {
        if (at + needle.size > hay.size) return false
        for (k in needle.indices) if (hay[at + k] != needle[k]) return false
        return true
    }

    private fun indexOf(hay: ByteArray, needle: ByteArray, from: Int): Int {
        var i = from
        while (i <= hay.size - needle.size) {
            if (matchesAt(hay, i, needle)) return i
            i++
        }
        return -1
    }
}
