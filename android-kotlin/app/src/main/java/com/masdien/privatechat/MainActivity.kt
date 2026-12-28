package com.masdien.privatechat

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.WindowInsetsController
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.core.Animatable
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/*
 * Bahasa visual disamakan dengan web Private Chat (style.css):
 * latar pesan nyaris putih #fbfcfd, bubble sendiri biru muda #DCEBFA,
 * bubble lawan putih, header chat putih, meta (jam/status) di ATAS bubble,
 * aksen hijau #00a884 hanya untuk tombol login/badge/reply, tombol kirim
 * biru slate #7f9ab6, buzz kuning #ffc107. Bukan klon WhatsApp.
 */
private val Ink = Color(0xFF20252B)
private val Muted = Color(0xFF667781)
private val MetaGray = Color(0xFFA0A9B4)
private val BubbleMine = Color(0xFFDCEBFA)
private val MessagesBg = Color(0xFFFBFCFD)
private val HeaderBorder = Color(0xFFEDF0F3)
private val SidebarHeaderBg = Color(0xFFF0F2F5)
private val Accent = Color(0xFF00A884)
private val AccentDark = Color(0xFF008069)
private val SendBlue = Color(0xFF7F9AB6)
private val BuzzYellow = Color(0xFFFFC107)
private val BuzzText = Color(0xFF5F4300)
private val ReadGrayBlue = Color(0xFF849EB5)
private val ErrorRed = Color(0xFFD93025)
private val OnlineGreen = Color(0xFF25D366)

private sealed class Screen {
    object Loading : Screen()
    object Login : Screen()
    object Register : Screen()
    object ChatList : Screen()
    data class Chat(val partner: Profile) : Screen()
}

class MainActivity : ComponentActivity() {

    private lateinit var api: SupabaseApi

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        api = SupabaseApi(applicationContext)
        Notifier.ensureChannels(this)
        handleNotificationIntent(intent)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Accent,
                    secondary = AccentDark,
                    background = Color.White,
                    surface = Color.White,
                    onSurface = Ink
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    PrivateChatApp(api)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        val partnerId = intent?.getStringExtra(Notifier.EXTRA_PARTNER_ID)
        if (!partnerId.isNullOrBlank()) {
            NotificationNav.pendingPartnerId = partnerId
            Notifier.cancelForPartner(this, partnerId)
        }
    }

    override fun onResume() {
        super.onResume()
        AppVisibility.inForeground = true
    }

    override fun onPause() {
        AppVisibility.inForeground = false
        super.onPause()
    }

    override fun onDestroy() {
        api.stopRealtime()
        super.onDestroy()
    }
}

