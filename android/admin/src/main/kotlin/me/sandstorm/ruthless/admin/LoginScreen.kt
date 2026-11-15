package me.sandstorm.ruthless.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.sandstorm.ruthless.admin.net.LoginResult
import me.sandstorm.ruthless.admin.net.Session
import me.sandstorm.ruthless.admin.ui.LocalAdmin

/** Server URL and the admin password. The Server answers with a token, which the app keeps. */
@Composable
fun LoginScreen() {
    val app = LocalAdmin.current
    val scope = rememberCoroutineScope()
    var server by remember { mutableStateOf(app.session.serverUrl) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun submit() {
        if (busy) return
        val url = Session.normalizeUrl(server)
        if (url.isEmpty() || password.isEmpty()) {
            error = "Enter the Server address and the password."
            return
        }
        busy = true
        error = null
        scope.launch {
            when (val r = app.client.login(url, password)) {
                is LoginResult.Ok -> app.session.signIn(url, r.token)
                LoginResult.WrongPassword -> error = "Wrong password."
                is LoginResult.Locked -> error = "Too many wrong passwords. Try again in ${(r.retryAfterMs / 60_000).coerceAtLeast(1)} min."
                LoginResult.NeedsSetup -> error = "This Server has no password yet. Open the panel in a browser to set it up."
                is LoginResult.Failed -> error = r.message
            }
            busy = false
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Spacer(Modifier.height(48.dp))
            Text("Ruthless", style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.primary)
            Text("Sign in to your Server", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 32.dp))
            OutlinedTextField(
                value = server, onValueChange = { server = it }, label = { Text("Server address") }, placeholder = { Text("10.0.0.5:3010") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = password, onValueChange = { password = it }, label = { Text("Password") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(),
            )
            if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp).widthIn(max = 420.dp))
            Spacer(Modifier.height(24.dp))
            Button(onClick = ::submit, enabled = !busy, modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().height(56.dp)) { Text(if (busy) "Signing in…" else "Sign in") }
        }
    }
}
