package com.piku.client.source.ao3.ui.author

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.piku.client.R
import com.piku.client.core.model.Work
import com.piku.client.core.ui.common.GlassCard
import com.piku.client.core.ui.common.LoaderDots
import com.piku.client.core.ui.common.PikuBackButton
import com.piku.client.core.ui.common.TextWorkBlurb
import com.piku.client.core.ui.detail.linkify
import com.piku.client.core.ui.theme.GlassHeaderTintDark
import com.piku.client.core.ui.theme.GlassHeaderTintLight
import com.piku.client.core.ui.theme.HomeBgBottomDark
import com.piku.client.core.ui.theme.HomeBgBottomLight
import com.piku.client.core.ui.theme.HomeBgTopDark
import com.piku.client.core.ui.theme.HomeBgTopLight
import com.piku.client.core.ui.theme.LocalDarkTheme
import com.piku.client.core.ui.theme.PikuColors
import com.piku.client.core.ui.theme.PikuLayout
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
fun Ao3AuthorScreen(
    onBack: () -> Unit,
    onWorkClick: (Work) -> Unit,
    dark: Boolean = LocalDarkTheme.current,
    viewModel: Ao3AuthorViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: -1) to info.totalItemsCount
        }
            .distinctUntilChanged()
            .collect { (last, total) ->
                if (total > 0 && last >= total - 3) viewModel.loadMore()
            }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    if (dark) listOf(HomeBgTopDark, HomeBgBottomDark)
                    else listOf(HomeBgTopLight, HomeBgBottomLight),
                ),
            ),
    ) {
        Column(Modifier.fillMaxSize()) {
            AuthorTopBar(
                title = state.displayName,
                subtitle = state.user
                    .takeIf { it.isNotBlank() && it != state.displayName }
                    ?.let { "@$it" },
                onBack = onBack,
                dark = dark,
            )
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = PikuLayout.ScreenInset,
                    end = PikuLayout.ScreenInset,
                    top = 12.dp,
                    bottom = 40.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "header") {
                    AuthorHeaderCard(state = state, dark = dark)
                }
                when {
                    state.loading && state.works.isEmpty() -> item(key = "loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 36.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            LoaderDots(dark = dark)
                        }
                    }
                    state.errorRes != null && state.works.isEmpty() -> item(key = "error") {
                        AuthorErrorState(
                            errorRes = state.errorRes ?: R.string.home_error_network,
                            retryable = state.retryable,
                            onRetry = viewModel::retry,
                        )
                    }
                    else -> {
                        item(key = "works_title") {
                            Text(
                                text = state.worksCount
                                    ?.let { stringResource(R.string.ao3_author_works_count, it) }
                                    ?: stringResource(R.string.ao3_author_works),
                                color = PikuColors.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                            )
                        }
                        if (state.works.isEmpty() && state.endReached) {
                            item(key = "empty") {
                                Text(
                                    text = stringResource(R.string.ao3_author_empty),
                                    color = PikuColors.textSecondary,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(vertical = 24.dp),
                                )
                            }
                        }
                        items(state.works, key = { it.id }) { work ->
                            TextWorkBlurb(
                                work = work,
                                onToggleFavorite = viewModel::toggleFavorite,
                                onClick = onWorkClick,
                                dark = dark,
                            )
                        }
                        item(key = "footer") {
                            AuthorListFooter(
                                state = state,
                                onRetry = viewModel::retryLoadMore,
                                dark = dark,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthorTopBar(
    title: String,
    subtitle: String?,
    onBack: () -> Unit,
    dark: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .background(if (dark) GlassHeaderTintDark else GlassHeaderTintLight)
            .border(BorderStroke(0.5.dp, PikuColors.border))
            .padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PikuBackButton(
            onClick = onBack,
            dark = dark,
            contentDescription = stringResource(R.string.back),
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = PikuColors.textPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    color = PikuColors.textFaint,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AuthorHeaderCard(state: Ao3AuthorUiState, dark: Boolean) {
    val profile = state.profile
    val bio = profile?.bio.orEmpty()
    var expanded by rememberSaveable(state.user) { mutableStateOf(false) }
    val bioLong = bio.length > 150 || bio.count { it == '\n' } > 5

    GlassCard(
        dark = dark,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AuthorAvatar(
                    iconUrl = profile?.iconUrl,
                    name = state.displayName,
                    dark = dark,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = state.displayName,
                        color = PikuColors.textPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (state.user.isNotBlank() && state.user != state.displayName) {
                        Text(
                            text = "@${state.user}",
                            color = PikuColors.textSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    profile?.joinedAt?.takeIf { it.isNotBlank() }?.let { joined ->
                        Text(
                            text = stringResource(R.string.ao3_author_joined, joined),
                            color = PikuColors.textFaint,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }

            val pseuds = profile?.pseuds.orEmpty()
            if (pseuds.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.ao3_author_pseuds),
                    color = PikuColors.textFaint,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    pseuds.forEach { pseud ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (dark) Color(0x1FFFFFFF) else Color(0x0F000000))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = pseud,
                                color = PikuColors.textSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            if (bio.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = linkify(bio, dark) { _, _, _ -> },
                    color = PikuColors.textPrimary,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    maxLines = if (expanded || !bioLong) Int.MAX_VALUE else 7,
                    overflow = TextOverflow.Ellipsis,
                )
                if (bioLong) {
                    Text(
                        text = stringResource(
                            if (expanded) R.string.detail_show_less else R.string.detail_show_more,
                        ),
                        color = PikuColors.controlAccent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { expanded = !expanded }
                            .padding(vertical = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AuthorAvatar(iconUrl: String?, name: String, dark: Boolean) {
    val usableIcon = !iconUrl.isNullOrBlank() &&
        !iconUrl.contains("icon_user.png") &&
        !iconUrl.contains("default_user")
    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(CircleShape)
            .background(if (dark) Color(0xFF33302C) else Color(0xFFEDE9E3)),
        contentAlignment = Alignment.Center,
    ) {
        if (usableIcon) {
            AsyncImage(
                model = iconUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text(
                text = name.trim().take(1).uppercase().ifBlank { "?" },
                color = PikuColors.textSecondary,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun AuthorErrorState(
    errorRes: Int,
    retryable: Boolean,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(errorRes),
            color = PikuColors.textSecondary,
            fontSize = 14.sp,
        )
        if (retryable) {
            Spacer(Modifier.height(14.dp))
            val shape = RoundedCornerShape(14.dp)
            Box(
                modifier = Modifier
                    .clip(shape)
                    .background(PikuColors.surface)
                    .border(BorderStroke(0.5.dp, PikuColors.border), shape)
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 24.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.common_retry),
                    color = PikuColors.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun AuthorListFooter(
    state: Ao3AuthorUiState,
    onRetry: () -> Unit,
    dark: Boolean,
) {
    when {
        state.loadingMore -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            LoaderDots(dark = dark)
        }
        state.loadMoreFailed -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.home_load_more_failed),
                color = PikuColors.controlAccent,
                fontSize = 13.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        state.endReached && state.works.isNotEmpty() -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.home_no_more),
                color = PikuColors.textFaint,
                fontSize = 12.sp,
            )
        }
    }
}
