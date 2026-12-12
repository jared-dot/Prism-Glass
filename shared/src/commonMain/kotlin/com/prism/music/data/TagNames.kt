package com.prism.music.data

/** Canonical tag normalization shared by the Room and JDBC adapters. */
object TagNames {
    const val MAX_LENGTH = 40
    fun clean(typed: String): String? = typed.trim().replace(Regex("\\s+"), " ").take(MAX_LENGTH).trim().takeIf { it.isNotEmpty() }
}
