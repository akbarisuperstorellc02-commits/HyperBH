package com.hyperstream.downloadmanager.core

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadDirectoryMigrationTest {
    @Test
    fun migratesLegacyHyperStreamFolderAndKeepsSubfolders() {
        assertEquals(
            "/storage/emulated/0/Download/HyperBH/Video",
            MdmRepository.normalizeDownloadDirectory(
                "/storage/emulated/0/Download/HyperStream/Video"
            )
        )
    }

    @Test
    fun migratesLegacyFolderNameCaseInsensitively() {
        assertEquals(
            "/storage/emulated/0/Download/HyperBH",
            MdmRepository.normalizeDownloadDirectory(
                "/storage/emulated/0/Download/hyperstream"
            )
        )
    }

    @Test
    fun keepsUnrelatedCustomDownloadFolders() {
        assertEquals(
            "/storage/emulated/0/Movies/Personal",
            MdmRepository.normalizeDownloadDirectory(
                "/storage/emulated/0/Movies/Personal"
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
