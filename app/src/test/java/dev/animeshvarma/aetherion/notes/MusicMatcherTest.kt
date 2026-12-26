package dev.animeshvarma.aetherion.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicMatcherTest {

    private fun track(title: String, artist: String): MusicPickerSelection =
        MusicPickerSelection(
            browseSessionId = "browse",
            alacornSessionId = "alacorn",
            audioAssetId = "asset-${title.hashCode()}",
            audioClusterId = "cluster",
            startTime = 0,
            duration = 30_000,
            audioApplySource = 15,
            title = title,
            artist = artist
        )

    @Test
    fun obscureSongMatchesDespitePunctuationCaseAndRemasterSuffix() {
        val targetTitle = "Ætheric (feat. Møønlight) - 2011 Remaster"
        val targetArtist = "The Sigur Rós Ensemble"
        val candidates = listOf(
            track("Aetheric", "Sigur Ros Ensemble"),
            track("Aetheric - 2011 Remaster", "Sigur Ros Ensemble"),
            track("Completely Different", "Sigur Ros Ensemble")
        )
        val match = MusicMatcher.best(targetTitle, targetArtist, candidates)
        assertNotNull(match)
        assertTrue(match!!.score >= 0.9)
        assertEquals("Aetheric", match.track.title)
    }

    @Test
    fun rejectsSameTitleCoverByDifferentArtist() {
        val targetTitle = "Obscure B-Side"
        val targetArtist = "Original Artist"
        val candidates = listOf(
            track("Obscure B-Side", "Random Cover Band"),
            track("Obscure B-Side", "Karaoke Hits"),
            track("Unrelated", "Original Artist")
        )
        assertNull(MusicMatcher.best(targetTitle, targetArtist, candidates))
    }

    @Test
    fun prefersExactTitleAndArtistOverNoiseCandidate() {
        val targetTitle = "Rare Track"
        val targetArtist = "The Artist"
        val candidates = listOf(
            track("Rare Track (Instrumental)", "The Artist"),
            track("Rare Track", "Artist"),
            track("Rare Track", "Different Person")
        )
        val match = MusicMatcher.best(targetTitle, targetArtist, candidates)
        assertNotNull(match)
        assertEquals("Rare Track", match!!.track.title)
        assertEquals("Artist", match.track.artist)
    }

    @Test
    fun queryPlanTriesTitleArtistAndCoreVariants() {
        val queries = MusicMatcher.queries(
            "Song (Radio Edit)",
            "Artist",
            "Album"
        )
        assertTrue(queries.first() == "Song (Radio Edit) Artist")
        assertTrue(queries.any { it == "Artist Song (Radio Edit)" })
        assertTrue(queries.any { it == "Song Artist" })
        assertTrue(queries.any { it == "Song" })
        assertTrue(queries.size <= 4)
    }

    @Test
    fun scoresRequireTitleMatch() {
        assertFalse(
            MusicMatcher.acceptable(
                MusicMatcher.score("Totally Different", "Artist", "Something Else", "Artist")
            )
        )
        assertEquals(0.0, MusicMatcher.score("", "Artist", "Title", "Artist"), 0.0)
    }
}