@Composable
private fun PrivateChatApp(api: SupabaseApi) {
    val scope = rememberCoroutineScope()
    var screen by remember { mutableStateOf<Screen>(Screen.Loading) }
    var myProfile by remember { mutableStateOf<Profile?>(null) }
    val profiles = remember { mutableStateListOf<Profile>() }
    var listError by remember { mutableStateOf<String?>(null) }
    var listLoading by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableStateOf(0) }
    val context = LocalContext.current
    var showNotifDialog by remember { mutableStateOf(false) }
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Ditolak pun tidak apa-apa; bisa diaktifkan dari Pengaturan HP. */ }

    // Ruang chat aktif: notifikasi untuk partner ini ditekan selama dibuka.
    SideEffect {
        AppVisibility.activePartnerId = (screen as? Screen.Chat)?.partner?.id
    }

    // Header web terang (putih/#f0f2f5) -> ikon status bar gelap;
    // layar login gradasi teal gelap -> ikon terang.
    val activity = LocalContext.current as? Activity
    SideEffect {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val lightBars = screen !is Screen.Login && screen !is Screen.Register
            val appearance = if (lightBars) {
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            } else {
                0
            }
            activity?.window?.insetsController?.setSystemBarsAppearance(
                appearance,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            )
        }
    }

    suspend fun loadChatList() {
        if (listLoading) return
        listLoading = true
        try {
            val others = api.otherProfiles()
            for (profile in others) {
                val last = try { api.lastMessageWith(profile.id) } catch (e: Exception) { null }
                profile.lastMessage = last?.let { previewText(it) } ?: "Belum ada pesan"
                profile.lastMessageAt = last?.createdAt ?: ""
                profile.unreadCount = try { api.unreadCountFrom(profile.id) } catch (e: Exception) { 0 }
            }
            val sorted = others.sortedWith(
                compareByDescending<Profile> { it.lastMessageAt }.thenBy { it.name.lowercase() }
            )
            profiles.clear()
            profiles.addAll(sorted)
            listError = null
        } catch (e: Exception) {
            listError = e.message ?: "Gagal memuat daftar chat."
        } finally {
            listLoading = false
        }
    }

    /** Minta izin notifikasi sekali, dengan penjelasan dulu (Android 13+). */
    fun maybeAskNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) return
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) return
        val prefs = context.getSharedPreferences(
            "private_chat_notifications", Context.MODE_PRIVATE
        )
        if (prefs.getBoolean("permission_asked", false)) return
        prefs.edit().putBoolean("permission_asked", true).apply()
        showNotifDialog = true
    }

    /** Ketuk notifikasi -> langsung buka ruang chat pengirimnya. */
    suspend fun openPendingNotificationChat() {
        val partnerId = NotificationNav.pendingPartnerId ?: return
        NotificationNav.pendingPartnerId = null
        val partner = profiles.firstOrNull { it.id == partnerId }
            ?: try { api.profileById(partnerId) } catch (e: Exception) { null }
        if (partner != null) screen = Screen.Chat(partner)
    }

    suspend fun enterApp() {
        val profile = api.myProfile()
        if (profile == null) {
            listError = "Profile tidak ditemukan untuk akun ini."
            screen = Screen.Login
            return
        }
        myProfile = profile
        screen = Screen.ChatList
        api.heartbeat()
        loadChatList()
        api.startRealtime { refreshTick++ }
        FcmTokenManager.register(context)
        maybeAskNotificationPermission()
        openPendingNotificationChat()
    }

    LaunchedEffect(Unit) {
        if (api.isLoggedIn) {
            try {
                enterApp()
            } catch (e: Exception) {
                screen = Screen.Login
            }
        } else {
            screen = Screen.Login
        }
    }

    // Heartbeat last_seen + polling daftar chat (cadangan bila realtime putus).
    LaunchedEffect(screen) {
        if (screen is Screen.ChatList || screen is Screen.Chat) {
            var seconds = 0
            while (true) {
                delay(5_000)
                seconds += 5
                if (seconds % 15 == 0) api.heartbeat()
                if (screen is Screen.ChatList) loadChatList()
            }
        }
    }

    LaunchedEffect(refreshTick) {
        if (refreshTick > 0 && screen is Screen.ChatList) loadChatList()
    }

    LaunchedEffect(NotificationNav.pendingPartnerId) {
        if (NotificationNav.pendingPartnerId != null &&
            (screen is Screen.ChatList || screen is Screen.Chat)
        ) {
            openPendingNotificationChat()
        }
    }

    if (showNotifDialog) {
        AlertDialog(
            onDismissRequest = { showNotifDialog = false },
            title = { Text("Aktifkan notifikasi?") },
            text = {
                Text(
                    "Supaya ada bunyi/getar dan pemberitahuan saat pesan baru " +
                        "masuk, seperti aplikasi chat lainnya."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showNotifDialog = false
                    if (Build.VERSION.SDK_INT >= 33) {
                        notifPermissionLauncher.launch(
                            Manifest.permission.POST_NOTIFICATIONS
                        )
                    }
                }) { Text("Aktifkan") }
            },
            dismissButton = {
                TextButton(onClick = { showNotifDialog = false }) {
                    Text("Nanti saja")
                }
            }
        )
    }

    when (val current = screen) {
        is Screen.Loading -> Box(
            Modifier.fillMaxSize().background(Color.White),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = Accent)
        }

        is Screen.Login -> AuthScreen(
            isRegister = false,
            onSubmit = { _, email, password ->
                api.login(email, password)
                enterApp()
                null
            },
            onSwitch = { screen = Screen.Register }
        )

        is Screen.Register -> AuthScreen(
            isRegister = true,
            onSubmit = { name, email, password ->
                val autoLogin = api.register(name, email, password)
                if (autoLogin) {
                    enterApp()
                    null
                } else {
                    screen = Screen.Login
                    "Akun dibuat. Silakan login."
                }
            },
            onSwitch = { screen = Screen.Login }
        )

        is Screen.ChatList -> ChatListScreen(
            myProfile = myProfile,
            myEmail = api.userEmail ?: "",
            profiles = profiles,
            error = listError,
            loading = listLoading,
            onOpen = { screen = Screen.Chat(it) },
            onRefresh = { scope.launch { loadChatList() } },
            onLogout = {
                scope.launch {
                    api.stopRealtime()
                    FcmTokenManager.unregister(context)
                    api.logout()
                    myProfile = null
                    profiles.clear()
                    screen = Screen.Login
                }
            }
        )

        is Screen.Chat -> ChatScreen(
            api = api,
            partner = current.partner,
            myProfile = myProfile,
            refreshTick = refreshTick,
            onBack = {
                screen = Screen.ChatList
                scope.launch { loadChatList() }
            }
        )
    }
}

// -------------------------------------------------------------------
// Login / Daftar — gradasi teal + kartu putih seperti web
// -------------------------------------------------------------------

