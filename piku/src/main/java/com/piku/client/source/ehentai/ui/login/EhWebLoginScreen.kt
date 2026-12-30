package com.piku.client.source.ehentai.ui.login

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.piku.client.core.ui.common.PikuLoadingIndicator
import com.piku.client.R
import com.piku.client.source.ehentai.data.auth.ehWebViewUserAgent
import com.piku.client.core.ui.theme.LocalDarkTheme
import com.piku.client.core.ui.theme.PikuColors
import com.piku.client.source.poipiku.ui.login.LoginErrorBanner
import com.piku.client.source.poipiku.ui.login.LoginGlassButton
import com.piku.client.source.poipiku.ui.login.LoginOverlay
import com.piku.client.source.poipiku.ui.login.LoginWebScreen
import com.piku.client.source.poipiku.ui.login.WebPageState

@Composable
fun EhWebLoginScreen(
    onBack: () -> Unit,
    onSuccess: () -> Unit,
    onCookieLoginClick: () -> Unit,
) {
    val viewModel: EhWebLoginViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val dark = LocalDarkTheme.current
    val context = LocalContext.current
    val webViewUserAgent = remember(context) { ehWebViewUserAgent(context) }

    LaunchedEffect(uiState) {
        if (uiState is EhWebLoginUiState.Success) onSuccess()
    }

    LoginWebScreen(
        title = stringResource(R.string.ehentai_web_login_title),
        url = viewModel.loginPageUrl,
        dark = dark,
        onBack = onBack,
        onNavigate = { false },
        userAgent = webViewUserAgent,
        onPageSettled = viewModel::onPageSettled,
        onRetry = viewModel::retry,
    ) { pageState, retryPage ->
        val state = uiState
        when {
            state is EhWebLoginUiState.Adopting -> LoginOverlay(dark = dark) {
                PikuLoadingIndicator(color = PikuColors.accent, size = 40.dp, strokeWidth = 2.dp)
                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.ehentai_web_login_adopting),
                    color = PikuColors.textSecondary,
                    fontSize = 13.sp,
                )
            }

            state is EhWebLoginUiState.Failed -> LoginOverlay(dark = dark) {
                LoginErrorBanner(stringResource(state.errorRes), dark)
                Spacer(Modifier.height(18.dp))
                LoginGlassButton(
                    text = stringResource(R.string.common_retry),
                    enabled = true,
                    loading = false,
                    onClick = retryPage,
                    dark = dark,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = onCookieLoginClick) {
                    Text(
                        text = stringResource(R.string.ehentai_cookie_title),
                        color = PikuColors.accent,
                        fontSize = 13.sp,
                    )
                }
            }

            pageState == WebPageState.FAILED -> LoginOverlay(dark = dark) {
                Text(
                    text = stringResource(R.string.ehentai_web_login_page_failed),
                    color = PikuColors.textSecondary,
                    fontSize = 13.sp,
                )
                Spacer(Modifier.height(18.dp))
                LoginGlassButton(
                    text = stringResource(R.string.common_retry),
                    enabled = true,
                    loading = false,
                    onClick = retryPage,
                    dark = dark,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = onCookieLoginClick) {
                    Text(
                        text = stringResource(R.string.ehentai_cookie_title),
                        color = PikuColors.accent,
                        fontSize = 13.sp,
                    )
                }
            }
        }
    }
}
