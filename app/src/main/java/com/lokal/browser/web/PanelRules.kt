package com.lokal.browser.web

/** When the bottom panel hides and comes back (docs/agents/WEBVIEW.md). Distances in pixels. */
class PanelRules(private val threshold: Int) {
    var shown = true
        private set
    private var travelled = 0

    /** The page moved by [dy] (down is positive) and stands at [y]. A [shortened] page has nothing under the panel, so it stays. */
    fun onScroll(dy: Int, y: Int, shortened: Boolean = false) {
        if (y <= 0 || shortened) return show()
        if (dy == 0) return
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
         * Must the page be shortened by the panel's height: it doesn't scroll, or by less than [slack], too little to hide the panel, so its
         * bottom would never be seen.
         * A shortened page is given the whole screen back only when it wouldn't fit there, or it would jump back and forth.
         */
        fun mustShorten(shortened: Boolean, contentHeight: Int, fullHeight: Int, slack: Int = 1): Boolean =
            if (contentHeight > fullHeight + slack) false else shortened || contentHeight > 0
    }
}