@Composable
private fun AuthScreen(
    isRegister: Boolean,
    onSubmit: suspend (String, String, String) -> String?,
    onSwitch: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var password2 by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF075E54), Color(0xFF128C7E))
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 410.dp)
                .fillMaxWidth()
                .shadow(20.dp, RoundedCornerShape(20.dp))
                .clip(RoundedCornerShape(20.dp))
                .background(Color.White)
                .padding(horizontal = 28.dp, vertical = 30.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("💬", fontSize = 50.sp)
            Text(
                "Private Chat",
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
                color = Ink,
                modifier = Modifier.padding(top = 8.dp, bottom = 20.dp)
            )
            Text(
                if (isRegister) "Buat Akun" else "Masuk",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = Ink
            )
            Text(
                if (isRegister) "Akun bisa digunakan di perangkat lain."
                else "Login untuk membuka chat.",
                fontSize = 13.sp,
                color = Muted,
                modifier = Modifier.padding(top = 5.dp, bottom = 18.dp)
            )

            if (isRegister) {
                AuthInput(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = "Nama tampilan"
                )
                Spacer(Modifier.height(10.dp))
            }
            AuthInput(
                value = email,
                onValueChange = { email = it },
                placeholder = "Email",
                keyboardType = KeyboardType.Email
            )
            Spacer(Modifier.height(10.dp))
            AuthInput(
                value = password,
                onValueChange = { password = it },
                placeholder = if (isRegister) "Password minimal 6 karakter" else "Password",
                keyboardType = KeyboardType.Password,
                isPassword = true
            )
            if (isRegister) {
                Spacer(Modifier.height(10.dp))
                AuthInput(
                    value = password2,
                    onValueChange = { password2 = it },
                    placeholder = "Ulangi password",
                    keyboardType = KeyboardType.Password,
                    isPassword = true
                )
            }

            Spacer(Modifier.height(3.dp))
            Button(
                onClick = {
                    error = null
                    info = null
                    when {
                        isRegister && name.isBlank() -> error = "Semua data wajib diisi."
                        email.isBlank() || password.isBlank() ->
                            error = "Email dan password wajib diisi."
                        isRegister && password.length < 6 ->
                            error = "Password minimal 6 karakter."
                        isRegister && password != password2 ->
                            error = "Ulangi password tidak sama."
                        else -> {
                            busy = true
                            scope.launch {
                                try {
                                    info = onSubmit(name, email, password)
                                } catch (e: Exception) {
                                    error = e.message ?: "Terjadi kesalahan."
                                } finally {
                                    busy = false
                                }
                            }
                        }
                    }
                },
                enabled = !busy,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Accent,
                    disabledContainerColor = Accent.copy(alpha = 0.6f)
                ),
                contentPadding = PaddingValues(vertical = 13.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (busy) {
                    CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp))
                } else {
                    Text(
                        if (isRegister) "Daftar" else "Masuk",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 18.dp)
                    .padding(top = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                when {
                    error != null -> Text(
                        error!!,
                        color = ErrorRed,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                    info != null -> Text(
                        info!!,
                        color = AccentDark,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Row(
                modifier = Modifier.padding(top = 15.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (isRegister) "Sudah punya akun?" else "Belum punya akun?",
                    fontSize = 12.sp,
                    color = Muted
                )
                Text(
                    if (isRegister) "Masuk" else "Daftar",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = AccentDark,
                    modifier = Modifier
                        .clickable { onSwitch() }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun AuthInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    isPassword: Boolean = false
) {
    var focused by remember { mutableStateOf(false) }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(fontSize = 16.sp, color = Ink),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = if (isPassword) {
            PasswordVisualTransformation()
        } else {
            VisualTransformation.None
        },
        cursorBrush = SolidColor(Accent),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused },
        decorationBox = { inner ->
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White)
                    .border(
                        1.dp,
                        if (focused) Accent else Color(0xFFD6D6D6),
                        RoundedCornerShape(10.dp)
                    )
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty()) {
                    Text(placeholder, fontSize = 16.sp, color = Color(0xFF757575))
                }
                inner()
            }
        }
    )
}

// -------------------------------------------------------------------
// Daftar chat — sidebar web: header #f0f2f5, item putih, badge hijau
// -------------------------------------------------------------------

@Composable
private fun ChatListScreen(
    myProfile: Profile?,
    myEmail: String,
    profiles: List<Profile>,
    error: String?,
    loading: Boolean,
    onOpen: (Profile) -> Unit,
    onRefresh: () -> Unit,
    onLogout: () -> Unit
) {
    Column(Modifier.fillMaxSize().background(Color.White)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SidebarHeaderBg)
                .statusBarsPadding()
                .heightIn(min = 76.dp)
                .padding(horizontal = 15.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Avatar(
                name = myProfile?.name ?: "?",
                avatarUrl = myProfile?.avatarUrl,
                size = 46.dp,
                background = Color(0xFFDFE5E7),
                textColor = Color(0xFF405168),
                fontSize = 16.sp
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "⚡ Private Chat",
                    color = Ink,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    myProfile?.name ?: "",
                    color = Color(0xFF41525D),
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp)
                )
                Text(
                    myEmail,
                    color = Color(0xFF8696A0),
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            SidebarIconButton("↻") { onRefresh() }
            Spacer(Modifier.width(8.dp))
            SidebarIconButton("Keluar") { onLogout() }
        }

        Text(
            "Pilih pengguna",
            color = Muted,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp)
        )
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFFEEEEEE)))

        if (error != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(error, color = ErrorRed, fontSize = 13.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = onRefresh) { Text("Coba lagi", color = AccentDark) }
            }
        }

        if (profiles.isEmpty() && loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Accent)
                    Spacer(Modifier.height(12.dp))
                    Text("Memuat pengguna...", color = Muted, fontSize = 13.sp)
                }
            }
        } else if (profiles.isEmpty() && error == null) {
            Box(
                Modifier.fillMaxSize().padding(horizontal = 15.dp, vertical = 30.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                Text(
                    "Belum ada user lain.\n\nDaftarkan akun kedua.",
                    color = Muted,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(profiles, key = { it.id }) { profile ->
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpen(profile) }
                                .padding(horizontal = 15.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Avatar(
                                name = profile.name,
                                avatarUrl = profile.avatarUrl,
                                size = 45.dp,
                                background = Color(0xFFDFE5E7),
                                textColor = Color(0xFF54656F),
                                fontSize = 18.sp
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        profile.name,
                                        color = Ink,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 200.dp)
                                    )
                                    if (isOnline(profile.lastSeen)) {
                                        Spacer(Modifier.width(7.dp))
                                        Box(
                                            modifier = Modifier
                                                .size(13.dp)
                                                .clip(CircleShape)
                                                .background(OnlineGreen.copy(alpha = 0.15f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Box(
                                                Modifier
                                                    .size(9.dp)
                                                    .clip(CircleShape)
                                                    .background(OnlineGreen)
                                            )
                                        }
                                    }
                                    Spacer(Modifier.weight(1f))
                                    if (profile.unreadCount > 0) {
                                        Spacer(Modifier.width(10.dp))
                                        Box(
                                            modifier = Modifier
                                                .heightIn(min = 20.dp)
                                                .widthIn(min = 20.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Accent)
                                                .padding(horizontal = 6.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                if (profile.unreadCount > 99) "99+"
                                                else profile.unreadCount.toString(),
                                                color = Color.White,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                                Text(
                                    profile.lastMessage.ifBlank { "Belum ada pesan" },
                                    color = Muted,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(SidebarHeaderBg)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SidebarIconButton(label: String, onClick: () -> Unit) {
    Text(
        label,
        color = Color(0xFF54656F),
        fontSize = 12.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White)
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 8.dp)
    )
}

// -------------------------------------------------------------------
// Ruang chat — header putih, latar #fbfcfd, bubble biru/putih web
// -------------------------------------------------------------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatScreen(
    api: SupabaseApi,
    partner: Profile,
    myProfile: Profile?,
    refreshTick: Int,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val me = api.userId ?: ""
    val messages = remember { mutableStateListOf<Message>() }
    var input by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var loadingOlder by remember { mutableStateOf(false) }
    var hasOlder by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var partnerLastSeen by remember { mutableStateOf(partner.lastSeen) }
    val listState = rememberLazyListState()
    var lastBuzzId by remember { mutableStateOf<String?>(null) }
    var replyingTo by remember { mutableStateOf<Message?>(null) }

    BackHandler { onBack() }

    fun mergeMessages(incoming: List<Message>) {
        val pending = messages.filter { it.pending || it.failed }
        val byKey = LinkedHashMap<String, Message>()
        for (message in messages.filter { !it.pending && !it.failed }) {
            byKey[message.id ?: message.clientId ?: ""] = message
        }
        for (message in incoming) {
            byKey[message.id ?: message.clientId ?: ""] = message
        }
        val serverClientIds = byKey.values.mapNotNull { it.clientId }.toSet()
        val stillPending = pending.filter { it.clientId !in serverClientIds }
        val merged = (byKey.values + stillPending).sortedBy { it.createdAt }
        messages.clear()
        messages.addAll(merged)
    }

    var reloadInFlight by remember { mutableStateOf(false) }

    suspend fun scrollToBottom() {
        // LazyColumn harus sudah ter-compose dulu; tunggu satu frame lalu
        // scroll ke indeks terakhir yang nyata. Dulu kode memakai
        // scrollToItem(Int.MAX_VALUE) SEBELUM loading=false, padahal selama
        // loading yang tampil spinner (LazyColumn belum ada), sehingga
        // scroll menunggu layout yang tak pernah datang dan spinner
        // berputar selamanya (deadlock).
        withFrameNanos { }
        val lastIndex = listState.layoutInfo.totalItemsCount - 1
        if (lastIndex >= 0) {
            withTimeoutOrNull(2_000) { listState.scrollToItem(lastIndex) }
        }
    }

    suspend fun reload(scrollToBottom: Boolean) {
        if (reloadInFlight) return
        reloadInFlight = true
        try {
            val fresh = withTimeoutOrNull(25_000) { api.messages(partner.id) }
                ?: throw ApiException(
                    "Memuat pesan terlalu lama. Periksa koneksi lalu coba lagi."
                )
            val isFirstLoad = loading
            mergeMessages(fresh)
            error = null
            // Spinner HARUS berhenti sebelum scroll apa pun.
            loading = false
            if (fresh.any { it.senderId == partner.id && it.readAt == null }) {
                api.markAsRead(partner.id)
            }
            // Status pasangan ikut diperbarui seperti web (Online/Aktif...).
            try {
                api.profileById(partner.id)?.let { partnerLastSeen = it.lastSeen }
            } catch (e: Exception) {
                // Status gagal diperbarui tidak fatal.
            }
            // Getar bila ada buzz baru dari pasangan saat ruang ini terbuka.
            val newestBuzz = fresh.lastOrNull { it.senderId == partner.id && isBuzz(it) }
            if (newestBuzz?.id != null && newestBuzz.id != lastBuzzId) {
                if (!isFirstLoad && lastBuzzId != null) vibrate(context)
                lastBuzzId = newestBuzz.id
            }
            if (scrollToBottom && messages.isNotEmpty()) {
                scrollToBottom()
            }
        } catch (e: Exception) {
            if (loading || messages.isEmpty()) {
                error = e.message ?: "Gagal memuat percakapan."
            }
        } finally {
            loading = false
            reloadInFlight = false
        }
    }

    LaunchedEffect(partner.id) {
        reload(scrollToBottom = true)
    }

    // Polling 4 detik seperti web + dorongan realtime lewat refreshTick.
    LaunchedEffect(partner.id) {
        while (true) {
            delay(4_000)
            val nearBottom = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
                ?.let { it >= listState.layoutInfo.totalItemsCount - 3 } ?: true
            reload(scrollToBottom = nearBottom)
        }
    }
    LaunchedEffect(refreshTick) {
        if (refreshTick > 0) reload(scrollToBottom = false)
    }

    fun send() {
        val content = input.trim()
        if (content.isBlank()) return
        input = ""
        val replyId = replyingTo?.id
        replyingTo = null
        val clientId = UUID.randomUUID().toString()
        val optimistic = Message(
            id = null,
            clientId = clientId,
            senderId = me,
            receiverId = partner.id,
            type = "text",
            content = content,
            imageUrl = null,
            replyTo = replyId,
            createdAt = SupabaseApi.nowIso(),
            editedAt = null,
            readAt = null,
            pending = true
        )
        messages.add(optimistic)
        scope.launch {
            scrollToBottom()
            try {
                val saved = api.sendText(partner.id, content, clientId, replyId)
                mergeMessages(listOf(saved))
                reload(scrollToBottom = true)
            } catch (e: Exception) {
                val index = messages.indexOfFirst { it.clientId == clientId }
                if (index >= 0) {
                    messages[index] = optimistic.copy(pending = false, failed = true)
                }
                error = "Pesan gagal terkirim. Periksa koneksi."
            }
        }
    }

    fun sendBuzz() {
        val clientId = UUID.randomUUID().toString()
        scope.launch {
            try {
                val saved = api.sendBuzz(partner.id, clientId)
                mergeMessages(listOf(saved))
                scrollToBottom()
            } catch (e: Exception) {
                error = "Buzz gagal terkirim."
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MessagesBg)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White.copy(alpha = 0.96f))
                .statusBarsPadding()
                .heightIn(min = 72.dp)
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .clickable { onBack() },
                contentAlignment = Alignment.Center
            ) {
                Text("←", color = Ink, fontSize = 24.sp)
            }
            Spacer(Modifier.width(10.dp))
            Avatar(
                name = partner.name,
                avatarUrl = partner.avatarUrl,
                size = 46.dp,
                background = Color(0xFFE7EBF1),
                textColor = Color(0xFF304052),
                fontSize = 16.sp
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    partner.name,
                    color = Ink,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    partnerStatusLabel(partnerLastSeen),
                    color = Color(0xFF94A0AC),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            // Tombol buzz di header (web: hanya tampil di HP, menggantikan
            // tombol buzz di composer).
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .shadow(
                        4.dp,
                        CircleShape,
                        ambientColor = BuzzYellow.copy(alpha = 0.45f),
                        spotColor = BuzzYellow.copy(alpha = 0.45f)
                    )
                    .clip(CircleShape)
                    .background(BuzzYellow)
                    .clickable { sendBuzz() },
                contentAlignment = Alignment.Center
            ) {
                Text("⚡", fontSize = 19.sp, color = BuzzText)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(HeaderBorder))

        if (error != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFFFEBEE))
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    error!!,
                    color = ErrorRed,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { scope.launch { reload(scrollToBottom = true) } }) {
                    Text("Coba lagi", color = AccentDark)
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (loading) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(color = Accent)
                    Spacer(Modifier.height(12.dp))
                    Text("Memuat percakapan...", color = Muted, fontSize = 12.sp)
                }
            } else if (messages.isEmpty() && error != null) {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "Pesan gagal dimuat.",
                        color = Muted,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { scope.launch { reload(scrollToBottom = true) } },
                        colors = ButtonDefaults.buttonColors(containerColor = Accent)
                    ) { Text("Coba lagi", color = Color.White) }
                }
            } else if (messages.isEmpty()) {
                Text(
                    "Belum ada pesan.\nMulai percakapan 👋",
                    color = Muted,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(30.dp)
                )
            } else {
                val grouped = groupByDay(messages)
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 15.dp)
                ) {
                    if (hasOlder) {
                        item(key = "load-older") {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                TextButton(
                                    onClick = {
                                        if (loadingOlder) return@TextButton
                                        loadingOlder = true
                                        scope.launch {
                                            try {
                                                val oldest = messages
                                                    .filter { !it.pending }
                                                    .minByOrNull { it.createdAt }
                                                if (oldest != null) {
                                                    val older = api.messages(
                                                        partner.id,
                                                        beforeIso = oldest.createdAt
                                                    )
                                                    if (older.isEmpty()) {
                                                        hasOlder = false
                                                    } else {
                                                        mergeMessages(older)
                                                    }
                                                } else {
                                                    hasOlder = false
                                                }
                                            } catch (e: Exception) {
                                                error = "Gagal memuat pesan lama."
                                            } finally {
                                                loadingOlder = false
                                            }
                                        }
                                    }
                                ) {
                                    Text(
                                        if (loadingOlder) "Memuat..." else "Muat pesan lama",
                                        color = AccentDark,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    }
                    for ((dayKey, dayMessages) in grouped) {
                        stickyHeader(key = "day-$dayKey") {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp, bottom = 2.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    dateSeparatorLabel(dayMessages.first().createdAt),
                                    color = Color(0xFF54656F),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .shadow(2.dp, RoundedCornerShape(8.dp))
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.White.copy(alpha = 0.92f))
                                        .padding(horizontal = 12.dp, vertical = 5.dp)
                                )
                            }
                        }
                        items(
                            dayMessages,
                            key = { it.id ?: it.clientId ?: it.createdAt }
                        ) { message ->
                            val original = message.replyTo?.let { replyId ->
                                messages.firstOrNull { it.id == replyId }
                            }
                            MessageRow(
                                message = message,
                                mine = message.senderId == me,
                                myProfile = myProfile,
                                partner = partner,
                                replyName = when {
                                    message.replyTo == null -> null
                                    original == null -> "Reply"
                                    original.senderId == me -> "Kamu"
                                    else -> partner.name
                                },
                                replyPreview = when {
                                    message.replyTo == null -> null
                                    original == null -> "Pesan sebelumnya"
                                    else -> previewText(original)
                                },
                                onSwipeReply = {
                                    if (message.id != null) replyingTo = message
                                }
                            )
                        }
                    }
                }
            }
        }

        Box(Modifier.fillMaxWidth().height(1.dp).background(HeaderBorder))
        replyingTo?.let { target ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .width(4.dp)
                        .height(36.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Accent)
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (target.senderId == me) "Membalas Kamu" else "Membalas ${partner.name}",
                        color = AccentDark,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        previewText(target),
                        color = Muted,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable { replyingTo = null },
                    contentAlignment = Alignment.Center
                ) {
                    Text("✕", color = Muted, fontSize = 16.sp)
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            BasicTextField(
                value = input,
                onValueChange = { input = it },
                textStyle = TextStyle(
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                    color = Ink
                ),
                maxLines = 4,
                cursorBrush = SolidColor(Accent),
                modifier = Modifier.weight(1f),
                decorationBox = { inner ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(22.dp))
                            .background(Color(0xFFF7F8FA))
                            .border(1.dp, Color(0xFFE4E8ED), RoundedCornerShape(22.dp))
                            .padding(horizontal = 16.dp, vertical = 11.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (input.isEmpty()) {
                            Text(
                                "Ketik pesan...",
                                fontSize = 16.sp,
                                lineHeight = 22.sp,
                                color = Color(0xFF757575)
                            )
                        }
                        inner()
                    }
                }
            )
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(SendBlue)
                    .clickable { send() },
                contentAlignment = Alignment.Center
            ) {
                Text("➤", color = Color.White, fontSize = 19.sp)
            }
        }
    }
}

