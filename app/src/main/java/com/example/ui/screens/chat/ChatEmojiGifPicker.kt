package com.example.ui.screens.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GifBox
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.security.SafeUrlValidator
import com.example.security.SecureNetworkConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

enum class ChatPickerTab { EMOJI, GIF }

data class ChatGifItem(
    val id: String,
    val title: String,
    val gifUrl: String,
    val category: String,
    val tags: String,
)

private data class EmojiCategory(
    val id: String,
    val icon: String,
    val label: String,
    val emojis: List<String>,
)

val QUICK_REACTION_EMOJIS = listOf("❤️", "😂", "😮", "😢", "🙏", "👍", "🔥")

private val WaTrayBg = Color(0xFF111B21)
private val WaTraySurface = Color(0xFF1F2C34)
private val WaTrayPill = Color(0xFF2A3942)
private val WaTrayGreen = Color(0xFF00A884)
private val WaTrayMuted = Color(0xFF8696A0)

/**
 * Detects WhatsApp-style big emoji messages (1 to 3 emojis with no letters/digits).
 */
fun isEmojiOnlyShortMessage(text: String): Boolean {
    val trimmed = text.trim()
    if (trimmed.isEmpty() || trimmed.length > 24) return false
    var nonSpaceCount = 0
    var hasAsciiAlphaNum = false
    var i = 0
    while (i < trimmed.length) {
        val cp = trimmed.codePointAt(i)
        val charCount = Character.charCount(cp)
        if (!Character.isWhitespace(cp)) {
            if (cp in 0x20..0x7E) {
                hasAsciiAlphaNum = true
                break
            }
            // Skip variation selectors & ZWJ joiners when counting visible emoji glyphs
            if (cp != 0xFE0F && cp != 0x200D && cp !in 0x1F3FB..0x1F3FF) {
                nonSpaceCount++
            }
        }
        i += charCount
    }
    return !hasAsciiAlphaNum && nonSpaceCount in 1..3
}

private val EMOJI_CATEGORIES = listOf(
    EmojiCategory(
        id = "smileys",
        icon = "😀",
        label = "Smileys",
        emojis = listOf(
            "😀", "😃", "😄", "😁", "😆", "😅", "🤣", "😂", "🙂", "😉", "😊", "😇",
            "🥰", "😍", "🤩", "😘", "😗", "😚", "😋", "😛", "😜", "🤪", "😝", "🤑",
            "🤗", "🤭", "🤫", "🤔", "🤐", "🤨", "😐", "😑", "😶", "😏", "😒", "🙄",
            "😬", "😌", "😔", "😪", "😴", "😷", "🤒", "🤕", "🤢", "🤮", "🥵", "🥶",
            "🥴", "😵", "🤯", "🤠", "🥳", "😎", "🤓", "🧐", "😕", "😟", "🙁", "😮",
            "😯", "😲", "😳", "🥺", "😦", "😧", "😨", "😰", "😥", "😢", "😭", "😱",
            "😖", "😣", "😞", "😓", "😩", "😫", "🥱", "😤", "😡", "😠", "🤬", "😈",
        ),
    ),
    EmojiCategory(
        id = "gestures",
        icon = "👍",
        label = "Gestures & Hearts",
        emojis = listOf(
            "👋", "🤚", "🖐️", "✋", "👌", "🤌", "🤏", "✌️", "🤞", "🤟", "🤘", "🤙",
            "👈", "👉", "👆", "👇", "👍", "👎", "✊", "👊", "🤛", "🤜", "👏", "🙌",
            "👐", "🤲", "🤝", "🙏", "💪", "🫶", "❤️", "🧡", "💛", "💚", "💙", "💜",
            "🖤", "🤍", "🤎", "💔", "❤️‍🔥", "💕", "💞", "💓", "💗", "💖", "💘", "💝",
            "💋", "💯", "💢", "💥", "💫", "💦", "💨", "💤",
        ),
    ),
    EmojiCategory(
        id = "music",
        icon = "🎵",
        label = "Music & Party",
        emojis = listOf(
            "🎵", "🎶", "🎼", "🎧", "🎤", "🎸", "🎹", "🥁", "🎺", "🎻", "🎷", "🪘",
            "📻", "🔊", "🔥", "✨", "⚡", "🌟", "🎉", "🎊", "🎈", "🎁", "🎂", "🍾",
            "🥂", "🪩", "💃", "🕺", "🎬", "🎮", "🏆", "🥇", "🎯", "🚀", "👑", "💎",
        ),
    ),
    EmojiCategory(
        id = "nature",
        icon = "🌸",
        label = "Vibes & Food",
        emojis = listOf(
            "🌸", "🌹", "🌺", "🌻", "🌼", "🌷", "🍀", "🌿", "🌴", "🌊", "☀️", "🌙",
            "⭐", "🌈", "☔", "❄️", "☃️", "☕", "🍵", "🧋", "🍕", "🍔", "🍟", "🍩",
            "🍰", "🍫", "🍓", "🍉", "🥭", "🐶", "🐱", "🦋", "🐼", "🦁", "🦄", "🕊️",
        ),
    ),
    EmojiCategory(
        id = "symbols",
        icon = "✅",
        label = "Symbols",
        emojis = listOf(
            "✅", "❌", "⚠️", "❓", "❗", "‼️", "⁉️", "💬", "💭", "🗯️", "📢", "🔔",
            "🔒", "🔓", "📌", "📍", "⏰", "⏳", "📱", "💻", "📷", "🎥", "✈️", "🚗",
            "🏠", "🌍", "🇱🇰", "🇮🇳", "🇺🇸", "🇬🇧", "🇯🇵", "🇰🇷",
        ),
    ),
)

