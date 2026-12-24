package com.divine.focus

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.*
import java.time.*

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.*
import androidx.compose.ui.viewinterop.AndroidView
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

private val videoPattern = Regex("[A-Za-z0-9_-]{11}")
private val channelPattern = Regex("UC[A-Za-z0-9_-]{22}")

fun videoId(raw: String): String? {
    val link = raw.trim()
    if (videoPattern.matches(link)) return link
    val uri = Uri.parse(link)
    val id = when (uri.host) {
        "youtu.be" -> uri.lastPathSegment
        "youtube.com","www.youtube.com","m.youtube.com" -> when (uri.pathSegments.firstOrNull()) {
            "watch" -> uri.getQueryParameter("v")
            "embed","live" -> uri.lastPathSegment
            else -> null
        }
        else -> null
    }
    return id?.takeIf(videoPattern::matches)
}

private fun search(key: String,channel: String,query: String): List<Pair<String,String>> {
    val url = Uri.parse("https://www.googleapis.com/youtube/v3/search").buildUpon()
        .appendQueryParameter("part","snippet").appendQueryParameter("type","video")
        .appendQueryParameter("videoEmbeddable","true").appendQueryParameter("safeSearch","strict")
        .appendQueryParameter("videoDuration","medium").appendQueryParameter("maxResults","10")
        .appendQueryParameter("channelId",channel).appendQueryParameter("q",query).build()
    val request = URL(url.toString()).openConnection() as HttpsURLConnection
    return try {
        request.connectTimeout = 8000
        request.readTimeout = 10000
        request.instanceFollowRedirects = false
        request.setRequestProperty("X-Goog-Api-Key",key)
        val items = JSONObject(request.inputStream.bufferedReader().use { it.readText() }).getJSONArray("items")
        (0 until items.length()).mapNotNull { index ->
            val item = items.getJSONObject(index)
            val info = item.getJSONObject("snippet")
            val id = item.getJSONObject("id").getString("videoId")
            if (info.getString("channelId") == channel && videoPattern.matches(id))
                id to info.getString("title") else null
        }
    } finally { request.disconnect() }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable private fun Lesson(id: String) {
    require(videoPattern.matches(id))
    key(id) {
        AndroidView(factory={ c ->
            WebView(c).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        if (!request.isForMainFrame) return false
                        if (request.url.scheme == "https") runCatching {
                            c.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,request.url))
                        }
                        return true
                    }
                }
                val ref = "https://${c.packageName}/"
                loadDataWithBaseURL(ref,"""<html><head><meta name="viewport" content="width=device-width,initial-scale=1"></head>
                    <body style="margin:0;background:black"><iframe width="100%" height="100%"
                    src="https://www.youtube.com/embed/$id?playsinline=1&amp;rel=0"
                    title="YouTube video player" frameborder="0" allow="encrypted-media; picture-in-picture"
                    referrerpolicy="strict-origin-when-cross-origin"></iframe></body></html>""",
                    "text/html","utf-8",null)
            }
        },modifier=Modifier.fillMaxWidth().heightIn(min=220.dp).aspectRatio(16/9f),
            onRelease={ it.stopLoading(); it.destroy() })
    }
}

@Composable fun Library(m: StudyModel,p: Preferences,back: ()->Unit) {
    val channels = p.list("channels")
    var category by remember { mutableStateOf(p.subjects().first()) }
    val field = "lessons:$category"
    val ids = p.list(field)
    var input by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var player by remember { mutableStateOf("") }
    var channel by remember { mutableStateOf("") }
    var selected by remember(channels) { mutableStateOf(channels.firstOrNull().orEmpty()) }
    var query by remember { mutableStateOf("") }
    var results by remember(selected) { mutableStateOf(emptyList<Pair<String,String>>()) }
    var status by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val api = p.value("api")
    fun approve(id: String,label: String) {
        m.put(field,(ids+id).distinct().joinToString(","))
        m.put("name:$id",label.ifBlank { id })
    }
    TextButton(back) { Text("← Home") }
    Title("Study library")
    Small("You choose what belongs here. No automatic classification. YouTube controls ads, player links and end screens. Playback needs internet.")
    Choices(p.subjects(),category) { category=it; player="" }
    if (player in ids) {
        Lesson(player)
        TextButton({ player="" }) { Text("Close video") }
    }
    Panel("Approved • $category") {
        ids.forEach { id ->
            Row(verticalAlignment=Alignment.CenterVertically) {
                TextButton({ player=id },Modifier.weight(1f)) { Text("▶  "+p.value("name:$id",id)) }
                TextButton({ m.put(field,(ids-id).joinToString(",")) }) { Text("Remove") }
            }
        }
        Field("YouTube watch link or video ID",input) { input=it }
        Field("Lesson name",title) { title=it }
        val id = videoId(input)
        Primary("Approve video",id != null) { approve(id!!,title); input=""; title="" }
    }
    Panel("Approved YouTube channels") {
        Field("Channel ID • UC…",channel) { channel=it.trim() }
        Primary("Approve channel",channelPattern.matches(channel)) {
            m.put("channels",(channels+channel).distinct().joinToString(",")); channel=""
        }
        if (channels.isNotEmpty()) {
            Choices(channels,selected) { selected=it }
            TextButton({ m.put("channels",(channels-selected).joinToString(",")) }) { Text("Remove selected channel") }
        }
        Small("Add a YouTube Data API key in Settings for channel search. Search returns embeddable 4–20 minute videos. Review results before approval.")
        Field("Search within selected channel",query) { query=it }
        Primary("Search YouTube",api.isNotBlank() && selected in channels && query.isNotBlank() && status != "Searching…") {
            val source = selected
            val term = query
            status = "Searching…"
            results = emptyList()
            scope.launch {
                val response = runCatching { withContext(Dispatchers.IO) { search(api,source,term) } }
                results = response.getOrDefault(emptyList())
                status = when {
                    response.isFailure -> "Search unavailable. Check your key, quota or connection, or approve a link."
                    results.isEmpty() -> "No matches."
                    else -> ""
                }
            }
        }
        Small(status)
        results.forEach { (video,label) ->
            Text(label)
            TextButton({ approve(video,label) }) { Text("Approve for $category") }
        }
    }
}
