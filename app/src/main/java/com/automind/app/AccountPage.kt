package com.ruhxmind.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ruhxmind.app.security.FirebaseAccountRepository
import kotlinx.coroutines.launch

@Composable
fun AccountPage(onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val repository = remember { FirebaseAccountRepository(context) }
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var signedIn by remember { mutableStateOf(repository.state().signedIn) }
    var verified by remember { mutableStateOf(repository.state().emailVerified) }
    var accountEmail by remember { mutableStateOf(repository.state().email.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Use an email address you control. Email verification is required before device registration.") }
    var deviceId by remember { mutableStateOf<String?>(null) }

    fun runTask(task: suspend () -> String) {
        scope.launch {
            busy = true
            message = ""
            try {
                message = task()
                val state = repository.state()
                signedIn = state.signedIn
                verified = state.emailVerified
                accountEmail = state.email.orEmpty()
            } catch (error: Exception) {
                message = error.localizedMessage ?: "The request could not be completed."
            } finally {
                busy = false
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        TextButton(onClick = onBack) { Text("← Back to dashboard") }
        Text("RUHXMIND ACCOUNT", style = androidx.compose.material3.MaterialTheme.typography.labelLarge)
        Text("Account & device security", style = androidx.compose.material3.MaterialTheme.typography.headlineSmall)
        Card(colors = CardDefaults.cardColors(containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surface)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!signedIn) {
                    OutlinedTextField(email, { email = it }, label = { Text("Email address") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(password, { password = it }, label = { Text("Password (minimum 8 characters)") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                    Button(enabled = !busy, onClick = {
                        runTask { repository.register(email, password); "Account created. Check your inbox and verify your email, then sign in." }
                    }, modifier = Modifier.fillMaxWidth()) { Text("Create account") }
                    OutlinedButton(enabled = !busy, onClick = {
                        runTask { repository.signIn(email, password); "Signed in. Check email verification before registering this device." }
                    }, modifier = Modifier.fillMaxWidth()) { Text("Sign in") }
                } else {
                    Text("Signed in as $accountEmail")
                    Text(if (verified) "Email verified" else "Email verification required")
                    if (!verified) {
                        Button(enabled = !busy, onClick = {
                            runTask { repository.resendVerification(); "Verification email requested. Open the message, verify, then return and refresh status." }
                        }, modifier = Modifier.fillMaxWidth()) { Text("Resend verification email") }
                        OutlinedButton(enabled = !busy, onClick = {
                            runTask { if (repository.refreshVerification()) "Email verified. You can register this device." else "Email is not verified yet. Open the verification email first." }
                        }, modifier = Modifier.fillMaxWidth()) { Text("Refresh verification status") }
                    } else {
                        Button(enabled = !busy, onClick = {
                            runTask { deviceId = repository.registerCurrentDevice(); "This device is registered to your account. Device ID: $deviceId" }
                        }, modifier = Modifier.fillMaxWidth()) { Text("Register this device") }
                    }
                    TextButton(enabled = !busy, onClick = {
                        runTask { repository.signOut(); deviceId = null; "Signed out. This device's local protection settings remain on this phone." }
                    }) { Text("Sign out") }
                }
                if (busy) CircularProgressIndicator()
                Text(message, style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
            }
        }
        Text("Privacy: account registration stores your email in Firebase Authentication. Device registration stores a random app-scoped device ID, app version and Android SDK level under your account. It does not upload IMEI, SIM identifiers, contacts or location.")
        Text("Account deletion and remote device unlinking are not available in this initial account screen. Complete those flows before production launch.")
    }
}
