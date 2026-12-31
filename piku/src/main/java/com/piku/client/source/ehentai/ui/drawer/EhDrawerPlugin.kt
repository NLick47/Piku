package com.piku.client.source.ehentai.ui.drawer

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Language
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.piku.client.R
import com.piku.client.core.model.WorkSource
import com.piku.client.core.ui.drawer.DrawerContribution
import com.piku.client.core.ui.drawer.DrawerEntry
import com.piku.client.core.ui.drawer.DrawerScope
import com.piku.client.core.ui.drawer.DrawerSlot
import com.piku.client.core.ui.drawer.SourceDrawerPlugin
import com.piku.client.core.ui.theme.LocalDarkTheme
import com.piku.client.source.ehentai.data.auth.EhAuth
import com.piku.client.source.ehentai.data.remote.EhSite
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EhDrawerPlugin @Inject constructor(
    private val auth: EhAuth,
) : SourceDrawerPlugin {

    override val source = WorkSource.EHENTAI

    override val ownsAdultRow = true

    @Composable
    override fun contributions(scope: DrawerScope): List<DrawerContribution> {
        val site by auth.site.collectAsStateWithLifecycle()
        val loggedIn = scope.account?.loggedIn == true
        val dark = LocalDarkTheme.current
        return listOf(
            DrawerContribution(
                slot = DrawerSlot.Source,
                entries = listOf(
                    DrawerEntry(
                        icon = Icons.Outlined.Language,
                        label = stringResource(R.string.ehentai_site_label),
                        trailing = stringResource(site.labelRes()),
                        onClick = {
                            scope.openOverlay(closeDrawer = false) { onDismiss, _ ->
                                EhSiteSettingsSheet(
                                    current = site,
                                    loggedIn = loggedIn,
                                    onSelect = auth::selectSite,
                                    onDismiss = onDismiss,
                                    dark = dark,
                                )
                            }
                        },
                    ),
                ),
            ),
        )
    }
}

internal fun EhSite.labelRes(): Int = when (this) {
    EhSite.EHENTAI -> R.string.ehentai_site_main
    EhSite.EXHENTAI -> R.string.ehentai_site_ex
}
