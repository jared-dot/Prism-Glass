package com.prism.music

/** Desktop English localization boundary for the shared catalogue model and search filters. */
object R {
    object string {
        const val another_device = "Another device"
        const val both_devices_need_the_latest_prism = "Both devices need the latest Prism"
        const val bring_didn_t_check_out = "What came didn't check out, so nothing was changed"
        const val bring_failed = "Couldn't finish, try again"
        const val bring_from_a_phone = "Only a phone can bring its Prism here"
        const val bring_pair_first = "Pair with %1\$s first, then bring your Prism"
        const val bring_too_big = "That's too much to bring at once (over 64 MB)"
        const val couldn_t_reach_it = "Couldn't reach it"
        const val didn_t_answer = "%1\$s didn't answer"
        const val didn_t_start_playing = "%1\$s didn't start playing"
        const val isn_t_paired_with_any_more = "%1\$s isn't paired with %2\$s any more"
        const val it_didn_t_answer = "It didn't answer"
        const val nothing_s_playing_here = "Nothing's playing here"
        const val nothing_s_playing_on = "Nothing's playing on %1\$s"
        const val that_code_didn_t_match_try = "That code didn't match. Try again for a new one."
        const val the_other_device = "the other device"
        const val this_song_is_a_file_on = "This song is a file on this device: it can't move"
        const val too_many_pairing_tries_wait_a = "Too many pairing tries. Wait a minute."
        const val tv_not_a_tv = "%1\$s isn't a TV: only a TV takes this"
        const val tv_pairing_closed = "%1\$s isn't pairing now: on the TV, open Settings → Account and pick a phone option"
        const val tv_sign_in_pair_first = "Pair with %1\$s first, then sign it in"
        const val what_s_playing_on_is_only = "What's playing on %1\$s is only on %2\$s"

        const val steady = "Steady"
        const val build_up = "Build up"
        const val wind_down = "Wind down"
        const val top_results = "Top results"
        const val songs = "Songs"
        const val videos = "Videos"
        const val albums = "Albums"
        const val artists = "Artists"
        const val featured_playlists = "Featured playlists"
        const val community_playlists = "Community playlists"
        const val podcasts = "Podcasts"
        const val episodes = "Episodes"
        const val live = "Live"
        const val kind_song = "Song"
        const val kind_video = "Video"
        const val kind_album = "Album"
        const val kind_single = "Single"
        const val kind_ep = "EP"
        const val kind_artist = "Artist"
        const val kind_playlist = "Playlist"
        const val kind_episode = "Episode"
        const val kind_podcast = "Podcast"
        const val kind_profile = "Profile"
        const val kind_station = "Station"
    }
    object plurals { const val n_songs = "songs"
        const val n_songs_stayed_behind = "%d songs on this device stayed behind"
        const val n_songs_stayed_on = "%1\$d songs stayed on %2\$s"
    }
}
fun tr(value: String): String = value
fun trp(value: String, n: Int): String = if(value==R.plurals.n_songs) { if (n == 1) "1 song" else "$n songs" } else trp(value,n,n)

fun tr(value: String, vararg args: Any?): String = runCatching { String.format(java.util.Locale.ROOT, value, *args) }.getOrDefault(value)
fun trp(value: String, n: Int, vararg args: Any?): String = runCatching { String.format(java.util.Locale.ROOT, value, *(if(args.isEmpty()) arrayOf(n) else args)) }.getOrDefault("$n $value")
