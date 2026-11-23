package com.naryzach.forgehub.ui.screens.auth

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.naryzach.forgehub.data.api.ForgejoApiClient
import com.naryzach.forgehub.data.storage.AuthPreferences
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    authPrefs: AuthPreferences,
    onLoginSuccess: () -> Unit,
    onBack: (() -> Unit)? = null
) {
    var serverUrl by remember { mutableStateOf("") }
    var isCheckingServer by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showAuthDialog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Connect Forgejo Server") },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 24.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Default.Dns,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(56.dp)
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Add Forgejo Server",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
            )

            Text(
                text = "Enter your self-hosted Forgejo, Gitea, or Codeberg URL",
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )

            Spacer(modifier = Modifier.height(28.dp))

            // Server URL Input (No hardcoded URL)
            OutlinedTextField(
                value = serverUrl,
                onValueChange = { serverUrl = it; errorMessage = null },
                label = { Text("Server URL") },
                placeholder = { Text("https://forgejo.yourdomain.com") },
                leadingIcon = {
                    Icon(imageVector = Icons.Default.Public, contentDescription = null)
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp)
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Quick suggestion chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SuggestionChip(
                    onClick = { serverUrl = "https://codeberg.org" },
                    label = { Text("Codeberg.org") }
                )
            }

            if (errorMessage != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = errorMessage ?: "",
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = {
                    var cleanUrl = serverUrl.trim().trimEnd('/')
                    if (cleanUrl.isBlank()) {
                        errorMessage = "Please enter your server URL."
                        return@Button
                    }
                    if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
                        cleanUrl = "https://$cleanUrl"
                    }
                    serverUrl = cleanUrl

                    isCheckingServer = true
                    errorMessage = null

                    scope.launch {
                        val client = ForgejoApiClient(cleanUrl, "")
                        val health = client.checkServerHealth()
                        isCheckingServer = false

                        health.onSuccess {
                            showAuthDialog = true
                        }.onFailure { ex ->
                            errorMessage = "Cannot reach Forgejo server at $cleanUrl: ${ex.localizedMessage ?: "Connection error"}"
                        }
                    }
                },
                enabled = !isCheckingServer,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                if (isCheckingServer) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Icon(imageVector = Icons.AutoMirrored.Filled.Login, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Connect & Sign In",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }
        }
    }

    if (showAuthDialog) {
        val normalizedUrl = serverUrl.trim().trimEnd('/')
        AuthPopupDialog(
            serverUrl = normalizedUrl,
            onDismiss = { showAuthDialog = false },
            onAuthSuccess = { token, username ->
                scope.launch {
                    val client = ForgejoApiClient(normalizedUrl, token)
                    val userRes = client.getCurrentUser()
                    val fullName = userRes.getOrNull()?.fullName
                    val avatarUrl = userRes.getOrNull()?.avatarUrl

                    authPrefs.addOrUpdateAccount(
                        serverUrl = normalizedUrl,
                        token = token,
                        username = username,
                        fullName = fullName,
                        avatarUrl = avatarUrl
                    )
                    showAuthDialog = false
                    onLoginSuccess()
                }
            }
        )
    }
}


@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuthPopupDialog(
    serverUrl: String,
    onDismiss: () -> Unit,
    onAuthSuccess: (token: String, username: String) -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.85f),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Sign in to Forgejo",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = serverUrl.removePrefix("https://").removePrefix("http://"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Close")
                    }
                }

                PrimaryTabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("Sign In", style = MaterialTheme.typography.labelMedium) }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("Web Login", style = MaterialTheme.typography.labelMedium) }
                    )
                    Tab(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        text = { Text("Manual Token", style = MaterialTheme.typography.labelMedium) }
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    when (selectedTab) {
                        0 -> AutoSignInTab(serverUrl = serverUrl, onAuthSuccess = onAuthSuccess)
                        1 -> WebLoginTab(serverUrl = serverUrl, onAuthSuccess = onAuthSuccess)
                        2 -> ManualTokenTab(serverUrl = serverUrl, onAuthSuccess = onAuthSuccess)
                    }
                }
            }
        }
    }
}

