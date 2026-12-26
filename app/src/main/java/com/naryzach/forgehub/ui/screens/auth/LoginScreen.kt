package com.naryzach.forgehub.ui.screens.auth

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.naryzach.forgehub.data.api.ForgejoApiClient
import com.naryzach.forgehub.ui.components.ErrorCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(viewModel: LoginViewModel, onDone: () -> Unit, onBack: (() -> Unit)?) {
    val server = viewModel.server
    LaunchedEffect(viewModel.isDone) { if (viewModel.isDone) onDone() }
    BackHandler(enabled = server != null) { viewModel.changeServer() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (server == null) "Add a server" else "Sign in") },
                navigationIcon = {
                    val back = if (server != null) viewModel::changeServer else onBack
                    if (back != null) {
                        IconButton(onClick = { back() }) { Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier.widthIn(max = 520.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (server == null) AddressStep(viewModel) else SignInStep(viewModel, server)
            }
        }
    }
}

@Composable
private fun AddressStep(viewModel: LoginViewModel) {
    Icon(
        imageVector = Icons.Default.Dns,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp).size(56.dp)
    )
    Text(
        text = "Where are your repositories?",
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
    Text(
        text = "ForgeHub works with your own Forgejo or Gitea server, and with Codeberg.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
    )
    OutlinedTextField(
        value = viewModel.address,
        onValueChange = { viewModel.address = it; viewModel.clearError() },
        label = { Text("Address of the server") },
        placeholder = { Text("git.example.com") },
        leadingIcon = { Icon(imageVector = Icons.Default.Public, contentDescription = null) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { viewModel.connect() }),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    )
    SuggestionChip(onClick = { viewModel.address = "https://codeberg.org"; viewModel.clearError() }, label = { Text("codeberg.org") })
    viewModel.error?.let { ErrorCard(it) }
    BigButton("Continue", viewModel.isBusy, onClick = viewModel::connect)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SignInStep(viewModel: LoginViewModel, server: String) {
    var withToken by rememberSaveable { mutableStateOf(false) }
    Text(text = server.substringAfter("://"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    if (viewModel.version.isNotEmpty()) {
        Text(text = "Version ${viewModel.version}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (server.startsWith("http://")) {
        Text(
            text = "This connection is not encrypted. That is fine inside a VPN or at home, but not over the internet.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
    }
    PrimaryTabRow(selectedTabIndex = if (withToken) 1 else 0, containerColor = MaterialTheme.colorScheme.background) {
        Tab(selected = !withToken, onClick = { withToken = false; viewModel.clearError() }, text = { Text("Password") })
        Tab(selected = withToken, onClick = { withToken = true; viewModel.clearError() }, text = { Text("Token") })
    }
    if (withToken) TokenForm(viewModel, server) else PasswordForm(viewModel)
}

@Composable
private fun PasswordForm(viewModel: LoginViewModel) {
    val signIn = { viewModel.signIn(Build.MODEL ?: "Android") }
    OutlinedTextField(
        value = viewModel.username,
        onValueChange = { viewModel.username = it; viewModel.clearError() },
        label = { Text("User name") },
        leadingIcon = { Icon(imageVector = Icons.Default.Person, contentDescription = null) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    )
    SecretField("Password", Icons.Default.Lock, viewModel.password, onDone = signIn) { viewModel.password = it; viewModel.clearError() }
    if (viewModel.needsCode) {
        OutlinedTextField(
            value = viewModel.code,
            onValueChange = { viewModel.code = it; viewModel.clearError() },
            label = { Text("Code of your authenticator app") },
            leadingIcon = { Icon(imageVector = Icons.Default.Security, contentDescription = null) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { signIn() }),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        )
    }
    Hint("Your server makes a token for this app that can only read. ForgeHub does not keep the password.")
    viewModel.error?.let { ErrorCard(it) }
    BigButton("Sign in", viewModel.isBusy, onClick = signIn)
}

@Composable
private fun TokenForm(viewModel: LoginViewModel, server: String) {
    val uriHandler = LocalUriHandler.current
    Hint(
        "Make a token on the page of your server, under Applications. " +
            "It needs these rights: ${ForgejoApiClient.SCOPES.joinToString(", ")}."
    )
    OutlinedButton(
        onClick = { uriHandler.openUri("$server/user/settings/applications") },
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(imageVector = Icons.Default.OpenInBrowser, contentDescription = null)
        Text(text = "Open this page in the browser", modifier = Modifier.padding(start = 8.dp))
    }
    SecretField("Token", Icons.Default.Key, viewModel.token, onDone = viewModel::useToken) { viewModel.token = it; viewModel.clearError() }
    viewModel.error?.let { ErrorCard(it) }
    BigButton("Sign in with the token", viewModel.isBusy, onClick = viewModel::useToken)
}

@Composable
private fun Hint(text: String) = Text(text = text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun SecretField(label: String, icon: ImageVector, value: String, onDone: () -> Unit, onChange: (String) -> Unit) {
    var isVisible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        leadingIcon = { Icon(imageVector = icon, contentDescription = null) },
        trailingIcon = {
            IconButton(onClick = { isVisible = !isVisible }) {
                Icon(
                    imageVector = if (isVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    contentDescription = if (isVisible) "Hide" else "Show"
                )
            }
        },
        visualTransformation = if (isVisible) VisualTransformation.None else PasswordVisualTransformation(),
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { onDone() }),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun BigButton(text: String, isBusy: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = !isBusy,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 50.dp)
    ) {
        if (isBusy) {
            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
        } else {
            Text(text = text, fontWeight = FontWeight.Bold)
        }
    }
}
