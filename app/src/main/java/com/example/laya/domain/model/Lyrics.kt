package com.example.laya.domain.model

data class Lyrics(
    val songKey: String,
    val rawText: String,
    val isSynced: Boolean = false,
    val offsetMs: Long = 0,
    val lines: List<LyricsLine> = emptyList()
)

data class LyricsLine(
    val startMs: Long,
    val endMs: Long = 0,
    val text: String,
    val words: List<LyricsWord> = emptyList()
)

data class LyricsWord(
    val startMs: Long,
    val endMs: Long,
    val word: String
)
