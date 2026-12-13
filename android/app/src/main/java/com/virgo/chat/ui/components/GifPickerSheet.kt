package com.virgo.chat.ui.components

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.virgo.chat.data.network.VirgoApiClient
import com.virgo.chat.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GifPickerSheet(
    onDismiss: () -> Unit,
    onSelectGif: (Uri) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("trending") }
    var searchInput by remember { mutableStateOf("") }
    var gifUrls by remember { mutableStateOf<List<String>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var downloadingUrl by remember { mutableStateOf<String?>(null) }

    val quickTags = remember { listOf("Trending", "Happy", "Love", "Laugh", "Sad", "Fire", "Clap", "Wow") }
    val httpClient = remember {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    LaunchedEffect(query) {
        isLoading = true
        gifUrls = withContext(Dispatchers.IO) {
            runCatching {
                val encoded = URLEncoder.encode(query.ifBlank { "trending" }, "UTF-8")
                val url = "${VirgoApiClient.BASE_URL.trimEnd('/')}/api/gifs?q=$encoded"
                val req = Request.Builder().url(url).get().build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching emptyList<String>()
                    val arr = JSONObject(resp.body?.string() ?: "{}").optJSONArray("gifs") ?: return@runCatching emptyList<String>()
                    (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { u -> u.startsWith("http") } }
                }
            }.getOrDefault(emptyList())
        }
        isLoading = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = VirgoSurface,
        contentColor = VirgoText
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 380.dp, max = 560.dp)
                .padding(horizontal = 14.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("GIF Search", color = VirgoGold, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = VirgoMuted)
                }
            }

            OutlinedTextField(
                value = searchInput,
                onValueChange = { searchInput = it },
                placeholder = { Text("Search GIFs (e.g. happy, dance)...", color = VirgoMuted, fontSize = 13.sp) },
                singleLine = true,
                trailingIcon = {
                    IconButton(onClick = { query = searchInput.trim().ifBlank { "trending" } }) {
                        Icon(Icons.Default.Search, contentDescription = "Search", tint = VirgoGold)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = VirgoGold,
                    unfocusedBorderColor = VirgoBorder,
                    focusedTextColor = VirgoText,
                    unfocusedTextColor = VirgoText
                )
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(quickTags) { tag ->
                    val selected = query.equals(tag, ignoreCase = true)
                    FilterChip(
                        selected = selected,
                        onClick = {
                            searchInput = if (tag == "Trending") "" else tag
                            query = tag.lowercase()
                        },
                        label = { Text(tag, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = VirgoGold,
                            selectedLabelColor = VirgoBg,
                            containerColor = VirgoSurfaceElevated,
                            labelColor = VirgoText
                        )
                    )
                }
            }

            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                when {
                    isLoading -> CircularProgressIndicator(color = VirgoGold)
                    gifUrls.isEmpty() -> Text("No GIFs found. Try another keyword.", color = VirgoMuted, fontSize = 14.sp)
                    else -> {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(gifUrls) { gifUrl ->
                                Box(
                                    modifier = Modifier
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(VirgoSurfaceElevated)
                                        .clickable(enabled = downloadingUrl == null) {
                                            downloadingUrl = gifUrl
                                            scope.launch {
                                                val uri = withContext(Dispatchers.IO) {
                                                    runCatching {
                                                        val req = Request.Builder().url(gifUrl).get().build()
                                                        httpClient.newCall(req).execute().use { resp ->
                                                            if (!resp.isSuccessful) return@use null
                                                            val bytes = resp.body?.bytes() ?: return@use null
                                                            val f = File(context.cacheDir, "gif_${System.currentTimeMillis()}.gif")
                                                            f.writeBytes(bytes)
                                                            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                                                        }
                                                    }.getOrNull()
                                                }
                                                downloadingUrl = null
                                                if (uri != null) {
                                                    onSelectGif(uri)
                                                } else {
                                                    Toast.makeText(context, "Could not load GIF", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    AsyncImage(
                                        model = gifUrl,
                                        contentDescription = "GIF",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    if (downloadingUrl == gifUrl) {
                                        Box(
                                            modifier = Modifier.fillMaxSize().background(VirgoBg.copy(alpha = 0.6f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            CircularProgressIndicator(color = VirgoGold, modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
