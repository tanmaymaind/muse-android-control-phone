// Copyright 2026 Tanmay Maind and contributors
// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.pairing

import gg.neighbor.musedive.core.link.HttpReply
import gg.neighbor.musedive.core.link.HttpRequest
import gg.neighbor.musedive.core.link.MuseHttp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.runBlocking

/** Fake server only: every token and code here is made up. */
class SignInPairingTest {
    private fun fakeHttp(routes: Map<String, Pair<Int, String>>, seen: MutableList<String> = mutableListOf()) =
        MuseHttp { request: HttpRequest ->
            val path = request.url.substringAfter("api.muse.ai")
            seen += path
            routes[path]?.let { (status, body) -> HttpReply(status, body.encodeToByteArray()) }
        }

    @Test
    fun otpFlowMintsPairingRecord() = runBlocking {
        val seen = mutableListOf<String>()
        val pairing = SignInPairing(
            nodeId = "gadget-abc123",
            sdkToken = "mgst_faketoken123",
            http = fakeHttp(
                mapOf(
                    "/auth/start" to (200 to """{"access_token":"temp-session"}"""),
                    "/auth/send_otp" to (200 to """{"auth_state":"state-1","flow":"otp"}"""),
                    "/auth/confirm_otp" to (200 to """{"abra_access_token":"abra-session"}"""),
                    "/device_token/mint" to (200 to """{"access_token":"device-access","refresh_token":"device-refresh"}"""),
                ),
                seen,
            ),
        )
        assertIs<SignInPairing.Step.CodeSent>(pairing.sendCode("user@example.com"))
        val paired = assertIs<SignInPairing.Step.Paired>(pairing.confirmCode("123456"))
        assertEquals("gadget-abc123", paired.record.nodeId)
        assertEquals("device-access", paired.record.accessToken)
        assertEquals("device-refresh", paired.record.refreshToken)
        assertEquals("mgst_faketoken123", paired.record.sdkToken)
        assertEquals(
            listOf("/auth/start", "/auth/send_otp", "/auth/confirm_otp", "/device_token/mint"),
            seen,
        )
    }

    @Test
    fun wrongCodeFailsWithoutMinting() = runBlocking {
        val pairing = SignInPairing(
            nodeId = "gadget-abc123",
            sdkToken = "mgst_faketoken123",
            http = fakeHttp(
                mapOf(
                    "/auth/start" to (200 to """{"access_token":"temp-session"}"""),
                    "/auth/send_otp" to (200 to """{"auth_state":"state-1"}"""),
                    "/auth/confirm_otp" to (401 to """{"error":"bad_code"}"""),
                ),
            ),
        )
        assertIs<SignInPairing.Step.CodeSent>(pairing.sendCode("user@example.com"))
        assertIs<SignInPairing.Step.Failed>(pairing.confirmCode("000000"))
    }

    @Test
    fun badSdkTokenIsRejectedBeforeNetwork() = runBlocking {
        val pairing = SignInPairing("gadget-abc123", "nope", fakeHttp(emptyMap()))
        assertIs<SignInPairing.Step.Failed>(pairing.sendCode("user@example.com"))
    }
}
