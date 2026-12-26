// Copyright 2026 Tanmay Maind and contributors
// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import gg.neighbor.musedive.core.pairing.PairingCheck
import gg.neighbor.musedive.core.pairing.SignInPairing
import gg.neighbor.musedive.link.MuseLinkService
import gg.neighbor.musedive.link.OkHttpMuseHttp
import gg.neighbor.musedive.museDive
import gg.neighbor.musedive.pairing.verify
import gg.neighbor.musedive.ui.theme.Key
import gg.neighbor.musedive.ui.theme.SectionHeading
import gg.neighbor.musedive.ui.theme.Signal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Phone-only pairing: SDK token + Muse account email/phone code, all on this phone.
 * No computer, second phone, QR or cable. Token and code are never stored or logged;
 * only the minted pairing record is saved, encrypted, by PairingStore.
 */
@Composable
internal fun SignInPairingSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var sdkToken by remember { mutableStateOf("") }
    var contact by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var session by remember { mutableStateOf<SignInPairing?>(null) }
    var methods by remember { mutableStateOf<List<String>>(emptyList()) }
    var stage by remember { mutableStateOf(0) } // 0 = details, 1 = code, 2 = two-factor pick, 3 = two-factor code, 4 = done
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun finish(step: SignInPairing.Step) {
        when (step) {
            is SignInPairing.Step.Paired -> {
                val checked = PairingCheck.verify(step.record)
                val record = (checked as? PairingCheck.Result.Ok)?.record ?: checked.rotated ?: step.record
                val saved = withContext(Dispatchers.IO) {
                    runCatching { context.museDive.pairing.save(record) }.isSuccess
                }
                if (!saved) {
                    error = "Pairing save nahi hua. Phone storage check karke phir try karo."
                    return
                }
                MuseLinkService.instance?.restartLink()
                sdkToken = ""
                code = ""
                session = null
                stage = 4
                message = when (checked) {
                    is PairingCheck.Result.Ok -> "Ho gaya! Ye phone tumhari Muse (${checked.vmName}) se pair ho gaya."
                    else -> "Pairing save ho gaya. Link start hone par Muse se connect hoga."
                }
            }
            is SignInPairing.Step.TwoFactor -> {
                methods = step.methods
                stage = 2
                message = "Ek aur code chahiye. Method chuno:"
            }
            is SignInPairing.Step.CodeSent -> {
                stage = if (stage == 2) 3 else 1
                message = "Code bhej diya. Email/SMS check karke code yahan daalo."
            }
            is SignInPairing.Step.Failed -> error = step.reason
        }
    }

    fun run(block: suspend () -> SignInPairing.Step) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                finish(block())
            } catch (_: Exception) {
                error = "Kuch galat ho gaya. Internet check karke phir try karo."
            } finally {
                busy = false
            }
        }
    }

    SectionHeading("01", "Phone-only sign-in (computer nahi chahiye)")
    Text(
        "1) gadgets.muse.ai par SDK token banao aur yahan paste karo. " +
            "2) Apna Muse account wala email ya phone daalo. 3) Aaya hua code daalo. " +
            "Token aur code sirf isi phone me rehte hain, kahin bheje nahi jaate.",
    )
    Key(onClick = {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://gadgets.muse.ai/settings/sdk-tokens")))
        }
    }) { Text("SDK token page kholo") }

    if (stage == 4) {
        message?.let { Text(it, Modifier.padding(top = 12.dp)) }
        return
    }

    OutlinedTextField(
        value = sdkToken,
        onValueChange = { sdkToken = it; error = null },
        label = { Text("SDK token (mgst_…)") },
        singleLine = true,
        enabled = stage == 0 && !busy,
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
    OutlinedTextField(
        value = contact,
        onValueChange = { contact = it; error = null },
        label = { Text("Muse account email ya phone") },
        singleLine = true,
        enabled = stage == 0 && !busy,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
    if (stage == 0) {
        Key(fill = Signal.hero, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), onClick = {
            val nodeId = context.museDive.prefs.gadgetNodeId()
            val fresh = SignInPairing(nodeId, sdkToken.trim(), OkHttpMuseHttp())
            session = fresh
            run { fresh.sendCode(contact) }
        }) { Text(if (busy) "Code bhej raha hai…" else "Code bhejo") }
    }

    if (stage == 2) {
        methods.forEachIndexed { index, label ->
            Key(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), onClick = {
                val current = session ?: return@Key
                run { current.sendTwoFactor(index) }
            }) { Text(label) }
        }
    }

    if (stage == 1 || stage == 3) {
        OutlinedTextField(
            value = code,
            onValueChange = { code = it; error = null },
            label = { Text("Aaya hua code") },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        Key(fill = Signal.hero, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), onClick = {
            val current = session ?: return@Key
            run { if (stage == 3) current.confirmTwoFactor(code) else current.confirmCode(code) }
        }) { Text(if (busy) "Pair ho raha hai…" else "Pair karo") }
        Key(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), onClick = {
            stage = 0
            code = ""
            session = null
            message = null
            error = null
        }) { Text("Phir se shuru karo") }
    }

    message?.let { Text(it, Modifier.padding(top = 12.dp)) }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp)) }
}