private fun notoGif(codepoint: String): String =
    "https://fonts.gstatic.com/s/e/notoemoji/latest/$codepoint/512.gif"

/**
 * Curated official Google Noto Animated Emoji GIFs (reliable HTTPS animated GIFs with
 * English + Singlish tags) paired with live Wikimedia Commons GIF search.
 */
private val CURATED_GIFS = listOf(
    ChatGifItem("g_rofl", "ROFL Laugh", notoGif("1f923"), "Trending", "haha lol laugh funny rofl hina"),
    ChatGifItem("g_fire", "Fire Lit", notoGif("1f525"), "Trending", "fire lit hot supiri patta awesome"),
    ChatGifItem("g_heart_eyes", "Heart Eyes", notoGif("1f60d"), "Love", "love crush heart eyes adare wow"),
    ChatGifItem("g_party", "Party Popper", notoGif("1f389"), "Party", "party celebrate congrats happy birthday"),
    ChatGifItem("g_joy", "Tears of Joy", notoGif("1f602"), "Funny", "haha lol crying laughing funny hina"),
    ChatGifItem("g_heart", "Beating Heart", notoGif("2764_fe0f"), "Love", "love heart adare romantic"),
    ChatGifItem("g_mind_blown", "Mind Blown", notoGif("1f92f"), "Reactions", "wow omg mind blown shocked ammo"),
    ChatGifItem("g_clap", "Clapping", notoGif("1f44f"), "Reactions", "clap bravo congrats well done super"),
    ChatGifItem("g_thumbs_up", "Thumbs Up", notoGif("1f44d"), "Reactions", "ok yes good thumbs up ela hari"),
    ChatGifItem("g_cool", "Cool Vibes", notoGif("1f60e"), "Trending", "cool sunglasses chill swag boss"),
    ChatGifItem("g_music_notes", "Music Notes", notoGif("1f3b6"), "Music", "music song sindu vibes melody beat"),
    ChatGifItem("g_headphones", "Headphones", notoGif("1f3a7"), "Music", "music listen headphones audio chill"),
    ChatGifItem("g_kiss", "Blowing Kiss", notoGif("1f618"), "Love", "kiss love mwaha umma romantic"),
    ChatGifItem("g_cry", "Loudly Crying", notoGif("1f62d"), "Reactions", "cry sad tears emotional dukai"),
    ChatGifItem("g_party_face", "Party Face", notoGif("1f973"), "Party", "party celebration yay woo birthday"),
    ChatGifItem("g_100", "100 Percent", notoGif("1f4af"), "Trending", "100 perfect facts true supiri"),
    ChatGifItem("g_sparkles", "Sparkles", notoGif("2728"), "Trending", "sparkle magic shine nice pretty"),
    ChatGifItem("g_star_struck", "Star Struck", notoGif("1f929"), "Reactions", "wow amazing star fan love"),
    ChatGifItem("g_hug", "Warm Hug", notoGif("1f917"), "Love", "hug care love friend sweet"),
    ChatGifItem("g_pray", "Thank You", notoGif("1f64f"), "Reactions", "thanks please pray namaste sthuthi"),
    ChatGifItem("g_wink", "Wink", notoGif("1f609"), "Funny", "wink flirt playful cheeky"),
    ChatGifItem("g_thinking", "Thinking", notoGif("1f914"), "Reactions", "hmm think wonder confused mokakda"),
    ChatGifItem("g_pleading", "Please Eyes", notoGif("1f97a"), "Love", "please cute puppy eyes sorry"),
    ChatGifItem("g_broken_heart", "Broken Heart", notoGif("1f494"), "Love", "sad heartbreak breakup dukai"),
    ChatGifItem("g_angry", "Angry", notoGif("1f621"), "Reactions", "angry mad furious tharaha"),
    ChatGifItem("g_sleep", "Sleepy GN", notoGif("1f634"), "Funny", "sleep tired goodnight gn nidi"),
    ChatGifItem("g_rocket", "Rocket Boost", notoGif("1f680"), "Party", "rocket launch fast go hype"),
    ChatGifItem("g_guitar", "Guitar Jam", notoGif("1f3b8"), "Music", "guitar rock music band jam"),
    ChatGifItem("g_mic", "Sing Along", notoGif("1f3a4"), "Music", "sing karaoke mic music voice"),
    ChatGifItem("g_dance", "Dance Party", notoGif("1f483"), "Party", "dance party vibes groove fun"),
    ChatGifItem("g_wave", "Hello Wave", notoGif("1f44b"), "Trending", "hi hello hey bye wave gm"),
    ChatGifItem("g_skull", "I'm Dead LOL", notoGif("1f480"), "Funny", "dead lol funny skull haha"),
    ChatGifItem("g_eyes", "Looking Eyes", notoGif("1f440"), "Funny", "eyes look drama tea watching"),
    ChatGifItem("g_melting", "Melting", notoGif("1fae0"), "Funny", "melt shy awkward hot haha"),
    ChatGifItem("g_salute", "Salute Bro", notoGif("1fae1"), "Reactions", "salute respect bro sir yes"),
    ChatGifItem("g_sun", "Good Morning", notoGif("2600_fe0f"), "Trending", "sun good morning gm bright day"),
)

