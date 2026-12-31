package com.piku.client.core.ui.shell

internal class LazyPageImageRecovery(
    private val maxRefreshes: Int = DEFAULT_MAX_REFRESHES,
) {
    private class PageState {
        var refreshes = 0
        var refreshing = false
        val handledUrls = HashSet<String>()
    }

    private val pages = HashMap<Int, PageState>()

    fun shouldRefresh(page: Int, failedUrl: String, currentUrls: Set<String>): Boolean {
        if (failedUrl !in currentUrls) return false
        val state = pages.getOrPut(page) { PageState() }
        if (state.refreshing) return false
        if (!state.handledUrls.add(failedUrl)) return false
        if (state.refreshes >= maxRefreshes) return false
        state.refreshes++
        state.refreshing = true
        return true
    }

    fun refreshFinished(page: Int) {
        pages[page]?.refreshing = false
    }

    fun onImageLoaded(page: Int, loadedUrl: String, currentUrls: Set<String>) {
        if (loadedUrl !in currentUrls) return
        pages.remove(page)
    }

    fun clear() {
        pages.clear()
    }

    companion object {
        const val DEFAULT_MAX_REFRESHES = 2
    }
}
