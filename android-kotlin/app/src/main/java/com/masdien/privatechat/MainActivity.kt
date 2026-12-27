package com.masdien.privatechat

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

private val TealDark = Color(0xFF075E54)
private val Teal = Color(0xFF128C7E)
private val BubbleMine = Color(0xFFDCF8C6)
private val ChatBackground = Color(0xFFECE5DD)
private val TickBlue = Color(0xFF34B7F1)
private val MutedText = Color(0xFF667781)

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
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = TealDark,
                    secondary = Teal,
                    background = Color.White,
                    surface = Color.White
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    PrivateChatApp(api)
                }
            }
        }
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

    when (val current = screen) {
        is Screen.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = TealDark)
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
            refreshTick = refreshTick,
            onBack = {
                screen = Screen.ChatList
                scope.launch { loadChatList() }
            }
        )
    }
}

// -------------------------------------------------------------------
// Login / Daftar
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            "Private Chat",
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
            color = TealDark
        )
        Text(
            if (isRegister) "Buat akun baru" else "Masuk untuk mulai chat",
            color = MutedText,
            modifier = Modifier.padding(top = 4.dp, bottom = 24.dp)
        )

        if (isRegister) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nama") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
        }
        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text("Email") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Password") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth()
        )
        if (isRegister) {
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = password2,
                onValueChange = { password2 = it },
                label = { Text("Ulangi password") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (error != null) {
            Text(error!!, color = Color(0xFFC62828), modifier = Modifier.padding(top = 12.dp))
        }
        if (info != null) {
            Text(info!!, color = Teal, modifier = Modifier.padding(top = 12.dp))
        }

        Spacer(Modifier.height(20.dp))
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
            colors = ButtonDefaults.buttonColors(containerColor = TealDark),
            modifier = Modifier.fillMaxWidth().height(50.dp)
        ) {
            if (busy) {
                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(22.dp))
            } else {
                Text(if (isRegister) "Daftar" else "Masuk", fontSize = 16.sp)
            }
        }

        TextButton(onClick = onSwitch, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text(
                if (isRegister) "Sudah punya akun? Masuk" else "Belum punya akun? Daftar",
                color = TealDark
            )
        }
    }
}

// -------------------------------------------------------------------
// Daftar chat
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
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(TealDark)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Avatar(myProfile?.name ?: "?", myProfile?.avatarUrl, 42.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    myProfile?.name ?: "Private Chat",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    myEmail,
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                "↻",
                color = Color.White,
                fontSize = 22.sp,
                modifier = Modifier.clickable { onRefresh() }.padding(8.dp)
            )
            Text(
                "Keluar",
                color = Color.White,
                fontSize = 14.sp,
                modifier = Modifier.clickable { onLogout() }.padding(8.dp)
            )
        }

        if (error != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(error, color = Color(0xFFC62828), modifier = Modifier.weight(1f))
                TextButton(onClick = onRefresh) { Text("Coba lagi", color = TealDark) }
            }
        }

        if (profiles.isEmpty() && loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = TealDark)
                    Spacer(Modifier.height(12.dp))
                    Text("Memuat daftar chat...", color = MutedText)
                }
            }
        } else if (profiles.isEmpty() && error == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Belum ada pengguna lain.", color = MutedText)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(profiles, key = { it.id }) { profile ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpen(profile) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Avatar(profile.name, profile.avatarUrl, 50.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                profile.name,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                profile.lastMessage.ifBlank { "Belum ada pesan" },
                                color = MutedText,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            if (profile.lastMessageAt.isNotBlank()) {
                                Text(
                                    listTimeLabel(profile.lastMessageAt),
                                    color = if (profile.unreadCount > 0) Teal else MutedText,
                                    fontSize = 11.sp
                                )
                            }
                            if (profile.unreadCount > 0) {
                                Spacer(Modifier.height(4.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(Teal)
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        profile.unreadCount.toString(),
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------------
// Ruang chat
// -------------------------------------------------------------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatScreen(
    api: SupabaseApi,
    partner: Profile,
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
    val listState = rememberLazyListState()
    var lastBuzzId by remember { mutableStateOf<String?>(null) }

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
        val clientId = UUID.randomUUID().toString()
        val optimistic = Message(
            id = null,
            clientId = clientId,
            senderId = me,
            receiverId = partner.id,
            type = "text",
            content = content,
            imageUrl = null,
            replyTo = null,
            createdAt = SupabaseApi.nowIso(),
            editedAt = null,
            readAt = null,
            pending = true
        )
        messages.add(optimistic)
        scope.launch {
            scrollToBottom()
            try {
                val saved = api.sendText(partner.id, content, clientId)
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
            .background(ChatBackground)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(TealDark)
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "←",
                color = Color.White,
                fontSize = 24.sp,
                modifier = Modifier.clickable { onBack() }.padding(horizontal = 8.dp)
            )
            Avatar(partner.name, partner.avatarUrl, 40.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    partner.name,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    lastSeenLabel(partner.lastSeen),
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 12.sp
                )
            }
            Text(
                "⚡",
                fontSize = 22.sp,
                modifier = Modifier.clickable { sendBuzz() }.padding(8.dp)
            )
        }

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
                    color = Color(0xFFC62828),
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { scope.launch { reload(scrollToBottom = true) } }) {
                    Text("Coba lagi", color = TealDark)
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (loading) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(color = TealDark)
                    Spacer(Modifier.height(12.dp))
                    Text("Memuat pesan...", color = MutedText)
                }
            } else if (messages.isEmpty() && error != null) {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "Pesan gagal dimuat.",
                        color = MutedText,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { scope.launch { reload(scrollToBottom = true) } },
                        colors = ButtonDefaults.buttonColors(containerColor = TealDark)
                    ) { Text("Coba lagi") }
                }
            } else if (messages.isEmpty()) {
                Text(
                    "Belum ada pesan. Mulai percakapan!",
                    color = MutedText,
                    modifier = Modifier.align(Alignment.Center)
                )
            } else {
                val grouped = groupByDay(messages)
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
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
                                        color = TealDark,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    }
                    for ((dayKey, dayMessages) in grouped) {
                        stickyHeader(key = "day-$dayKey") {
                            Box(
                                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    dateSeparatorLabel(dayMessages.first().createdAt),
                                    color = Color(0xFF54656F),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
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
                            MessageBubble(
                                message = message,
                                mine = message.senderId == me,
                                replyPreview = message.replyTo?.let { replyId ->
                                    messages.firstOrNull { it.id == replyId }
                                        ?.let { previewText(it) }
                                }
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("Ketik pesan...") },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(24.dp),
                maxLines = 4
            )
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(Teal)
                    .clickable { send() },
                contentAlignment = Alignment.Center
            ) {
                Text("➤", color = Color.White, fontSize = 20.sp)
            }
        }
    }
}