private val GIF_CATEGORIES = listOf("All", "Trending", "Reactions", "Love", "Music", "Party", "Funny")

private val gifSearchHttpClient by lazy {
    SecureNetworkConfig.applyHardening(
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS),
    ).build()
}

private suspend fun searchWikimediaPublicGifs(query: String): List<ChatGifItem> = withContext(Dispatchers.IO) {
    val clean = query.trim()
    if (clean.length < 2) return@withContext emptyList()
    runCatching {
        val encoded = URLEncoder.encode("filetype:bitmap gif $clean", "UTF-8")
        val url = "https://commons.wikimedia.org/w/api.php?action=query&generator=search" +
            "&gsrnamespace=6&gsrlimit=12&gsrsearch=$encoded&prop=imageinfo&iiprop=url|size|mime&format=json"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "JHMusicAndroid/2.1 (ChatGifPicker)")
            .build()
        gifSearchHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching emptyList()
            val body = SafeUrlValidator.readBoundedUtf8(resp.body?.byteStream(), 256 * 1024)
            val pages = JSONObject(body).optJSONObject("query")?.optJSONObject("pages")
                ?: return@runCatching emptyList()
            val results = mutableListOf<ChatGifItem>()
            val keys = pages.keys()
            while (keys.hasNext()) {
                val page = pages.optJSONObject(keys.next()) ?: continue
                val infoArr = page.optJSONArray("imageinfo") ?: continue
                val info = infoArr.optJSONObject(0) ?: continue
                val mime = info.optString("mime")
                val size = info.optLong("size", Long.MAX_VALUE)
                val gifUrl = info.optString("url")
                if (mime.equals("image/gif", ignoreCase = true) &&
                    SafeUrlValidator.isAllowedChatGifUrl(gifUrl) &&
                    gifUrl.length <= 580 &&
                    size in 1_000L..4_500_000L
                ) {
                    val rawTitle = page.optString("title").removePrefix("File:").substringBeforeLast('.')
                    results.add(
                        ChatGifItem(
                            id = "wm_${page.optString("pageid")}",
                            title = rawTitle.take(36),
                            gifUrl = gifUrl,
                            category = "Web",
                            tags = clean,
                        ),
                    )
                }
            }
            results
        }
    }.getOrDefault(emptyList())
}