@Composable
private fun MessageRow(
    message: Message,
    mine: Boolean,
    myProfile: Profile?,
    partner: Profile,
    replyName: String?,
    replyPreview: String?,
    onSwipeReply: () -> Unit = {}
) {
    val density = LocalDensity.current
    val swipeOffset = remember(message.id ?: message.clientId) { Animatable(0f) }
    val rowScope = rememberCoroutineScope()
    val swipeThresholdPx = with(density) { 72.dp.toPx() }
    val swipeMaxPx = with(density) { 96.dp.toPx() }
    // Web: padding-top 19 (ruang meta di atas bubble) + margin-bottom 20,
    // avatar 42px di samping bubble (lawan kiri, sendiri kanan), gap 10.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .offset { androidx.compose.ui.unit.IntOffset(swipeOffset.value.toInt(), 0) }
            .pointerInput(message.id ?: message.clientId) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (swipeOffset.value >= swipeThresholdPx) onSwipeReply()
                        rowScope.launch { swipeOffset.animateTo(0f) }
                    },
                    onDragCancel = {
                        rowScope.launch { swipeOffset.animateTo(0f) }
                    }
                ) { change, dragAmount ->
                    val next = (swipeOffset.value + dragAmount).coerceIn(0f, swipeMaxPx)
                    if (next != swipeOffset.value) {
                        change.consume()
                        rowScope.launch { swipeOffset.snapTo(next) }
                    }
                }
            }
            .padding(top = 19.dp, bottom = 20.dp),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom
    ) {
        if (!mine) {
            Avatar(
                name = partner.name,
                avatarUrl = partner.avatarUrl,
                size = 42.dp,
                background = Color(0xFFE2E7ED),
                textColor = Color(0xFF405168),
                fontSize = 13.sp
            )
            Spacer(Modifier.width(10.dp))
        }

        Box(Modifier.widthIn(max = 300.dp)) {
            MessageBubble(message, mine, replyName, replyPreview)

            // Meta di atas bubble seperti web (position absolute top -20):
            // "diedit" hanya bila edited_at terisi, jam, lalu status teks.
            Row(
                modifier = Modifier
                    .align(if (mine) Alignment.TopEnd else Alignment.TopStart)
                    .offset(x = if (mine) (-1).dp else 1.dp, y = (-20).dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (message.editedAt != null) {
                    Text(
                        "diedit",
                        color = Muted,
                        fontSize = 9.sp,
                        fontStyle = FontStyle.Italic
                    )
                }
                Text(timeLabel(message.createdAt), color = MetaGray, fontSize = 11.sp)
                if (mine) {
                    when {
                        message.failed -> Text(
                            "⚠ Gagal",
                            color = ErrorRed,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        message.pending -> Text("○ Pending", color = Muted, fontSize = 11.sp)
                        message.readAt != null -> Text(
                            "✓✓ Terbaca",
                            color = ReadGrayBlue,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        else -> Text("✓ Terkirim", color = Muted, fontSize = 11.sp)
                    }
                }
            }
        }

        if (mine) {
            Spacer(Modifier.width(10.dp))
            Avatar(
                name = myProfile?.name ?: "?",
                avatarUrl = myProfile?.avatarUrl,
                size = 42.dp,
                background = Color(0xFFE2E7ED),
                textColor = Color(0xFF405168),
                fontSize = 13.sp
            )
        }
    }
}

@Composable
private fun MessageBubble(
    message: Message,
    mine: Boolean,
    replyName: String?,
    replyPreview: String?
) {
    val isSticker = message.type == "sticker" && message.imageUrl != null
    val buzz = isBuzz(message)
    val shape = RoundedCornerShape(
        topStart = 9.dp,
        topEnd = 9.dp,
        bottomStart = if (mine) 9.dp else 3.dp,
        bottomEnd = if (mine) 3.dp else 9.dp
    )

    val bubbleModifier = when {
        isSticker -> Modifier.width(100.dp)
        buzz -> Modifier
            .shadow(2.dp, RoundedCornerShape(12.dp))
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.linearGradient(listOf(BuzzYellow, Color(0xFFFF9800)))
            )
            .border(2.dp, Color(0xFFFF6F00), RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp)
        else -> Modifier
            .shadow(
                2.dp,
                shape,
                ambientColor = Ink.copy(alpha = 0.04f),
                spotColor = Ink.copy(alpha = 0.04f)
            )
            .clip(shape)
            .background(if (mine) BubbleMine else Color.White)
            .padding(start = 16.dp, end = 16.dp, top = 13.dp, bottom = 12.dp)
    }

    Column(bubbleModifier) {
        if (replyPreview != null && !isSticker) {
            Row(
                modifier = Modifier
                    .height(IntrinsicSize.Min)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color.White.copy(alpha = 0.55f))
            ) {
                Box(
                    Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .background(Accent)
                )
                Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                    Text(
                        replyName ?: "Reply",
                        color = AccentDark,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        replyPreview,
                        color = Color(0xFF52616A),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            Spacer(Modifier.height(5.dp))
        }

        when {
            buzz -> Text(
                "⚡ BUZZ!",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp,
                color = Color(0xFF4A2C00),
                textAlign = TextAlign.Center
            )

            (message.type == "image" || message.type == "sticker") &&
                message.imageUrl != null -> {
                RemoteImage(
                    message.imageUrl,
                    modifier = if (isSticker) Modifier.fillMaxWidth() else Modifier
                )
                if (message.content.isNotBlank() && !isSticker) {
                    Text(
                        linkified(message.content),
                        fontSize = 17.sp,
                        lineHeight = 24.sp,
                        color = Ink,
                        modifier = Modifier.padding(top = 7.dp)
                    )
                }
            }

            message.type == "video" -> Text(
                "🎬 Video" + if (message.content.isNotBlank()) "\n" + message.content else "",
                fontSize = 17.sp,
                lineHeight = 24.sp,
                color = Ink
            )

            message.type == "file" -> Text(
                "📎 " + message.content.ifBlank { "File" },
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF075E54)
            )

            else -> Text(
                linkified(message.content),
                fontSize = 17.sp,
                lineHeight = 24.sp,
                color = Ink
            )
        }
    }
}

@Composable
private fun Avatar(
    name: String,
    avatarUrl: String?,
    size: Dp,
    background: Color,
    textColor: Color,
    fontSize: androidx.compose.ui.unit.TextUnit
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(background),
        contentAlignment = Alignment.Center
    ) {
        if (avatarUrl != null) {
            RemoteImage(avatarUrl, modifier = Modifier.fillMaxSize(), crop = true)
        } else {
            Text(
                name.trim().firstOrNull()?.uppercase() ?: "?",
                color = textColor,
                fontWeight = FontWeight.Bold,
                fontSize = fontSize
            )
        }
    }
}

