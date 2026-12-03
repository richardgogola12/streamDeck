package sk.streamdeck.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import sk.streamdeck.app.MainViewModel
import sk.streamdeck.app.UiState
import sk.streamdeck.app.security.BiometricAuth

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(vm: MainViewModel, state: UiState, activity: FragmentActivity) {
    var register by rememberSaveable { mutableStateOf(false) }
    var login by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var password2 by rememberSaveable { mutableStateOf("") }
    var showPass by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }
    var serverDialog by remember { mutableStateOf(false) }
    val bioAvailable = remember { BiometricAuth.isAvailable(activity) }

    // automatická ponuka odtlačku pri štarte
    LaunchedEffect(Unit) {
        if (state.bioEnabled && bioAvailable) vm.biometricLogin(activity)
    }

    Scaffold(
        topBar = {
            TopAppBar(title = {}, actions = {
                IconButton(onClick = { serverDialog = true }) { Icon(Icons.Filled.Settings, "Server") }
            })
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp).imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Filled.Apps, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
            Text("StreamDeck", style = MaterialTheme.typography.headlineMedium)
            Text(if (register) "Vytvor si účet" else "Prihlás sa do svojho účtu", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(24.dp))

            val passTransform = if (showPass) VisualTransformation.None else PasswordVisualTransformation()
            val eye = @Composable {
                IconButton(onClick = { showPass = !showPass }) {
                    Icon(if (showPass) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, "Zobraziť heslo")
                }
            }

            if (register) {
                OutlinedTextField(email, { email = it }, label = { Text("E-mail") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next))
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(username, { username = it }, label = { Text("Používateľské meno") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            } else {
                OutlinedTextField(login, { login = it }, label = { Text("E-mail alebo meno") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next))
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(password, { password = it }, label = { Text("Heslo") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                visualTransformation = passTransform, trailingIcon = eye,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            if (register) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(password2, { password2 = it }, label = { Text("Heslo znova") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = passTransform, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            }

            val err = localError ?: state.error
            if (err != null) {
                Spacer(Modifier.height(12.dp))
                Text(err, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = {
                    localError = null
                    vm.clearMessages()
                    if (register) {
                        when {
                            password.length < 8 -> localError = "Heslo musí mať aspoň 8 znakov"
                            password != password2 -> localError = "Heslá sa nezhodujú"
                            else -> vm.register(email.trim(), username.trim(), password)
                        }
                    } else vm.login(login.trim(), password)
                },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                if (state.busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                else Text(if (register) "Registrovať" else "Prihlásiť sa")
            }
            if (!register && state.bioEnabled && bioAvailable) {
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = { vm.biometricLogin(activity) }, modifier = Modifier.fillMaxWidth().height(52.dp), enabled = !state.busy) {
                    Icon(Icons.Filled.Fingerprint, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Prihlásiť odtlačkom prsta")
                }
            }
            Spacer(Modifier.height(12.dp))
            TextButton(onClick = { register = !register; localError = null; vm.clearMessages() }) {
                Text(if (register) "Už máš účet? Prihlás sa" else "Nemáš účet? Zaregistruj sa")
            }
        }
    }

    if (serverDialog) {
        var url by remember { mutableStateOf(vm.prefs.apiBaseUrl) }
        AlertDialog(
            onDismissRequest = { serverDialog = false },
            title = { Text("Adresa servera API") },
            text = {
                OutlinedTextField(url, { url = it }, label = { Text("https://domena.sk/api/index.php") }, singleLine = true)
            },
            confirmButton = { TextButton(onClick = { vm.setApiUrl(url); serverDialog = false }) { Text("Uložiť") } },
            dismissButton = { TextButton(onClick = { serverDialog = false }) { Text("Zrušiť") } },
        )
    }
}
