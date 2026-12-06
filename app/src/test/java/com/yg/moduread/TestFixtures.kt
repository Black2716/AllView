package com.yg.moduread

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 测试共享夹具。
 *
 * 统一各测试文件里重复的 ZIP 构造与真实样本定位逻辑；
 * 样本定位按「当前工作目录 → 向上回溯项目根」多候选解析，
 * 使调用方可以用显式 Assume.assumeTrue 代替静默跳过。
 */
internal object TestFixtures {

    /** 以二进制内容构造最小 ZIP（docx / xlsx / pptx / epub / odt 共用）。 */
    fun zipOf(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, content) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /** 以文本内容构造最小 ZIP。 */
    fun zipOfStrings(entries: Map<String, String>): ByteArray =
        zipOf(entries.mapValues { (_, text) -> text.toByteArray(Charsets.UTF_8) })

    /**
     * 定位仓库内的真实样本文件。
     *
     * JVM 单测的 user.dir 随 Gradle 配置变化（项目根或 app 模块目录），
     * 因此先按给定相对路径直接查找，再逐级向上回溯最多 6 层。
     */
    fun findFixture(vararg relativePaths: String): File? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        var depth = 0
        while (dir != null && depth < 7) {
            val base = dir
            for (rel in relativePaths) {
                val candidate = File(base, rel)
                if (candidate.isFile) return candidate
            }
            dir = base.parentFile
            depth++
        }
        return null
    }

    fun readFixtureBytes(vararg relativePaths: String): ByteArray? =
        findFixture(*relativePaths)?.readBytes()

    fun readFixtureText(vararg relativePaths: String): String? =
        findFixture(*relativePaths)?.readText(Charsets.UTF_8)
}