private val bitmapCache = mutableMapOf<String, ImageBitmap>()

@Composable
private fun RemoteImage(
    url: String,
    modifier: Modifier = Modifier,
    crop: Boolean = false
) {
    var bitmap by remember(url) { mutableStateOf(bitmapCache[url]) }
    LaunchedEffect(url) {
        if (bitmap == null) {
            val loaded = withContext(Dispatchers.IO) {
                try {
                    URL(url).openStream().use { stream ->
                        BitmapFactory.decodeStream(stream)?.asImageBitmap()
                    }
                } catch (e: Exception) {
                    null
                }
            }
            if (loaded != null) {
                bitmapCache[url] = loaded
                bitmap = loaded
            }
        }
    }
    val current = bitmap
    if (current != null) {
        Image(
            bitmap = current,
            contentDescription = null,
            contentScale = if (crop) ContentScale.Crop else ContentScale.Fit,
            modifier = if (crop) modifier else modifier
                .widthIn(max = 268.dp)
                .clip(RoundedCornerShape(7.dp))
        )
    } else if (!crop) {
        Box(
            modifier = Modifier
                .size(width = 200.dp, height = 140.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(Color(0xFFE2E7ED)),
            contentAlignment = Alignment.Center
        ) {
            Text("📷", fontSize = 28.sp)
        }
    }
}

/** URL di dalam pesan berwarna biru + garis bawah seperti .message-link web. */
private fun linkified(text: String): AnnotatedString = buildAnnotatedString {
    val pattern = Regex("""https?://[^\s<]+""", RegexOption.IGNORE_CASE)
    var index = 0
    for (match in pattern.findAll(text)) {
        append(text.substring(index, match.range.first))
        withStyle(
            SpanStyle(
                color = Color(0xFF007BFF),
                textDecoration = TextDecoration.Underline
            )
        ) {
            append(match.value)
        }
        index = match.range.last + 1
    }
    append(text.substring(index))
}

// -------------------------------------------------------------------
// Helper format — label tanggal & status persis pola web
// -------------------------------------------------------------------

private fun parseIso(iso: String): Date? {
    val patterns = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSSSSSXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSSSS'Z'",
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        "yyyy-MM-dd'T'HH:mm:ss'Z'"
    )
    for (pattern in patterns) {
        try {
            val format = SimpleDateFormat(pattern, Locale.US)
            if (pattern.endsWith("'Z'")) format.timeZone = TimeZone.getTimeZone("UTC")
            return format.parse(iso)
        } catch (e: Exception) {
            // Coba pola berikutnya.
        }
    }
    return null
}

