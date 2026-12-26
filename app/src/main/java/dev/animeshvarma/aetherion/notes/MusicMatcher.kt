package dev.animeshvarma.aetherion.notes

import java.text.Normalizer
import java.util.Locale

data class MusicMatch(
    val track: MusicPickerSelection,
    val score: Double
)

/**
 * Deterministic fuzzy matching for Instagram music search candidates.
 *
 * Obscure tracks often have punctuation, diacritics, featured artists, remaster suffixes, or
 * uploader-added parentheticals. The host tries a small set of query variants and ranks all
 * candidates by normalized title/artist similarity, rejecting covers by other artists.
 */
object MusicMatcher {
    private val BRACKETED = Regex("[\\[({][^\\])}]*[\\])}]")
    private val FEAT = Regex("(?i)\\b(feat\\.?|ft\\.?|featuring)\\b.*$")
    private val NOISE_SUFFIX = setOf(
        "remaster", "remastered", "live", "acoustic", "radio", "edit", "extended",
        "mix", "mono", "stereo", "deluxe", "bonus", "version", "demo", "instrumental"
    )
    private val BAD_CANDIDATE = setOf(
        "cover", "karaoke", "tribute", "instrumental", "nightcore", "slowed", "reverb",
        "8d", "sped", "speed"
    )

    fun normalize(raw: String): String {
        val expanded = raw
            .replace("Æ", "AE").replace("æ", "ae")
            .replace("Œ", "OE").replace("œ", "oe")
            .replace("Ø", "O").replace("ø", "o")
            .replace("Ð", "D").replace("ð", "d")
            .replace("Þ", "TH").replace("þ", "th")
            .replace("Ł", "L").replace("ł", "l")
            .replace("ß", "ss")
        val decomposed = Normalizer.normalize(expanded, Normalizer.Form.NFKD)
        val noMarks = decomposed.replace(Regex("\\p{M}+"), "")
            .lowercase(Locale.ROOT)
            .replace("&", " and ")
        return noMarks.replace(Regex("[^a-z0-9]+"), " ").trim()
    }

    private fun tokens(normalized: String): List<String> =
        if (normalized.isBlank()) emptyList() else normalized.split(' ')

    fun coreTitle(raw: String): String {
        var text = raw.replace(BRACKETED, " ")
        val dash = text.lastIndexOf(" - ")
        if (dash > 0) {
            val suffixTokens = tokens(normalize(text.substring(dash + 3)))
            if (suffixTokens.any { it in NOISE_SUFFIX } || suffixTokens.any { it.startsWith("feat") }) {
                text = text.substring(0, dash)
            }
        }
        text = text.replace(FEAT, " ")
        return normalize(text).ifBlank { normalize(raw) }
    }

    fun artistCore(raw: String): String {
        var text = raw.replace(FEAT, " ")
        val split = text.split(Regex("(?i)\\s+(?:and|&|x)\\s+|\\s*[,;]\\s*"), limit = 2)
        if (split.isNotEmpty()) text = split[0]
        return normalize(text).removePrefix("the ").trim()
    }

    fun titleScore(target: String, candidate: String): Double {
        val nt = normalize(target)
        val nc = normalize(candidate)
        if (nt.isEmpty() || nc.isEmpty()) return 0.0
        if (nt == nc) return 1.0
        val ct = coreTitle(target)
        val cc = coreTitle(candidate)
        if (ct.isNotEmpty() && ct == cc) return 0.97
        if (nt.length >= 3 && nc.length >= 3 && (nt.contains(nc) || nc.contains(nt))) return 0.9
        val tt = tokens(ct)
        val tc = tokens(cc)
        if (tt.isEmpty() || tc.isEmpty()) return 0.0
        val tSet = tt.toSet()
        val cSet = tc.toSet()
        if (tSet.all { it in cSet } || cSet.all { it in tSet }) return 0.86
        val intersection = tSet.count { it in cSet }
        val union = (tSet + cSet).size
        return 0.75 * intersection.toDouble() / union.toDouble().coerceAtLeast(1.0)
    }

