package com.piku.client.source.ehentai.ui.login

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.piku.client.R
import com.piku.client.core.ui.theme.LocalDarkTheme
import com.piku.client.core.ui.theme.PikuColors
import com.piku.client.source.poipiku.ui.login.LoginErrorBanner
import com.piku.client.source.poipiku.ui.login.LoginGlassButton
import com.piku.client.source.poipiku.ui.login.glassFieldColors

@Composable
fun EhCookieLoginScreen(
    onBack: () -> Unit,
    onSuccess: () -> Unit,
) {
    val viewModel: EhCookieLoginViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val dark = LocalDarkTheme.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val clipboard = LocalClipboardManager.current
    val passHashFocusRequester = remember { FocusRequester() }
    val fieldShape = RoundedCornerShape(18.dp)
    val fieldColors = glassFieldColors(dark)
    val loading = uiState is EhCookieLoginUiState.Loading

    LaunchedEffect(viewModel.loggedIn) {
        if (viewModel.loggedIn) onSuccess()
    }

    EhLoginScaffold(onBack = onBack) { cardModifier ->
        EhLoginCard(dark = dark, modifier = cardModifier) {
            EhLoginMark()
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.ehentai_cookie_title),
                color = PikuColors.textPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(22.dp))

            OutlinedTextField(
                value = viewModel.memberId,
                onValueChange = viewModel::onMemberIdChange,
                placeholder = { Text("ipb_member_id") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { passHashFocusRequester.requestFocus() }),
                shape = fieldShape,
                colors = fieldColors,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = viewModel.passHash,
                onValueChange = viewModel::onPassHashChange,
                placeholder = { Text("ipb_pass_hash") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = {
                        keyboardController?.hide()
                        viewModel.submit()
                    },
                ),
                shape = fieldShape,
                colors = fieldColors,
                modifier = Modifier
                    .focusRequester(passHashFocusRequester)
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
            )

            val state = uiState
            if (state is EhCookieLoginUiState.Error) {
                Spacer(Modifier.height(14.dp))
                LoginErrorBanner(stringResource(state.errorRes), dark)
            }

            Spacer(Modifier.height(20.dp))
            LoginGlassButton(
                text = stringResource(R.string.ehentai_login_submit),
                enabled = !loading && viewModel.memberId.isNotBlank() && viewModel.passHash.isNotBlank(),
                loading = loading,
                onClick = {
                    keyboardController?.hide()
                    viewModel.submit()
                },
                dark = dark,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            TextButton(
                onClick = { viewModel.fillFromClipboard(clipboard.getText()?.text) },
                enabled = !loading,
            ) {
                Text(
                    text = stringResource(R.string.ehentai_cookie_clipboard),
                    color = PikuColors.accent,
                    fontSize = 13.sp,
                )
            }
        }
    }
}