private fun dayStartMillis(date: Date): Long {
    val calendar = Calendar.getInstance()
    calendar.time = date
    calendar.set(Calendar.HOUR_OF_DAY, 0)
    calendar.set(Calendar.MINUTE, 0)
    calendar.set(Calendar.SECOND, 0)
    calendar.set(Calendar.MILLISECOND, 0)
    return calendar.timeInMillis
}

private fun groupByDay(messages: List<Message>): List<Pair<Long, List<Message>>> {
    val groups = LinkedHashMap<Long, MutableList<Message>>()
    for (message in messages) {
        val date = parseIso(message.createdAt) ?: Date(0)
        val key = dayStartMillis(date)
        groups.getOrPut(key) { mutableListOf() }.add(message)
    }
    return groups.entries.map { it.key to it.value }
}

/** "Hari ini" / "Kemarin" / nama hari (2–6 hari lalu) / "8 Desember 2026". */
private fun dateSeparatorLabel(iso: String): String {
    val date = parseIso(iso) ?: return ""
    val diffDays = ((dayStartMillis(Date()) - dayStartMillis(date)) / 86_400_000L).toInt()
    return when {
        diffDays == 0 -> "Hari ini"
        diffDays == 1 -> "Kemarin"
        diffDays in 2..6 -> {
            val weekday = SimpleDateFormat("EEEE", Locale("id", "ID")).format(date)
            weekday.replaceFirstChar { it.uppercase() }
        }
        else -> SimpleDateFormat("d MMMM yyyy", Locale("id", "ID")).format(date)
    }
}

