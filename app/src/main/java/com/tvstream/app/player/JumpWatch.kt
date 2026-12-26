package com.tvstream.app.player

import com.tvstream.app.data.Intro

/**
 * Repère un passage sauté à la main au début d'un épisode (avance rapide, barre du lecteur) : la position est
 * suivie toutes les 3 s, et quand elle ne saute plus, le passage est proposé comme intro.
 */
class JumpWatch {
    private var lastPos = -1.0
    private var lastAt = 0.0
    private var from = -1.0
    private var jumpedAt = 0.0

    /** Saut voulu par l'app (reprise, intro déjà connue) : à ignorer pendant quelques secondes. */
    fun reset() { lastPos = -1.0; from = -1.0; quietUntil = -1.0 }
    private var quietUntil = 0.0

    /** Position à l'instant `now` (secondes) ; retourne le passage sauté quand il est terminé. */
    fun at(pos: Double, now: Double, dur: Double): Intro.Range? {
        if (quietUntil < 0) quietUntil = now + 6
        val before = lastPos; val spent = now - lastAt
        lastPos = pos; lastAt = now
        if (before < 0 || now < quietUntil) return null
        val step = pos - before
        // lecture normale, jusqu'à la vitesse x2
        val jumped = step > spent * 2 + 5 || step < -3
        if (jumped) {
            if (from < 0) { if (step < 0) return null; from = before }
            jumpedAt = now
            return null
        }
        if (from < 0 || now - jumpedAt < 5) return null
        val start = from
        from = -1.0
        val end = pos - (now - jumpedAt)
        return Intro.Range(start, end).takeIf { start <= 900 && end < dur / 2 && end - start in 35.0..200.0 }
    }
}