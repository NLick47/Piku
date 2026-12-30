package com.piku.client.core.ui.downloads

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.piku.client.R
import com.piku.client.core.reader.ReaderImageActionSheet
import com.piku.client.core.reader.ViewerOverlay
import com.piku.client.core.storage.media.ShareTargets
import com.piku.client.core.ui.common.FeedbackHost
import com.piku.client.core.ui.common.PikuLoadingOverlay
import kotlinx.coroutines.launch

@Composable
fun DownloadReaderScreen(onClose: () -> Unit) {
    val viewModel: DownloadReaderViewModel = hiltViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val actionState by viewModel.actionState.collectAsStateWithLifecycle()
    val shareRequest by viewModel.shareRequest.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var actionPage by remember { mutableStateOf(-1) }
    var pendingSavePage by remember { mutableStateOf(-1) }
    var pendingSaveAll by remember { mutableStateOf(false) }
    val permissionDeniedMessage = stringResource(R.string.detail_save_permission_denied)

    fun hasSavePermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val page = pendingSavePage
        when {
            granted && pendingSaveAll -> viewModel.saveAllPages()
            granted && page >= 0 -> viewModel.savePage(page)
            !granted && (page >= 0 || pendingSaveAll) ->
                scope.launch { snackbarHostState.showSnackbar(permissionDeniedMessage) }
        }
        pendingSavePage = -1
        pendingSaveAll = false
    }

    fun requestSave(page: Int) {
        if (hasSavePermission()) {
            viewModel.savePage(page)
        } else {
            pendingSavePage = page
            permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    fun requestSaveAll() {
        if (hasSavePermission()) {
            viewModel.saveAllPages()
        } else {
            pendingSaveAll = true
            permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    LaunchedEffect(state) {
        if (state is DownloadReaderViewModel.ReaderState.Missing) onClose()
    }

    LaunchedEffect(shareRequest) {
        val request = shareRequest ?: return@LaunchedEffect
        val target = request.targetPackage
        fun baseIntent(): Intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            putExtra(Intent.EXTRA_STREAM, request.uri)
            if (request.shareText.isNotBlank()) putExtra(Intent.EXTRA_TEXT, request.shareText)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(context.contentResolver, "shared_image", request.uri)
        }
        fun openChooser(): Boolean = runCatching {
            context.startActivity(Intent.createChooser(baseIntent(), null))
            true
        }.getOrDefault(false)
        val started = try {
            if (target != null) {
                val intent = baseIntent().apply { setPackage(target) }
                if (ShareTargets.isResolvable(context, intent)) {
                    runCatching { context.startActivity(intent); true }.getOrDefault(false)
                } else {
                    false
                }
            } else {
                openChooser()
            }
        } catch (_: Exception) {
            false
        }
        if (!started) {
            if (target != null) {
                if (!ShareTargets.isInstalled(context, target)) {
                    val appName = when (target) {
                        ShareTargets.WECHAT -> context.getString(R.string.detail_share_wechat)
                        ShareTargets.QQ -> context.getString(R.string.detail_share_qq)
                        else -> target
                    }
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            context.getString(R.string.detail_share_target_missing, appName),
                        )
                    }
                }
                if (!openChooser()) {
                    scope.launch {
                        snackbarHostState.showSnackbar(context.getString(R.string.detail_share_failed))
                    }
                }
            } else if (!openChooser()) {
                scope.launch {
                    snackbarHostState.showSnackbar(context.getString(R.string.detail_share_failed))
                }
            }
        }
        actionPage = -1
        viewModel.clearShareRequest()
    }

    val ready = state as? DownloadReaderViewModel.ReaderState.Ready
    if (ready == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            if (state is DownloadReaderViewModel.ReaderState.Loading) {
                PikuLoadingOverlay(color = Color.White, size = 24.dp)
            }
        }
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ViewerOverlay(
            page = ready.startPage,
            images = ready.images,
            title = ready.title,
            settings = settings,
            onSettingsChange = viewModel::setSettings,
            onClose = onClose,
            onLongPressImage = { actionPage = it },
            hasImageModel = false,
            imageTranslating = false,
            imageTranslated = false,
            translatedImages = emptyMap(),
            onImageTranslateClick = {},
            onPageChanged = viewModel::saveProgress,
        )

        if (actionPage >= 0) {
            val wechatInstalled = remember(context) { ShareTargets.isInstalled(context, ShareTargets.WECHAT) }
            val qqInstalled = remember(context) { ShareTargets.isInstalled(context, ShareTargets.QQ) }
            val wechatIcon = remember(context) { ShareTargets.appIcon(context, ShareTargets.WECHAT) }
            val qqIcon = remember(context) { ShareTargets.appIcon(context, ShareTargets.QQ) }
            ReaderImageActionSheet(
                imageCount = ready.images.size,
                sharingImage = actionState.sharing,
                sharingTargetPackage = actionState.sharingTargetPackage,
                wechatInstalled = wechatInstalled,
                qqInstalled = qqInstalled,
                wechatIcon = wechatIcon,
                qqIcon = qqIcon,
                translateAvailable = false,
                translateLoading = false,
                translateEnabled = false,
                translateTranslated = false,
                translateShowingTranslation = false,
                onDismiss = {
                    if (actionState.sharing) viewModel.cancelShare()
                    actionPage = -1
                },
                onSave = {
                    val page = actionPage
                    actionPage = -1
                    if (page >= 0) requestSave(page)
                },
                onSaveAll = {
                    actionPage = -1
                    requestSaveAll()
                },
                onTranslate = {},
                onShareToWechat = {
                    if (actionPage >= 0) viewModel.sharePage(actionPage, ShareTargets.WECHAT)
                },
                onShareToQQ = {
                    if (actionPage >= 0) viewModel.sharePage(actionPage, ShareTargets.QQ)
                },
                onShareMore = {
                    if (actionPage >= 0) viewModel.sharePage(actionPage, null)
                },
            )
        }

        FeedbackHost(channel = viewModel.feedback, snackbarHostState = snackbarHostState)
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 96.dp),
        )
    }
}