/**
 * WhatsApp-style slide-up Emoji & Animated GIF Picker Tray.
 */
@Composable
fun ChatEmojiGifPickerTray(
    activeTab: ChatPickerTab,
    onSelectTab: (ChatPickerTab) -> Unit,
    onInsertEmoji: (String) -> Unit,
    onBackspace: () -> Unit,
    onSelectGifUrl: (gifUrl: String, label: String) -> Unit,
    onPickGifFromDevice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val recentEmojis = remember {
        mutableStateListOf("😂", "❤️", "🔥", "👍", "😍", "🙏", "🎵", "🥳", "😭", "😎", "💯", "✨")
    }
    var selectedEmojiCatId by remember { mutableStateOf("smileys") }
    var gifSearchQuery by remember { mutableStateOf("") }
    var selectedGifCategory by remember { mutableStateOf("All") }
    var remoteWebGifs by remember { mutableStateOf<List<ChatGifItem>>(emptyList()) }
    var isSearchingWebGifs by remember { mutableStateOf(false) }

    LaunchedEffect(gifSearchQuery, activeTab) {
        if (activeTab != ChatPickerTab.GIF) return@LaunchedEffect
        val q = gifSearchQuery.trim()
        if (q.length < 2) {
            remoteWebGifs = emptyList()
            isSearchingWebGifs = false
            return@LaunchedEffect
        }
        isSearchingWebGifs = true
        delay(380L)
        remoteWebGifs = searchWikimediaPublicGifs(q)
        isSearchingWebGifs = false
    }

    val filteredGifs = remember(gifSearchQuery, selectedGifCategory, remoteWebGifs) {
        val q = gifSearchQuery.trim().lowercase()
        val curatedMatches = CURATED_GIFS.filter { item ->
            val catOk = selectedGifCategory == "All" || item.category.equals(selectedGifCategory, ignoreCase = true)
            val queryOk = q.isEmpty() ||
                item.title.lowercase().contains(q) ||
                item.tags.lowercase().contains(q) ||
                item.category.lowercase().contains(q)
            if (q.isNotEmpty()) queryOk else catOk
        }
        if (q.length >= 2) {
            (curatedMatches + remoteWebGifs).distinctBy { it.gifUrl }
        } else {
            curatedMatches
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(310.dp)
            .background(WaTrayBg)
            .testTag("chat_emoji_gif_tray"),
    ) {
        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

        if (activeTab == ChatPickerTab.EMOJI) {
            // Emoji Category Strip
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(WaTraySurface)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item(key = "cat_recent") {
                    EmojiCategoryButton(
                        icon = "🕒",
                        selected = selectedEmojiCatId == "recent",
                        onClick = { selectedEmojiCatId = "recent" },
                    )
                }
                items(EMOJI_CATEGORIES, key = { it.id }) { cat ->
                    EmojiCategoryButton(
                        icon = cat.icon,
                        selected = selectedEmojiCatId == cat.id,
                        onClick = { selectedEmojiCatId = cat.id },
                    )
                }
            }

            val displayedEmojis = remember(selectedEmojiCatId, recentEmojis.size) {
                if (selectedEmojiCatId == "recent") {
                    recentEmojis.toList()
                } else {
                    EMOJI_CATEGORIES.firstOrNull { it.id == selectedEmojiCatId }?.emojis.orEmpty()
                }
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(7),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(displayedEmojis, key = { "${selectedEmojiCatId}_$it" }) { emoji ->
                    Box(
                        modifier = Modifier
                            .height(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                recentEmojis.remove(emoji)
                                recentEmojis.add(0, emoji)
                                if (recentEmojis.size > 28) recentEmojis.removeAt(recentEmojis.lastIndex)
                                onInsertEmoji(emoji)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = emoji,
                            fontSize = 26.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else {
            // GIF Search Bar + Category Filter + Pick From Device
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(WaTrayPill)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = WaTrayMuted,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (gifSearchQuery.isEmpty()) {
                                Text(
                                    text = "Search GIFs (love, haha, music…)",
                                    color = WaTrayMuted,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                )
                            }
                            BasicTextField(
                                value = gifSearchQuery,
                                onValueChange = { gifSearchQuery = it.take(40) },
                                singleLine = true,
                                textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                                cursorBrush = SolidColor(WaTrayGreen),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("chat_gif_search_input"),
                            )
                        }
                        if (gifSearchQuery.isNotEmpty()) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear GIF search",
                                tint = WaTrayMuted,
                                modifier = Modifier
                                    .size(18.dp)
                                    .clickable { gifSearchQuery = "" },
                            )
                        }
                    }

                    Surface(
                        onClick = onPickGifFromDevice,
                        shape = RoundedCornerShape(20.dp),
                        color = WaTrayGreen.copy(alpha = 0.18f),
                        modifier = Modifier
                            .height(40.dp)
                            .testTag("chat_pick_device_gif_button"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = "Pick GIF from phone",
                                tint = WaTrayGreen,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Device",
                                color = WaTrayGreen,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(GIF_CATEGORIES, key = { it }) { cat ->
                        val selected = selectedGifCategory == cat && gifSearchQuery.isBlank()
                        Surface(
                            onClick = {
                                gifSearchQuery = ""
                                selectedGifCategory = cat
                            },
                            shape = RoundedCornerShape(16.dp),
                            color = if (selected) WaTrayGreen else WaTraySurface,
                        ) {
                            Text(
                                text = cat,
                                color = if (selected) Color(0xFF0B141A) else Color(0xFFD1D7DB),
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                            )
                        }
                    }
                }

                if (isSearchingWebGifs && filteredGifs.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp,
                            color = WaTrayGreen,
                        )
                    }
                } else if (filteredGifs.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "No GIFs matched \"$gifSearchQuery\" — try another word or pick from Device",
                            color = WaTrayMuted,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 24.dp),
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(filteredGifs, key = { it.id }) { gif ->
                            Box(
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(WaTraySurface)
                                    .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(12.dp))
                                    .clickable { onSelectGifUrl(gif.gifUrl, "") }
                                    .testTag("chat_gif_item_${gif.id}"),
                                contentAlignment = Alignment.Center,
                            ) {
                                AsyncImage(
                                    model = gif.gifUrl,
                                    contentDescription = gif.title,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(6.dp),
                                )
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(5.dp)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(Color.Black.copy(alpha = 0.62f))
                                        .padding(horizontal = 4.dp, vertical = 1.dp),
                                ) {
                                    Text(
                                        text = "GIF",
                                        color = Color.White,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom WhatsApp-style Tray Switcher: [ Emoji | GIF ] + Backspace
        HorizontalDivider(color = Color.White.copy(alpha = 0.07f))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(WaTraySurface)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Spacer(modifier = Modifier.width(48.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = { onSelectTab(ChatPickerTab.EMOJI) },
                    shape = RoundedCornerShape(16.dp),
                    color = if (activeTab == ChatPickerTab.EMOJI) WaTrayGreen.copy(alpha = 0.22f) else Color.Transparent,
                    modifier = Modifier.testTag("chat_picker_tab_emoji"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.EmojiEmotions,
                            contentDescription = "Emoji picker",
                            tint = if (activeTab == ChatPickerTab.EMOJI) WaTrayGreen else WaTrayMuted,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Emoji",
                            color = if (activeTab == ChatPickerTab.EMOJI) WaTrayGreen else WaTrayMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                Surface(
                    onClick = { onSelectTab(ChatPickerTab.GIF) },
                    shape = RoundedCornerShape(16.dp),
                    color = if (activeTab == ChatPickerTab.GIF) WaTrayGreen.copy(alpha = 0.22f) else Color.Transparent,
                    modifier = Modifier.testTag("chat_picker_tab_gif"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GifBox,
                            contentDescription = "GIF picker",
                            tint = if (activeTab == ChatPickerTab.GIF) WaTrayGreen else WaTrayMuted,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "GIF",
                            color = if (activeTab == ChatPickerTab.GIF) WaTrayGreen else WaTrayMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            if (activeTab == ChatPickerTab.EMOJI) {
                IconButton(
                    onClick = onBackspace,
                    modifier = Modifier.testTag("chat_emoji_backspace_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Backspace,
                        contentDescription = "Delete character",
                        tint = WaTrayMuted,
                        modifier = Modifier.size(20.dp),
                    )
                }
            } else {
                Spacer(modifier = Modifier.width(48.dp))
            }
        }
    }
}

@Composable
private fun EmojiCategoryButton(
    icon: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(if (selected) WaTrayGreen.copy(alpha = 0.22f) else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = icon,
            fontSize = 20.sp,
        )
    }
}
