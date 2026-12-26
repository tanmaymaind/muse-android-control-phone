// Phone-only sign-in pairing, adapted from android-muse-launcher's hatch_login.py
// (https://github.com/0xConnorRhodes/android-muse-launcher, MIT License), itself adapted
// from hatch-login (Apache License 2.0). Not a verbatim copy. See NOTICE.
// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.pairing

import gg.neighbor.musedive.core.link.HttpRequest
import gg.neighbor.musedive.core.link.MuseHttp
import gg.neighbor.musedive.core.muse.MuseBleConstants
import gg.neighbor.musedive.core.muse.MuseJson
import gg.neighbor.musedive.core.muse.MusePairingRecord
import gg.neighbor.musedive.core.muse.obj
import gg.neighbor.musedive.core.muse.string
import java.util.UUID
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Pair this phone with the owner's Muse without a computer or second phone:
 * SDK token + Muse account email/phone one-time code, entered only on this phone.
 *
 * Endpoint sequence (same as android-muse-launcher):
 *   POST /auth/start, /auth/send_otp, /auth/confirm_otp,
 *   /auth/two_factor/send_code + /auth/two_factor when required,
 *   /device_token/mint (abra_access_token, then frl_access_token).
 *
 * The contact, codes and session tokens live only in this object's memory and are
 * never logged or written. Only the minted device tokens leave, inside the
 * [MusePairingRecord] the caller stores encrypted.
 */
