package com.livesub.history

data class TranscriptSession(
    val id: Long,
    val title: String,
    val startTime: Long,
    val provider: String,
    val entryCount: Int,
    val preview: String
)

data class TranscriptEntry(
    val id: Long,
    val sessionId: Long,
    val timestamp: Long,
    val originalText: String,
    val translatedText: String
)
