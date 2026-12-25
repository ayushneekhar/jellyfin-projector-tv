package com.neekhar.jellyfinprojectortv.ui.person

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.neekhar.jellyfinprojectortv.core.theme.TvColors
import com.neekhar.jellyfinprojectortv.core.ui.*
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import kotlinx.coroutines.launch

@Composable
fun PersonScreen(
    viewModel: PersonViewModel,
    personName: String,
    personImageUrl: String?,
    onBack: () -> Unit,
    onOpenItem: (MediaItem) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val profile = state.details
    val bio = profile?.biography
    var showBio by remember { mutableStateOf(false) }
    val back = remember { FocusRequester() }
    LaunchedEffect(Unit) { back.requestFocusWithRetry() }

    LazyColumn(
        Modifier.fillMaxSize().background(TvColors.bg),
        contentPadding = PaddingValues(vertical = 26.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item {
            Row(
                Modifier.padding(horizontal = 40.dp),
                horizontalArrangement = Arrangement.spacedBy(26.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(144.dp).clip(CircleShape).background(TvColors.surfaceRaised),
                    contentAlignment = Alignment.Center,
                ) {
                    val initials = personName.split(' ').filter { it.isNotEmpty() }
                        .take(2).joinToString("") { it.take(1) }.uppercase()
                    Text(initials, color = TvColors.text, fontSize = 38.sp)
                    AsyncImage(
                        model = profile?.imageUrl ?: personImageUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(personName, color = TvColors.text, fontWeight = FontWeight.Bold, fontSize = 32.sp)
                    val metadata = listOfNotNull(
                        profile?.birthDate?.let { "Born ${it.take(4)}" },
                        profile?.birthplace,
                    )
                    if (metadata.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            metadata.forEach {
                                Text(
                                    it, color = TvColors.text, fontSize = 14.sp,
                                    modifier = Modifier.background(TvColors.surfaceRaised, CircleShape)
                                        .padding(horizontal = 12.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                    if (bio != null) {
                        Text(bio, color = TvColors.textDim, fontSize = 16.sp, lineHeight = 21.sp,
                            maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        TvButton("Back", onBack, Modifier.focusRequester(back), compact = true)
                        if (bio != null) TvButton("Read biography", { showBio = true }, compact = true)
                        if (state.error != null) TvButton("Retry", viewModel::load, compact = true)
                    }
                }
            }
        }
        val message = when {
            state.loading -> "Loading filmography…"
            state.error != null -> state.error
            state.rails.isEmpty() -> "No movies or TV shows in your library for this person."
            else -> null
        }
        if (message != null) item {
            Text(message, Modifier.padding(horizontal = 40.dp), color = TvColors.textDim)
        }
        items(state.rails, key = { it.title }) { rail ->
            Column {
                TvSectionHeader(rail.title, Modifier.padding(horizontal = 40.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 40.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(rail.items, key = { it.id }) { item ->
                        TvPosterCard(item, onClick = { onOpenItem(item) }, width = 132.dp)
                    }
                }
            }
        }
    }
    if (showBio && bio != null) {
        Dialog(onDismissRequest = { showBio = false }) {
            val scroll = rememberScrollState()
            val scope = rememberCoroutineScope()
            val close = remember { FocusRequester() }
            LaunchedEffect(Unit) { close.requestFocusWithRetry() }
            Column(
                Modifier.fillMaxHeight(.85f).background(TvColors.surface, RoundedCornerShape(18.dp))
                    .padding(24.dp).onPreviewKeyEvent { event ->
                        val direction = when (event.key) {
                            Key.DirectionDown -> 1
                            Key.DirectionUp -> -1
                            else -> return@onPreviewKeyEvent false
                        }
                        if (event.type == KeyEventType.KeyDown) {
                            scope.launch { scroll.scrollTo(scroll.value + direction * scroll.viewportSize / 3) }
                        }
                        true
                    },
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(personName, color = TvColors.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(bio, Modifier.weight(1f).verticalScroll(scroll), color = TvColors.text,
                    fontSize = 17.sp, lineHeight = 24.sp)
                TvButton("Close", { showBio = false }, Modifier.focusRequester(close), compact = true)
            }
        }
    }
}