    fun artistScore(target: String, candidate: String): Double {
        val at = artistCore(target)
        val ac = artistCore(candidate)
        if (at.isEmpty() || ac.isEmpty()) return 0.0
        if (at == ac) return 1.0
        if (at.length >= 3 && ac.length >= 3 && (at.contains(ac) || ac.contains(at))) return 0.9
        val tt = tokens(at).toSet()
        val tc = tokens(ac).toSet()
        if (tt.isEmpty() || tc.isEmpty()) return 0.0
        if (tt.all { it in tc } || tc.all { it in tt }) return 0.82
        val intersection = tt.count { it in tc }
        val union = (tt + tc).size
        return 0.7 * intersection.toDouble() / union.toDouble().coerceAtLeast(1.0)
    }

    fun score(
        targetTitle: String,
        targetArtist: String,
        candidateTitle: String,
        candidateArtist: String
    ): Double {
        val ts = titleScore(targetTitle, candidateTitle)
        if (ts < 0.55) return 0.0
        val targetHasArtist = normalize(targetArtist).isNotBlank()
        val candidateHasArtist = normalize(candidateArtist).isNotBlank()
        val artist = artistScore(targetArtist, candidateArtist)
        if (targetHasArtist && candidateHasArtist && artist < 0.3) return 0.0
        if (targetHasArtist && !candidateHasArtist && ts < 0.95) return 0.0
        var value = if (targetHasArtist) 0.62 * ts + 0.38 * artist else ts
        if (ts >= 0.97 && (!targetHasArtist || artist >= 0.97)) value += 0.05
        val targetTokens = tokens(normalize(targetTitle)).toSet()
        val candidateTokens = tokens(normalize(candidateTitle)).toSet()
        if (candidateTokens.any { it in BAD_CANDIDATE && it !in targetTokens }) value -= 0.18
        return value.coerceIn(0.0, 1.0)
    }

    fun acceptable(score: Double): Boolean = score >= 0.62

    fun best(targetTitle: String, targetArtist: String, candidates: List<MusicPickerSelection>): MusicMatch? {
        if (normalize(targetTitle).isBlank()) return null
        var best: MusicMatch? = null
        for (candidate in candidates) {
            val value = score(targetTitle, targetArtist, candidate.title, candidate.artist)
            if (!acceptable(value)) continue
            if (best == null || value > best.score) {
                best = MusicMatch(candidate, value)
            }
        }
        return best
    }

    fun queries(title: String, artist: String, album: String = ""): List<String> {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        val candidates = mutableListOf<String>()
        fun add(value: String) {
            if (value.isNotBlank()) candidates += value.trim()
        }
        if (cleanTitle.isNotBlank() && cleanArtist.isNotBlank()) {
            add("$cleanTitle $cleanArtist")
            add("$cleanArtist $cleanTitle")
        } else {
            add(cleanTitle)
            add(cleanArtist)
        }
        val core = coreTitle(cleanTitle)
        if (core.isNotBlank() && cleanTitle.isNotBlank()) {
            val coreDisplay = coreTitleAsWords(cleanTitle)
            if (coreDisplay.isNotBlank() && normalize(coreDisplay) != normalize(cleanTitle)) {
                if (cleanArtist.isNotBlank()) add("$coreDisplay $cleanArtist")
                add(coreDisplay)
            }
        }
        if (cleanTitle.isNotBlank()) add(cleanTitle)
        if (cleanArtist.isNotBlank() && cleanTitle.isBlank()) add(cleanArtist)
        return candidates.distinctBy { normalize(it) }
            .filter { normalize(it).isNotBlank() }
            .take(4)
    }

    private fun coreTitleAsWords(raw: String): String {
        var text = raw.replace(BRACKETED, " ")
        val dash = text.lastIndexOf(" - ")
        if (dash > 0) {
            val suffixTokens = tokens(normalize(text.substring(dash + 3)))
            if (suffixTokens.any { it in NOISE_SUFFIX } || suffixTokens.any { it.startsWith("feat") }) {
                text = text.substring(0, dash)
            }
        }
        return text.replace(FEAT, " ").replace(Regex("\\s+"), " ").trim()
    }
}
