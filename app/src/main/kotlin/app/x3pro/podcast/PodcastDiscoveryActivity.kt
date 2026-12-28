package app.x3pro.podcast

import android.graphics.BitmapFactory
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.x3pro.R
import app.x3pro.net.HttpGet
import app.x3pro.ui.theme.X3ProTheme
import kotlin.concurrent.thread

class PodcastDiscoveryActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(app.x3pro.i18n.AppLanguage.wrap(newBase))
    }

    private var query by mutableStateOf("")
    private var selectedCategory by mutableStateOf(FrenchPodcastCategories.all.first())
    private var results by mutableStateOf(emptyList<PodcastDirectoryItem>())
    private var saved by mutableStateOf(emptyList<PodcastDirectoryItem>())
    private var episodes by mutableStateOf(emptyList<Episode>())
    private var details by mutableStateOf<PodcastDirectoryItem?>(null)
    private var loading by mutableStateOf(false)
    private var message by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        saved = PodcastLibrary.saved(this)
        setContent { X3ProTheme { PodcastDiscoveryScreen() } }
        loadCategory(selectedCategory)
    }

    private fun search() = load { PodcastLibrary.search(this, query.ifBlank { "podcast francais" }) }

    private fun loadCategory(category: PodcastCategory) {
        selectedCategory = category
        load { PodcastLibrary.category(this, category) }
    }

    private fun load(block: () -> List<PodcastDirectoryItem>) {
        loading = true
        message = ""
        thread(name = "podcast-discovery") {
            val r = runCatching(block)
            runOnUiThread {
                loading = false
                results = r.getOrDefault(emptyList())
                message = r.exceptionOrNull()?.message.orEmpty()
            }
        }
    }

    private fun loadEpisodes() {
        loading = true
        thread(name = "podcast-episodes") {
            val r = runCatching { PodcastLibrary.latestEpisodes(this) }
            runOnUiThread {
                loading = false
                episodes = r.getOrDefault(emptyList())
                message = r.exceptionOrNull()?.message.orEmpty()
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun PodcastDiscoveryScreen() {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = { Text(getString(R.string.podcast_discovery_title)) },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            },
        ) { inner ->
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize().padding(inner).padding(horizontal = 18.dp, vertical = 10.dp),
            ) {
                item { SearchRow() }
                item { QuickRows() }
                item { CategoryRow() }
                if (loading) item { LoadingRow() }
                if (message.isNotBlank()) item { Text(message, color = MaterialTheme.colorScheme.error) }
                details?.let { item { DetailCard(it) } }
                if (saved.isNotEmpty()) {
                    item { SectionTitle(getString(R.string.podcast_saved)) }
                    items(saved) { PodcastCard(it) }
                }
                if (episodes.isNotEmpty()) {
                    item { SectionTitle(getString(R.string.podcast_latest_episodes)) }
                    items(episodes) { EpisodeCard(it) }
                }
                if (results.isNotEmpty()) {
                    item { SectionTitle(selectedCategory.title) }
                    items(results) { PodcastCard(it) }
                }
            }
        }
    }

    @Composable private fun SearchRow() {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(getString(R.string.podcast_search)) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.size(10.dp))
            Button(onClick = { search() }, modifier = Modifier.height(56.dp)) { Text(getString(R.string.podcast_search_button)) }
        }
    }

    @Composable private fun QuickRows() {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Chip(getString(R.string.podcast_new)) { load { PodcastLibrary.newShows(this@PodcastDiscoveryActivity) } } }
            item { Chip(getString(R.string.podcast_popular)) { load { PodcastLibrary.popular(this@PodcastDiscoveryActivity) } } }
            item { Chip(getString(R.string.podcast_latest_episodes)) { loadEpisodes() } }
        }
    }

    @Composable private fun CategoryRow() {
        Column {
            SectionTitle(getString(R.string.podcast_categories))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(FrenchPodcastCategories.all) { category -> Chip(category.title) { loadCategory(category) } }
            }
        }
    }

    @Composable private fun PodcastCard(item: PodcastDirectoryItem) {
        val context = LocalContext.current
        val selected = PodcastLibrary.selectedUrl(context) == item.feedUrl
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
            modifier = Modifier.fillMaxWidth().clickable { details = item },
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(item)
                Spacer(Modifier.size(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(item.author, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    val desc = item.description.ifBlank { item.categories.joinToString(" · ") }
                    if (desc.isNotBlank()) Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = {
                    PodcastLibrary.select(context, item)
                    saved = PodcastLibrary.saved(context)
                    details = item
                    Toast.makeText(context, R.string.podcast_subscribed, Toast.LENGTH_SHORT).show()
                }) { Text(if (selected) getString(R.string.podcast_selected) else getString(R.string.podcast_subscribe)) }
            }
        }
    }

    @Composable private fun DetailCard(item: PodcastDirectoryItem) {
        Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Cover(item)
                    Spacer(Modifier.size(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.title, style = MaterialTheme.typography.titleLarge)
                        Text(item.author, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (item.description.isNotBlank()) Text(item.description, maxLines = 5, overflow = TextOverflow.Ellipsis)
                if (item.categories.isNotEmpty()) Text(item.categories.joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(item.feedUrl, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    @Composable private fun Cover(item: PodcastDirectoryItem) {
        var image by remember(item.artworkUrl) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
        if (image == null && item.artworkUrl.isNotBlank()) {
            thread(name = "podcast-cover") {
                val bytes = runCatching { HttpGet.bytes(item.artworkUrl, 8_000, 8_000, 512 * 1024, accept = null, followRedirects = true) }.getOrNull()
                val bmp = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                if (bmp != null) runOnUiThread { image = bmp.asImageBitmap() }
            }
        }
        Box(Modifier.size(60.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            val bmp = image
            if (bmp != null) Image(bmp, null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Text(item.title.take(1), style = MaterialTheme.typography.titleLarge)
        }
    }

    @Composable private fun EpisodeCard(item: Episode) {
        Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (item.subtitle.isNotBlank()) Text(item.subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (item.description.isNotBlank()) Text(item.description, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    @Composable private fun SectionTitle(text: String) {
        Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 4.dp))
    }

    @Composable private fun Chip(text: String, onClick: () -> Unit) {
        Box(
            Modifier.clip(RoundedCornerShape(999.dp)).background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) { Text(text, style = MaterialTheme.typography.labelLarge) }
    }

    @Composable private fun LoadingRow() {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.size(10.dp))
            Text(getString(R.string.podcast_loading))
        }
    }
}
