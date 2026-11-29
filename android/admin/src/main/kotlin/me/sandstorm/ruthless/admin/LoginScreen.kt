package me.sandstorm.ruthless.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.ui.text.font.FontWeight
import me.sandstorm.ruthless.admin.ui.Blob
import me.sandstorm.ruthless.admin.ui.ExButton
import me.sandstorm.ruthless.admin.ui.ExpressiveCard
import me.sandstorm.ruthless.admin.ui.rememberTurn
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
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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

    val turn = rememberTurn(50)
    val scheme = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize(), color = scheme.surface) {
        Box(Modifier.fillMaxSize()) {
            // Big shapes turning behind everything, the same family as the page headers.
            Blob(MaterialShapes.Cookie12Sided, 520.dp, scheme.primaryContainer, Alignment.TopStart, (-180).dp, (-170).dp, turn)
            Blob(MaterialShapes.Sunny, 360.dp, scheme.tertiaryContainer, Alignment.BottomEnd, 110.dp, 130.dp, -turn * 0.8f)
            Blob(MaterialShapes.Flower, 220.dp, scheme.secondaryContainer, Alignment.TopEnd, 60.dp, 150.dp, turn * 1.4f)
            Column(
                Modifier.safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp).fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("Ruthless", style = MaterialTheme.typography.displayLargeEmphasized, fontWeight = FontWeight.Black, color = scheme.onPrimaryContainer)
                Text("Sign in to your Server", style = MaterialTheme.typography.titleLargeEmphasized, color = scheme.onPrimaryContainer.copy(alpha = 0.85f), modifier = Modifier.padding(top = 4.dp, bottom = 28.dp))
                ExpressiveCard(Modifier.widthIn(max = 460.dp).fillMaxWidth(), corner = 40.dp, contentPadding = PaddingValues(24.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = server, onValueChange = { server = it }, label = { Text("Server address") }, placeholder = { Text("10.0.0.5:3010") },
                            singleLine = true, shape = RoundedCornerShape(24.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = password, onValueChange = { password = it }, label = { Text("Password") }, singleLine = true, shape = RoundedCornerShape(24.dp),
                            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(),
                        )
                        if (error != null) Text(error!!, color = scheme.error, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(4.dp))
                        ExButton(onClick = ::submit, enabled = !busy, modifier = Modifier.fillMaxWidth().height(64.dp)) {
                            if (busy) LoadingIndicator(Modifier.size(32.dp)) else Text("Sign in", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
