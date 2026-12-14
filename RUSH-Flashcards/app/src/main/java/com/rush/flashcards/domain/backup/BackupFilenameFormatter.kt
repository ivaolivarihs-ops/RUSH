package com.rush.flashcards.domain.backup

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

object BackupFilenameFormatter {
    private val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd hh-mm-ss a", Locale.US)

    fun createBackupFilename(now: LocalDateTime = LocalDateTime.now()): String {
        return "${now.format(formatter)} RUSH.apkg"
    }
}
