package com.lokal.browser.web

/** When the bottom panel hides and comes back (docs/agents/WEBVIEW.md). Distances in pixels. */
class PanelRules(private val threshold: Int) {
    var shown = true
        private set
    private var travelled = 0

    /** The page moved by [dy] (down is positive) and stands at [y]. [atEnd] — at its very bottom; [stays] — there is too little to scroll, see [mustStay]. */
    fun onScroll(dy: Int, y: Int, atEnd: Boolean = false, stays: Boolean = false) {
        if (y <= 0 || stays) return show()
        // The page has grown in place of the panel and moved back by itself: a finger would have taken it away from the end.
        if (dy == 0 || dy < 0 && atEnd) return
        if ((dy > 0) != (travelled > 0)) travelled = 0
        travelled += dy
        if (travelled >= threshold) shown = false else if (travelled <= -threshold) shown = true
    }

    fun show() {
        shown = true
        travelled = 0
    }

    companion object {
        /**
         * The panel takes its place from the page (docs/agents/WEBVIEW.md). Without it the page of [fullHeight] would not scroll, or by less than
         * [slack], and there would be no way to bring the panel back.
         */
        fun mustStay(contentHeight: Int, fullHeight: Int, slack: Int): Boolean = contentHeight <= fullHeight + slack
    }
}
