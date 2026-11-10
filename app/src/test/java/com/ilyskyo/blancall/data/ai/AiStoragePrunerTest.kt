// Copyright (c) 2026 ilyskyo
// SPDX-License-Identifier: MIT

package com.ilyskyo.blancall.data.ai

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AiStoragePrunerTest {

    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("ai-pruner").toFile()
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun write(name: String, size: Int, ageMs: Long): File =
        File(dir, name).apply {
            writeText("x".repeat(size))
            setLastModified(System.currentTimeMillis() - ageMs)
        }

    @Test
    fun `按文件数删除最旧并保留 keep`() {
        val f1 = write("1.json", 10, 50_000)
        val f2 = write("2.json", 10, 40_000)
        val f3 = write("3.json", 10, 30_000)
        val f4 = write("4.json", 10, 20_000)
        val f5 = write("5.json", 10, 10_000)

        AiStoragePruner.pruneJsonDir(dir, maxFiles = 3, maxBytes = 1_000_000, keep = f1, minAgeMs = 0)

        assertTrue(f1.exists())
        assertFalse(f2.exists())
        assertFalse(f3.exists())
        assertTrue(f4.exists())
        assertTrue(f5.exists())
    }

    @Test
    fun `按总字节删除最旧`() {
        val f1 = write("1.json", 100, 30_000)
        val f2 = write("2.json", 100, 20_000)
        val f3 = write("3.json", 100, 10_000)

        AiStoragePruner.pruneJsonDir(dir, maxFiles = 10, maxBytes = 150, minAgeMs = 0)

        assertFalse(f1.exists())
        assertFalse(f2.exists())
        assertTrue(f3.exists())
    }

    @Test
    fun `删除记录时连带清理 bak 与 tmp`() {
        val f1 = write("1.json", 10, 20_000)
        val bak = File(dir, "1.json.bak").apply { writeText("old") }
        val tmp = File(dir, "1.json.tmp").apply { writeText("tmp") }
        val f2 = write("2.json", 10, 10_000)

        AiStoragePruner.pruneJsonDir(dir, maxFiles = 1, maxBytes = 1_000_000, minAgeMs = 0)

        assertFalse(f1.exists())
        assertFalse(bak.exists())
        assertFalse(tmp.exists())
        assertTrue(f2.exists())
    }
}