private fun timeLabel(iso: String): String {
    val date = parseIso(iso) ?: return ""
    return SimpleDateFormat("HH.mm", Locale("id", "ID")).format(date)
}

/**
 * Online bila heartbeat last_seen masih segar (web memakai presence;
 * heartbeat kedua sisi 15 detik, ambang 45 detik).
 */
private fun isOnline(lastSeenIso: String?): Boolean {
    val date = lastSeenIso?.let { parseIso(it) } ?: return false
    return System.currentTimeMillis() - date.time < 45_000
}

/** Persis getUserStatus + formatLastSeen web. */
private fun partnerStatusLabel(lastSeenIso: String?): String {
    if (isOnline(lastSeenIso)) return "Online"
    val date = lastSeenIso?.let { parseIso(it) } ?: return "Offline"
    val diffSeconds = maxOf(0L, (System.currentTimeMillis() - date.time) / 1000)
    if (diffSeconds < 60) return "Baru saja aktif"
    val minutes = diffSeconds / 60
    if (minutes < 60) return "Aktif $minutes menit lalu"
    val hours = minutes / 60
    if (hours < 24) return "Aktif $hours jam lalu"
    val stamp = SimpleDateFormat("dd/MM HH.mm", Locale("id", "ID")).format(date)
    return "Terakhir aktif $stamp"
}

private fun isBuzz(message: Message): Boolean =
    message.type == "buzz" || message.content.trim() == "⚡ BUZZ!"

/** Persis getPreviewText web (termasuk potong 45 karakter). */
private fun previewText(message: Message): String = when {
    isBuzz(message) -> "⚡ Buzz!"
    message.type == "image" -> "📷 Foto"
    message.type == "sticker" -> "🧸 Stiker"
    message.type == "video" -> "🎬 Video"
    message.type == "file" -> "📎 " + message.content.ifBlank { "File" }
    else -> {
        val content = message.content.replace(Regex("\\s+"), " ").trim()
        when {
            content.isEmpty() -> "Pesan"
            content.length > 45 -> content.substring(0, 45) + "…"
            else -> content
        }
    }
}

private fun vibrate(context: Context) {
    try {
        val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 300, 120, 300), -1))
    } catch (e: Exception) {
        // Getar opsional.
    }
}