@Composable
private fun MessageBubble(message: Message, mine: Boolean, replyPreview: String?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 10.dp,
                        topEnd = 10.dp,
                        bottomStart = if (mine) 10.dp else 2.dp,
                        bottomEnd = if (mine) 2.dp else 10.dp
                    )
                )
                .background(if (mine) BubbleMine else Color.White)
                .padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            if (replyPreview != null) {
                Text(
                    replyPreview,
                    color = MutedText,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.06f))
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                )
                Spacer(Modifier.height(5.dp))
            }

            when {
                isBuzz(message) -> Text(
                    "⚡ BUZZ!",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TealDark
                )

                (message.type == "image" || message.type == "sticker") &&
                    message.imageUrl != null -> {
                    RemoteImage(message.imageUrl)
                    if (message.content.isNotBlank()) {
                        Text(message.content, fontSize = 15.sp)
                    }
                }

                message.type == "video" -> Text(
                    "🎬 Video" + if (message.content.isNotBlank()) "\n" + message.content else "",
                    fontSize = 15.sp
                )

                message.type == "file" -> Text(
                    "📎 " + message.content.ifBlank { "File" },
                    fontSize = 15.sp
                )

                else -> Text(message.content, fontSize = 15.sp)
            }

            Row(
                modifier = Modifier.align(Alignment.End).padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (message.editedAt != null) {
                    Text("diedit ", color = MutedText, fontSize = 10.sp)
                }
                Text(timeLabel(message.createdAt), color = MutedText, fontSize = 11.sp)
                if (mine) {
                    Spacer(Modifier.width(4.dp))
                    when {
                        message.failed -> Text("⚠ gagal", color = Color(0xFFC62828), fontSize = 11.sp)
                        message.pending -> Text("🕐", fontSize = 11.sp)
                        message.readAt != null ->
                            Text("✓✓", color = TickBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        else -> Text("✓", color = MutedText, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun Avatar(name: String, avatarUrl: String?, size: androidx.compose.ui.unit.Dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(Teal),
        contentAlignment = Alignment.Center
    ) {
        if (avatarUrl != null) {
            RemoteImage(avatarUrl, modifier = Modifier.fillMaxSize(), crop = true)
        } else {
            Text(
                name.trim().firstOrNull()?.uppercase() ?: "?",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.42f).sp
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
                .widthIn(max = 260.dp)
                .clip(RoundedCornerShape(8.dp))
        )
    } else if (!crop) {
        Box(
            modifier = Modifier
                .size(width = 200.dp, height = 140.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center
        ) {
            Text("📷", fontSize = 28.sp)
        }
    }
}

// -------------------------------------------------------------------
// Helper format — label tanggal persis pola WA/web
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

private fun listTimeLabel(iso: String): String {
    val date = parseIso(iso) ?: return ""
    val diffDays = ((dayStartMillis(Date()) - dayStartMillis(date)) / 86_400_000L).toInt()
    return when {
        diffDays == 0 -> timeLabel(iso)
        diffDays == 1 -> "Kemarin"
        diffDays in 2..6 -> {
            val weekday = SimpleDateFormat("EEEE", Locale("id", "ID")).format(date)
            weekday.replaceFirstChar { it.uppercase() }
        }
        else -> SimpleDateFormat("dd/MM/yyyy", Locale("id", "ID")).format(date)
    }
}

private fun lastSeenLabel(lastSeenIso: String?): String {
    if (lastSeenIso == null) return ""
    val date = parseIso(lastSeenIso) ?: return ""
    val diffMinutes = (System.currentTimeMillis() - date.time) / 60_000
    return when {
        diffMinutes < 2 -> "online"
        diffMinutes < 60 -> "terakhir dilihat $diffMinutes menit lalu"
        else -> "terakhir dilihat " + dateSeparatorLabel(lastSeenIso).lowercase() +
            " " + timeLabel(lastSeenIso)
    }
}

private fun isBuzz(message: Message): Boolean =
    message.type == "buzz" || message.content.trim() == "⚡ BUZZ!"

private fun previewText(message: Message): String = when {
    isBuzz(message) -> "⚡ Buzz!"
    message.type == "image" -> "📷 Foto"
    message.type == "sticker" -> "🧸 Stiker"
    message.type == "video" -> "🎬 Video"
    message.type == "file" -> "📎 " + message.content.ifBlank { "File" }
    else -> message.content
}

private fun vibrate(context: Context) {
    try {
        val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 300, 120, 300), -1))
    } catch (e: Exception) {
        // Getar opsional.
    }
}