@Composable
fun AutoSignInTab(
    serverUrl: String,
    onAuthSuccess: (token: String, username: String) -> Unit
) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var otp by remember { mutableStateOf("") }
    var showOtp by remember { mutableStateOf(false) }
    var allPermissions by remember { mutableStateOf(true) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Generate Token from Credentials",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
        )
        Text(
            text = "Enter your username and password. ForgeHub will securely sign in, automatically generate a Personal Access Token with the required permissions, and connect instantly.",
            style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
        )

        OutlinedTextField(
            value = username,
            onValueChange = { username = it; errorMessage = null },
            label = { Text("Username") },
            leadingIcon = { Icon(imageVector = Icons.Default.Person, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp)
        )

        OutlinedTextField(
            value = password,
            onValueChange = { password = it; errorMessage = null },
            label = { Text("Password") },
            leadingIcon = { Icon(imageVector = Icons.Default.Key, contentDescription = null) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp)
        )

        if (showOtp) {
            OutlinedTextField(
                value = otp,
                onValueChange = { otp = it },
                label = { Text("2FA / TOTP Code (Optional)") },
                leadingIcon = { Icon(imageVector = Icons.Default.Security, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp)
            )
        } else {
            TextButton(
                onClick = { showOtp = true },
                contentPadding = PaddingValues(0.dp)
            ) {
                Text("+ Add 2FA / OTP Code", style = MaterialTheme.typography.labelSmall)
            }
        }

        // Permissions Selector
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
            shape = RoundedCornerShape(8.dp)
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = "Requested Token Scopes:",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = allPermissions,
                        onCheckedChange = { allPermissions = it }
                    )
                    Text(
                        text = if (allPermissions) "All Scopes (repository, user, issue, notification)" else "Minimal (read:repository, read:user, read:issue)",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        if (errorMessage != null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = errorMessage ?: "",
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Button(
            onClick = {
                if (username.isBlank() || password.isBlank()) {
                    errorMessage = "Please enter both username and password."
                    return@Button
                }

                isLoading = true
                errorMessage = null

                scope.launch {
                    val client = ForgejoApiClient(serverUrl, "")
                    val scopes = if (allPermissions) {
                        listOf("all")
                    } else {
                        listOf("read:repository", "read:user", "read:issue")
                    }

                    val tokenResult = client.createAccessToken(
                        username = username.trim(),
                        password = password,
                        otp = otp.ifBlank { null },
                        scopes = scopes
                    )

                    tokenResult.onSuccess { createdToken ->
                        isLoading = false
                        onAuthSuccess(createdToken.sha1, username.trim())
                    }.onFailure { ex ->
                        isLoading = false
                        errorMessage = ex.localizedMessage ?: "Failed to authenticate or generate token"
                    }
                }
            },
            enabled = !isLoading,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(10.dp)
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = MaterialTheme.colorScheme.onPrimary
                )
            } else {
                Text("Sign In & Generate Token", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebLoginTab(
    serverUrl: String,
    onAuthSuccess: (token: String, username: String) -> Unit
) {
    var targetUrl by remember { mutableStateOf("$serverUrl/user/settings/applications") }
    var manualTokenInput by remember { mutableStateOf("") }
    var usernameInput by remember { mutableStateOf("") }
    var isVerifying by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Column(modifier = Modifier.fillMaxSize()) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(8.dp)) {
                Text(
                    text = "In-App Web Console",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    text = "Log into your account below. Generate a token with read:repository & read:user under Settings > Applications, then paste it here:",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = usernameInput,
                        onValueChange = { usernameInput = it; errorMessage = null },
                        placeholder = { Text("Username") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = manualTokenInput,
                        onValueChange = { manualTokenInput = it; errorMessage = null },
                        placeholder = { Text("Generated Token") },
                        singleLine = true,
                        modifier = Modifier.weight(1.5f)
                    )
                    Button(
                        onClick = {
                            val trimmedToken = manualTokenInput.trim()
                            if (trimmedToken.isBlank()) return@Button
                            isVerifying = true
                            errorMessage = null
                            scope.launch {
                                val client = ForgejoApiClient(serverUrl, trimmedToken)
                                val userResult = client.getCurrentUser()
                                isVerifying = false
                                userResult.onSuccess { user ->
                                    val resolvedUser = user.login.ifBlank { usernameInput.trim().ifEmpty { "user" } }
                                    onAuthSuccess(trimmedToken, resolvedUser)
                                }.onFailure { ex ->
                                    errorMessage = "Token verification failed (ensure read:user scope is enabled): ${ex.localizedMessage ?: "Invalid token"}"
                                }
                            }
                        },
                        enabled = manualTokenInput.isNotBlank() && !isVerifying
                    ) {
                        if (isVerifying) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Text("Save")
                        }
                    }
                }
                if (errorMessage != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = errorMessage ?: "",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }

        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            super.onPageStarted(view, url, favicon)
                        }
                    }
                    loadUrl(targetUrl)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        )
    }
}

@Composable
fun ManualTokenTab(
    serverUrl: String,
    onAuthSuccess: (token: String, username: String) -> Unit
) {
    val context = LocalContext.current
    var token by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Personal Access Token",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
        )
        Text(
            text = "Required permissions on Forgejo:\n• read:repository (Repository access & release downloads)\n• read:user (User profile & repository list)\n• read:issue (Optional: issues & pull requests)",
            style = MaterialTheme.typography.bodySmall.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 18.sp
            )
        )

        OutlinedButton(
            onClick = {
                val appUrl = "$serverUrl/user/settings/applications"
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(appUrl)))
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp)
        ) {
            Icon(imageVector = Icons.Default.OpenInBrowser, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Open Token Generator in Browser")
        }

        OutlinedTextField(
            value = token,
            onValueChange = { token = it; errorMessage = null },
            label = { Text("Paste Token Here") },
            leadingIcon = { Icon(imageVector = Icons.Default.Key, contentDescription = null) },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp)
        )

        if (errorMessage != null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = errorMessage ?: "",
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Button(
            onClick = {
                if (token.isBlank()) {
                    errorMessage = "Please enter your token."
                    return@Button
                }

                isLoading = true
                errorMessage = null

                scope.launch {
                    val client = ForgejoApiClient(serverUrl, token.trim())
                    val userResult = client.getCurrentUser()

                    userResult.onSuccess { user ->
                        isLoading = false
                        onAuthSuccess(token.trim(), user.login)
                    }.onFailure { ex ->
                        isLoading = false
                        errorMessage = "Token verification failed: ${ex.localizedMessage ?: "Invalid token"}"
                    }
                }
            },
            enabled = !isLoading,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(10.dp)
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = MaterialTheme.colorScheme.onPrimary
                )
            } else {
                Text("Verify & Connect", fontWeight = FontWeight.Bold)
            }
        }
    }
}
