package dev.animeshvarma.aetherion.util

import okhttp3.Headers

object CookieParser {

    data class IgSession(
        val sessionId: String,
        val dsUserId: String,
        val rur: String
    )

    data class CookieState(
        val sessionId: String = "",
        val dsUserId: String = "",
        val rur: String = "",
        val mid: String = "",
        val csrfToken: String = "",
        val igDid: String = ""
    )

    fun extract(headers: Headers): CookieState {
        var sessionId = ""
        var dsUserId = ""
        var rur = ""
        var mid = ""
        var csrfToken = ""
        var igDid = ""
        for (raw in headers.values("Set-Cookie")) {
            val parts = raw.split(";")
            val nameValue = parts.firstOrNull()?.trim() ?: continue
            val eqIdx = nameValue.indexOf('=')
            if (eqIdx <= 0) continue
            val name = nameValue.substring(0, eqIdx).trim()
            val value = nameValue.substring(eqIdx + 1).trim().trim('"')
            if (value.isBlank()) continue
            when (name) {
                "sessionid" -> sessionId = value
                "ds_user_id" -> dsUserId = value
                "rur" -> rur = value
                "mid" -> mid = value
                "csrftoken" -> csrfToken = value
                "ig_did" -> igDid = value
            }
        }
        return CookieState(sessionId, dsUserId, rur, mid, csrfToken, igDid)
    }

    fun extractSession(headers: Headers): IgSession? {
        val state = extract(headers)
        if (state.sessionId.isBlank()) return null
        return IgSession(state.sessionId, state.dsUserId, state.rur)
    }
}
