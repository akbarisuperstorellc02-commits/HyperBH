package com.hyperstream.downloadmanager.core

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadDirectoryMigrationTest {
    @Test
    fun forcesLegacyHyperStreamFolderIntoHyperBhRoot() {
        assertEquals(
            MdmRepository.DEFAULT_DOWNLOADS_DIR,
            MdmRepository.normalizeDownloadDirectory(
                "/storage/emulated/0/Download/HyperStream/Video"
            )
        )
    }

    @Test
    fun forcesLegacyAdmFolderIntoHyperBhRoot() {
        assertEquals(
            MdmRepository.DEFAULT_DOWNLOADS_DIR,
            MdmRepository.normalizeDownloadDirectory(
                "/storage/emulated/0/Download/ADM/12"
            )
        )
    }

    @Test
    fun preservesUnrelatedCustomFolders() {
        val customPath = "/storage/emulated/0/Movies/Personal"
        assertEquals(
            customPath,
            MdmRepository.normalizeDownloadDirectory(customPath)
        )
    }

    @Test
    fun migratesNestedLegacyHyperStreamCategoryFolders() {
        assertEquals(
            MdmRepository.DEFAULT_DOWNLOADS_DIR,
            MdmRepository.normalizeDownloadDirectory(
                "/storage/emulated/0/Download/HyperStream/Video/Movies"
            )
        )
    }

    @Test
    fun blankPathFallsBackToHyperBhDefault() {
        assertEquals(
            MdmRepository.DEFAULT_DOWNLOADS_DIR,
            MdmRepository.normalizeDownloadDirectory("   ")
        )
    }
}