class SignInPairing(
    private val nodeId: String,
    private val sdkToken: String,
    private val http: MuseHttp,
    private val apiBase: String = MuseBleConstants.DEFAULT_API_BASE,
) {
    sealed class Step {
        data object CodeSent : Step()
        data class TwoFactor(val methods: List<String>) : Step()
        data class Paired(val record: MusePairingRecord) : Step()
        data class Failed(val reason: String) : Step()
    }

    private val waterfallId = UUID.randomUUID().toString()
    private var tempToken: String? = null
    private var authState: String? = null
    private var twoFactorState: String? = null
    private var methods: List<JsonObject> = emptyList()
    private var methodId: String? = null
    private var credentials: JsonObject? = null

    private suspend fun post(path: String, body: JsonObject, token: String? = null): Pair<Int, JsonObject?>? {
        val headers = mutableListOf(
            "Content-Type" to "application/json",
            "X-API-Version" to "1.0.0",
            "User-Agent" to "muse-android-control-phone/0.1",
        )
        if (token != null) headers += "Authorization" to "Bearer $token"
        val reply = http.send(
            HttpRequest("POST", apiBase.trimEnd('/') + path, headers, MuseJson.sorted(body).encodeToByteArray()),
        ) ?: return null
        return reply.status to MuseJson.parseObject(reply.body)
    }

    private fun body(vararg fields: Pair<String, String>): JsonObject = buildJsonObject {
        fields.forEach { (key, value) -> put(key, JsonPrimitive(value)) }
        put("device_id", JsonPrimitive(nodeId))
        put("waterfall_id", JsonPrimitive(waterfallId))
    }

    /** Start the session and send the one-time code to [contact] (email or phone). */
    suspend fun sendCode(contact: String): Step {
        val trimmed = contact.trim()
        if (trimmed.isEmpty()) return Step.Failed("Email ya phone number daalo.")
        if (!PairingResponder.looksLikeSdkToken(sdkToken)) return Step.Failed("SDK token galat lag raha hai. gadgets.muse.ai se phir copy karo.")
        val start = post("/auth/start", body()) ?: return Step.Failed("Network nahi mila. Internet check karke phir try karo.")
        val token = start.second?.string("temp_token") ?: start.second?.string("access_token")
        if (start.first !in 200..299 || token.isNullOrEmpty()) {
            return Step.Failed("Sign-in shuru nahi hua (HTTP ${start.first}). Thodi der baad phir try karo.")
        }
        tempToken = token
        val sent = post("/auth/send_otp", body("contact_point" to trimmed), token)
            ?: return Step.Failed("Network nahi mila. Internet check karke phir try karo.")
        val state = sent.second?.string("auth_state")
        if (sent.first !in 200..299 || state.isNullOrEmpty()) {
            return Step.Failed("Code nahi bheja gaya (HTTP ${sent.first}). Email/phone check karo.")
        }
        authState = state
        return Step.CodeSent
    }

    /** Confirm the one-time code. Returns Paired, TwoFactor (pick a method), or Failed. */
    suspend fun confirmCode(code: String): Step {
        val state = authState ?: return Step.Failed("Pehle code bhejo.")
        val reply = post(
            "/auth/confirm_otp",
            body("auth_state" to state, "otp_code" to code.trim()),
            tempToken,
        ) ?: return Step.Failed("Network nahi mila. Internet check karke phir try karo.")
        val data = reply.second
        if (data?.get("two_factor_required")?.toString() == "true") {
            val list = (data["two_factor_methods"] as? JsonArray)
                ?.mapNotNull { it as? JsonObject } ?: emptyList()
            val tfState = data.string("two_factor_state")
            if (list.isEmpty() || tfState.isNullOrEmpty()) return Step.Failed("Two-factor setup samajh nahi aaya.")
            methods = list
            twoFactorState = tfState
            return Step.TwoFactor(list.map { it.string("name") ?: it.string("method_id") ?: "?" })
        }
        if (reply.first !in 200..299 || data == null || !capture(data)) {
            return Step.Failed("Code galat hai ya expire ho gaya (HTTP ${reply.first}). Naya code bhejo.")
        }
        return mint()
    }

    suspend fun sendTwoFactor(index: Int): Step {
        val method = methods.getOrNull(index) ?: return Step.Failed("Method chuno.")
        val id = method.string("method_id") ?: return Step.Failed("Method samajh nahi aaya.")
        methodId = id
        val reply = post(
            "/auth/two_factor/send_code",
            body("method_id" to id, "two_factor_state" to (twoFactorState ?: "")),
            tempToken,
        ) ?: return Step.Failed("Network nahi mila. Internet check karke phir try karo.")
        return if (reply.first in 200..299) Step.CodeSent
        else Step.Failed("Two-factor code nahi bheja gaya (HTTP ${reply.first}).")
    }

    suspend fun confirmTwoFactor(code: String): Step {
        val reply = post(
            "/auth/two_factor",
            body(
                "code" to code.trim(),
                "method_id" to (methodId ?: ""),
                "two_factor_state" to (twoFactorState ?: ""),
            ),
            tempToken,
        ) ?: return Step.Failed("Network nahi mila. Internet check karke phir try karo.")
        val data = reply.second
        if (reply.first !in 200..299 || data == null || !capture(data)) {
            return Step.Failed("Two-factor code galat hai (HTTP ${reply.first}).")
        }
        return mint()
    }

    private fun capture(data: JsonObject): Boolean {
        if (data.string("abra_access_token").isNullOrEmpty() &&
            data.string("frl_access_token").isNullOrEmpty()
        ) return false
        credentials = data
        return true
    }

    private suspend fun mint(): Step {
        val data = credentials ?: return Step.Failed("Sign-in adhoora hai. Phir se shuru karo.")
        val candidates = listOfNotNull(
            data.string("abra_access_token")?.takeIf { it.isNotEmpty() },
            data.string("frl_access_token")?.takeIf { it.isNotEmpty() },
        )
        var lastStatus = 0
        for (sessionToken in candidates) {
            val reply = post(
                "/device_token/mint",
                buildJsonObject {
                    put("device_id", JsonPrimitive(nodeId))
                    put("sdk_token", JsonPrimitive(sdkToken.trim()))
                },
                sessionToken,
            ) ?: return Step.Failed("Network nahi mila. Internet check karke phir try karo.")
            lastStatus = reply.first
            if (reply.first == 401) continue
            var minted = reply.second
            minted?.obj("payload")?.let { minted = it }
            val access = minted?.string("access_token")
            val refresh = minted?.string("refresh_token")
            if (reply.first in 200..299 && !access.isNullOrEmpty() && !refresh.isNullOrEmpty()) {
                credentials = null
                tempToken = null
                return Step.Paired(
                    MusePairingRecord(
                        nodeId = nodeId,
                        accessToken = access,
                        refreshToken = refresh,
                        username = "",
                        apiUrl = "",
                        apiUrlV2 = apiBase,
                        noiseHost = MuseBleConstants.DEFAULT_NOISE_HOST,
                        sdkToken = sdkToken.trim(),
                    ),
                )
            }
            return Step.Failed("Pairing token nahi mila (HTTP ${reply.first}). SDK token check karo.")
        }
        return Step.Failed("Pairing token nahi mila (HTTP $lastStatus). SDK token check karo.")
    }

    companion object {
        /** Stable gadget node id for this install, same shape as BLE pairing (`gadget-xxxxxx`). */
        fun newNodeId(): String = "gadget-%06x".format(kotlin.random.Random.nextInt(0x1000000))
    }
}
