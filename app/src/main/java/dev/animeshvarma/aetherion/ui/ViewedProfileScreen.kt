package dev.animeshvarma.aetherion.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.animeshvarma.aetherion.MainViewModel
import dev.animeshvarma.aetherion.profile.ViewedHighlight
import dev.animeshvarma.aetherion.profile.ViewedPost
import dev.animeshvarma.aetherion.profile.ViewedProfile
import java.text.NumberFormat
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewedProfileScreen(
    profile: ViewedProfile,
    mainViewModel: MainViewModel,
    onBack: () -> Unit
) {
    var selectedPost by remember { mutableStateOf<ViewedPost?>(null) }
    BackHandler { onBack() }

    Scaffold(
        modifier = Modifier.semantics { contentDescription = "viewed-profile" },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.semantics {
                            contentDescription = "viewed-profile-back"
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.ArrowBack,
                            contentDescription = "Back to plugin settings"
                        )
                    }
                },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (profile.isPrivate) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = "Private account",
                                modifier = Modifier
                                    .size(16.dp)
                                    .padding(end = 4.dp),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = "@${profile.username}",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics {
                                contentDescription = "viewed-profile-username"
                            }
                        )
                        if (profile.isVerified) {
                            Spacer(Modifier.width(6.dp))
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Verified",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.padding(2.dp)
                                )
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            item(span = { GridItemSpan(3) }) {
                ProfileHeader(profile = profile, mainViewModel = mainViewModel)
            }

            if (profile.highlights.isNotEmpty()) {
                item(span = { GridItemSpan(3) }) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        items(
                            items = profile.highlights,
                            key = { highlight -> "${highlight.title}:${highlight.coverUrl}" }
                        ) { highlight ->
                            ViewedHighlightBubble(
                                highlight = highlight,
                                mainViewModel = mainViewModel
                            )
                        }
                    }
                }
            }

            if (profile.posts.isEmpty()) {
                item(span = { GridItemSpan(3) }) {
                    Text(
                        text = if (profile.isPrivate) {
                            "This account is private. Only mutual followers can see its posts."
                        } else {
                            "No posts to show."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 40.dp)
                    )
                }
            } else {
                itemsIndexed(
                    items = profile.posts,
                    key = { index, post -> "post_${index}_${post.thumbnailUrl}" }
                ) { _, post ->
                    Box(
                        modifier = Modifier
                            .aspectRatio(1f)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .clickable { selectedPost = post }
                    ) {
                        NetworkImage(
                            url = post.thumbnailUrl,
                            viewModel = mainViewModel,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (post.mediaType == 8 || post.mediaType == 2) {
                            Surface(
                                color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(4.dp),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                            ) {
                                Text(
                                    text = if (post.mediaType == 8) "CAROUSEL" else "REEL",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.inverseOnSurface,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    selectedPost?.let { post ->
        AlertDialog(
            onDismissRequest = { selectedPost = null },
            title = {
                Text(
                    text = "@${profile.username}",
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Column {
                    NetworkImage(
                        url = post.thumbnailUrl,
                        viewModel = mainViewModel,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(MaterialTheme.shapes.medium)
                    )
                    if (post.likeCount != null || post.commentCount != null) {
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            post.likeCount?.let { likes ->
                                Text(
                                    text = "${NumberFormat.getIntegerInstance(Locale.US).format(likes)} likes",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            post.commentCount?.let { comments ->
                                Text(
                                    text = "${NumberFormat.getIntegerInstance(Locale.US).format(comments)} comments",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                    if (!post.caption.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = post.caption,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedPost = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun ProfileHeader(
    profile: ViewedProfile,
    mainViewModel: MainViewModel
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NetworkImage(
                url = profile.avatarUrl,
                viewModel = mainViewModel,
                modifier = Modifier
                    .size(84.dp)
                    .clip(CircleShape)
                    .border(
                        width = 2.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        shape = CircleShape
                    )
            )
            Spacer(Modifier.width(16.dp))
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                ViewedStat(count = profile.mediaCount, label = "posts")
                ViewedStat(count = profile.followerCount, label = "followers")
                ViewedStat(count = profile.followingCount, label = "following")
            }
        }

        Spacer(Modifier.height(12.dp))

        if (profile.fullName.isNotBlank()) {
            Text(
                text = profile.fullName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        if (!profile.category.isNullOrBlank()) {
            Text(
                text = profile.category,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary
            )
        }
        if (profile.biography.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = profile.biography,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        val linkUrls = buildList {
            profile.bioLinks.forEach { link ->
                link.url?.takeIf { it.isNotBlank() }?.let(::add)
            }
            profile.externalUrl?.takeIf { it.isNotBlank() }?.let { url ->
                if (none { it == url }) add(url)
            }
        }
        if (linkUrls.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            linkUrls.forEach { url ->
                Text(
                    text = url,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ViewedStat(count: Int, label: String) {
    val formatted = remember(count) {
        NumberFormat.getIntegerInstance(Locale.US).format(count)
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = formatted,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ViewedHighlightBubble(
    highlight: ViewedHighlight,
    mainViewModel: MainViewModel
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(68.dp)
    ) {
        NetworkImage(
            url = highlight.coverUrl,
            viewModel = mainViewModel,
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .border(
                    width = 1.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = CircleShape
                )
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = highlight.title.ifBlank { "Highlight" },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
