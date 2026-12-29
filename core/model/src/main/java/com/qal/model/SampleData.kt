package com.qal.model

/**
 * Sample data for the phase-2 shell. It exists so the navigation, the editor
 * layout and the transitions can be reviewed without a backend, an import
 * pipeline or a real video.
 */
object SampleData {

    val projects: List<Project> = listOf(
        Project(
            id = "p-market-am",
            title = "Market morning",
            language = LanguageTag.AMHARIC,
            durationMs = 42_000,
            width = 1080,
            height = 1920,
            accentHue = 18f,
            updatedAtEpochMs = 1_767_000_000_000,
            captionCount = 14,
        ),
        Project(
            id = "p-bakery-en",
            title = "Sourdough, start to finish",
            language = LanguageTag.ENGLISH,
            durationMs = 58_000,
            width = 1080,
            height = 1920,
            accentHue = 32f,
            updatedAtEpochMs = 1_766_900_000_000,
            captionCount = 21,
        ),
        Project(
            id = "p-coffee-om",
            title = "Coffee ceremony",
            language = LanguageTag.AFAN_AOROMO,
            durationMs = 36_000,
            width = 1080,
            height = 1920,
            accentHue = 8f,
            updatedAtEpochMs = 1_766_800_000_000,
            captionCount = 11,
        ),
        Project(
            id = "p-street-ti",
            title = "Street food, Asmara",
            language = LanguageTag.TIGRINYA,
            durationMs = 51_000,
            width = 1080,
            height = 1920,
            accentHue = 350f,
            updatedAtEpochMs = 1_766_700_000_000,
            captionCount = 17,
        ),
        Project(
            id = "p-class-so",
            title = "Numbers for beginners",
            language = LanguageTag.SOMALI,
            durationMs = 64_000,
            width = 1080,
            height = 1920,
            accentHue = 200f,
            updatedAtEpochMs = 1_766_600_000_000,
            captionCount = 26,
        ),
        Project(
            id = "p-gym-en",
            title = "Three moves, one minute",
            language = LanguageTag.ENGLISH,
            durationMs = 61_000,
            width = 1080,
            height = 1920,
            accentHue = 150f,
            updatedAtEpochMs = 1_766_500_000_000,
            captionCount = 19,
        ),
    )

    fun project(id: String): Project = projects.firstOrNull { it.id == id } ?: projects.first()

    /** Captions for the editor shell, including the states the timeline must show. */
    val captions: List<Caption> = listOf(
        Caption("c1", "ሰላም፣ ዛሬ ገበያውን እንጎለናለን", 0, 2_400, 0.96f),
        Caption(
            "c2",
            "ይህ የአ个村 አብሮ ገበያ ነው",
            2_400,
            5_200,
            0.41f,
            flags = setOf(CaptionFlag.LOW_CONFIDENCE),
        ),
        Caption(
            "c3",
            "እዚህ ያሉት ነጥብ ሻይ ከሰላም አካባቢ ይመጡል",
            5_200,
            8_600,
            0.88f,
        ),
        Caption(
            "c4",
            "በዋነኝነት የሚከበሩት ከላይ 50 ብር ያልበሉ",
            8_600,
            11_000,
            0.93f,
            flags = setOf(CaptionFlag.TOO_FAST),
        ),
        Caption(
            "c5",
            "እባክዎ ይከተሉን",
            11_000,
            13_500,
            0.9f,
        ),
        Caption(
            "c6",
            "ለተጨማሪ መረጃ በ bio ውስጥ ያለውን link ይጫኑ",
            13_500,
            17_200,
            0.72f,
            flags = setOf(CaptionFlag.STALE_TRANSLATION),
        ),
    )

    val export = ExportResult(
        id = "e1",
        projectId = "p-market-am",
        language = LanguageTag.AMHARIC,
        fileName = "market-morning-amharic.mp4",
        durationMs = 42_000,
    )
}
