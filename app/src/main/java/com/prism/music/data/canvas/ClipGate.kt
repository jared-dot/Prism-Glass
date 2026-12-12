package com.prism.music.data.canvas

import com.prism.music.data.model.Song

const val OFFICIAL = "OMV"

/** The parts of the gate that need no network: is it a song at all, is the video's type official, what its title says. */
object ClipGate {
    /** Podcasts, feed episodes, files on the phone, the listener's uploads and live stations are never looked up. */
    fun isSong(song: Song): Boolean = !song.isRss && !song.isLocal && !song.isUpload && !song.isEpisode && !song.isLive

    fun official(type: String?): Boolean = type?.removePrefix("MUSIC_VIDEO_TYPE_") == OFFICIAL

    /**
     * Whether a video's title says it is not the music video itself: the audio, a lyric video, a live take, a stage, a
     * cover, a fancam, a recording session, a jukebox, a film's background score… A word that is in the song's own
     * title doesn't count (a live album's song may use its live video). "Visualizer" is allowed: the still check
     * decides. "Full song" only counts when the title doesn't also say video ("Full Video Song" is the video).
     */
    fun titleSays(songTitle: String, videoTitle: String, lyricsOk: Boolean = false): Boolean {
        val song = songTitle.lowercase()
        val video = videoTitle.lowercase()
        fun counts(r: Regex) = r.containsMatchIn(video) && !r.containsMatchIn(song)
        if (WORDS.any(::counts)) return true
        if (!lyricsOk && LYRIC_WORDS.any(::counts)) return true
        if (FULL_SONG.containsMatchIn(video) && !VIDEO.containsMatchIn(video) && !FULL_SONG.containsMatchIn(song)) return true
        return (if (lyricsOk) SCRIPT - LYRIC_SCRIPT else SCRIPT).any { it in video && it !in song }
    }

    /** As in MusicVideoMatch: a word only where it stands alone ("live" is not in "alive", "stage" not in "backstage"). */
    private fun words(vararg w: String) = w.map { Regex("(?<![\\p{L}\\p{N}])${Regex.escape(it)}(?![\\p{L}\\p{N}])") }

    private val WORDS = words(
        "audio", "karaoke", "chords", "performance", "live", "stage", "cover", "fancam", "fan cam",
        "recording", "jukebox", "bgm",
        // Spanish, Portuguese.
        "en vivo", "ao vivo", "en directo",
    )
    /**
     * "Lyric video" and its like. An official one is let through when the song has no other video ([lyricsOk]; owner,
     * 2026-11-13: "if the song has a video it should have a canvas"): the still check and the second look still apply.
     */
    private val LYRIC_WORDS = words("lyric", "lyrics", "lyrical", "letra", "letras", "paroles", "testo")
    private val LYRIC_SCRIPT = setOf("가사", "歌詞", "歌词")
    private val FULL_SONG = words("full song").single()
    private val VIDEO = words("video").single()

    /** Words in scripts without spaces between words: matched anywhere in the title. */
    private val SCRIPT = listOf(
        "직캠", "무대", "가사", "라이브", // Korean: fancam, stage, lyrics, live
        "推しカメラ", "歌詞", "ライブ", "歌ってみた", // Japanese: member cam, lyrics, live, "I sang it" covers
        "歌词", "现场", "翻唱", // Chinese: lyrics, live, cover
    )
}
