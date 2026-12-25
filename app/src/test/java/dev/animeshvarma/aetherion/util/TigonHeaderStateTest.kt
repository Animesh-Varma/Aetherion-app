package dev.animeshvarma.aetherion.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TigonHeaderStateTest {

    @Test
    fun appNetSessionIdsUseCapturedFormatsAndRotateNidOnNetworkChange() {
        var counter = 0
        var tag = "Wifi"
        val state = TigonHeaderState(
            randomBytes = { size -> ByteArray(size) { index -> (++counter + index).toByte() } },
            networkTagProvider = { tag }
        )

        val sid = state.appNetSessionSid()
        val nid = state.appNetSessionNid()
        assertEquals(32, sid.length)
        assertTrue(Regex("[0-9a-f]{32}").matches(sid))
        assertTrue(Regex("[0-9a-f]{32},Wifi").matches(nid))
        assertEquals(sid, state.appNetSessionSid())
        assertEquals(nid, state.appNetSessionNid())

        tag = "Cell"
        val rotatedNid = state.appNetSessionNid()
        assertTrue(Regex("[0-9a-f]{32},Cell").matches(rotatedNid))
        assertNotEquals(nid, rotatedNid)
        assertEquals(sid, state.appNetSessionSid())
    }

    @Test
    fun sessionIdAndPrivateUseStandardBase64Grammar() {
        var counter = 0
        val state = TigonHeaderState(
            randomBytes = { size -> ByteArray(size) { index -> (++counter + index).toByte() } }
        )

        val sessionId = state.fbSessionId()
        val private = state.fbSessionPrivate()
        assertEquals(32, sessionId.length)
        assertTrue(Regex("nid=[A-Za-z0-9+/]{12};nc=\\d;fc=\\d;bc=\\d;").matches(sessionId))
        assertEquals(12, private.length)
        assertTrue(Regex("[A-Za-z0-9+/]{12}").matches(private))
        assertEquals(sessionId, state.fbSessionId())
        assertEquals(private, state.fbSessionPrivate())
        assertNotEquals(sessionId.substringAfter("nid=").substringBefore(";"), private)
    }

    @Test
    fun triggeredLifecycleCountersStaySingleDigit() {
        val state = TigonHeaderState(
            randomBytes = { size -> ByteArray(size) { 1 } }
        )
        repeat(10) {
            state.onNetworkChange()
            state.onForeground()
            state.onBackground()
        }
        val sessionId = state.fbSessionId()
        assertTrue(Regex("nid=[A-Za-z0-9+/]{12};nc=9;fc=9;bc=9;").matches(sessionId))
    }

    @Test
    fun directFlowCountersRotateInnerNidOnNetworkChangeAndKeepPrivateStable() {
        var counter = 0
        val state = TigonHeaderState(
            randomBytes = { size -> ByteArray(size) { index -> (++counter + index).toByte() } }
        )

        // Process-start network binding + initial foreground produces captured (1,1,0).
        state.onNetworkChange()
        state.onForeground()
        val first = state.fbSessionId()
        val privateValue = state.fbSessionPrivate()
        val outerSid = state.appNetSessionSid()
        val outerNid = state.appNetSessionNid()
        assertTrue(Regex("nid=[A-Za-z0-9+/]{12};nc=1;fc=1;bc=0;").matches(first))
        val innerFirst = first.substringAfter("nid=").substringBefore(";")

        state.onNetworkChange()
        val afterNetwork = state.fbSessionId()
        val innerAfter = afterNetwork.substringAfter("nid=").substringBefore(";")
        assertTrue(Regex("nid=[A-Za-z0-9+/]{12};nc=2;fc=1;bc=0;").matches(afterNetwork))
        assertNotEquals(innerFirst, innerAfter)
        assertEquals(outerSid, state.appNetSessionSid())
        assertNotEquals(outerNid, state.appNetSessionNid())
        assertEquals(privateValue, state.fbSessionPrivate())

        state.onBackground()
        assertTrue(Regex("nid=[A-Za-z0-9+/]{12};nc=2;fc=1;bc=1;").matches(state.fbSessionId()))
        assertEquals(privateValue, state.fbSessionPrivate())

        state.onForeground()
        assertTrue(Regex("nid=[A-Za-z0-9+/]{12};nc=2;fc=2;bc=1;").matches(state.fbSessionId()))
        assertEquals(privateValue, state.fbSessionPrivate())
    }

    @Test
    fun connectionUuidIsUniquePerHostAndStableForHost() {
        var counter = 0
        val state = TigonHeaderState(
            randomBytes = { size -> ByteArray(size) { index -> (++counter + index).toByte() } }
        )
        val instagram = state.connUuidForHost("i.instagram.com")
        val graph = state.connUuidForHost("graph.instagram.com")
        val upper = state.connUuidForHost("I.INSTAGRAM.COM")

        assertTrue(Regex("[0-9a-f]{32}").matches(instagram))
        assertTrue(Regex("[0-9a-f]{32}").matches(graph))
        assertEquals(instagram, upper)
        assertNotEquals(instagram, graph)
    }

    @Test
    fun firstPartyHostFilterAllowsInstagramAndFacebookOnly() {
        assertTrue(TigonHeaderState.isFirstPartyHost("i.instagram.com"))
        assertTrue(TigonHeaderState.isFirstPartyHost("graph.instagram.com"))
        assertTrue(TigonHeaderState.isFirstPartyHost("instagram.com"))
        assertTrue(TigonHeaderState.isFirstPartyHost("www.facebook.com"))
        assertFalse(TigonHeaderState.isFirstPartyHost("scontent.cdninstagram.com"))
        assertFalse(TigonHeaderState.isFirstPartyHost("example.com"))
    }
}
