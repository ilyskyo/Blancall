// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.data.ai

import java.io.File

/**
 * AI 本地记录容量上限：只保留最近的会话/分析，防止长期使用后目录无限增长。
 *
 * 上限按「文件数 + 总字节」双约束；刚写入的 [keep] 永不删除。
 * 删除记录时连带删除 AtomicFiles 留下的 .bak/.tmp，避免只删了主文件。
 */
object AiStoragePruner {

    const val HISTORY_MAX_FILES = 200
    const val HISTORY_MAX_BYTES = 30L * 1024 * 1024

    const val ANALYSIS_MAX_FILES = 500
    const val ANALYSIS_MAX_BYTES = 10L * 1024 * 1024

    /**
     * @param minAgeMs 最近这段时间内写过的文件不删；多会话并发落盘时，
     *   另一个会话正在覆盖的文件可能不在 [keep] 里，不能按旧 mtime 把它当垃圾清掉。
     */
    fun pruneJsonDir(
        dir: File,
        maxFiles: Int,
        maxBytes: Long,
        keep: File? = null,
        minAgeMs: Long = 5 * 60 * 1000L
    ) {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return
        if (files.isEmpty()) return
        val entries = files.map { file ->
            val companions = companionFiles(dir, file)
            file to (file.length() + companions.sumOf { if (it.exists()) it.length() else 0L })
        }.sortedBy { it.first.lastModified() }

        var total = entries.sumOf { it.second }
        var count = entries.size
        val now = System.currentTimeMillis()
        val delete = mutableListOf<File>()
        for ((file, size) in entries) {
            if (count <= maxFiles && total <= maxBytes) break
            if (keep != null && file.absolutePath == keep.absolutePath) continue
            if (now - file.lastModified() < minAgeMs) continue
            delete += file
            count--
            total -= size
        }
        for (file in delete) {
            file.delete()
            companionFiles(dir, file).forEach { it.delete() }
        }
    }

    private fun companionFiles(dir: File, file: File): List<File> {
        // AtomicFiles 的 tmp 名是 `<name>.<uuid8>.tmp`，只认固定 `.tmp` 会永久留下
        // 被中断写入的半截文件；一并收掉 .bak 与损坏现场。
        val prefix = file.name + "."
        val companions = dir.listFiles { f ->
            f.isFile && (
                f.name == file.name + ".bak" ||
                    (f.name.startsWith(prefix) && f.name.endsWith(".tmp")) ||
                    f.name.startsWith(file.name + ".corrupt-")
                )
        }?.toList().orEmpty()
        return companions
    }
}
