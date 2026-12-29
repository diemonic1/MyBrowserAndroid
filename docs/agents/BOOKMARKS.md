# Bookmarks and history

## Bookmarks
- `data/Bookmarks.kt` is an immutable tree in the sync form: `Items` = `bm/`, `Order` = `bmo/`. Change only through
  `AppData.changeBookmarks { it.put(…) / remove(…) / reorder(…) }`, the screen gets `inFolder`, `path`, `folders`, `search`, `find`.
- A record's folder (`parent`) and the folder where it is shown (`folderOf`) may differ: the folder vanished or a cycle formed. Any edit
  writes everyone to where they are shown (like `Capture` on the PC), otherwise an edit elsewhere would bring the cycle back.
- `put` with a known id is a change, with a new one an addition to the end of the folder. Another folder is a move to its end. A folder is not put inside itself.
- Deleting a folder removes all its content and their `bmo/`; an empty order is not written.
- "This page is bookmarked" is `find`, the address without `#anchor`, trailing `/` and case, like `BookmarkStore.Key` on the PC; `www.` is distinguished.
- A bookmark from the PC can have any address (`javascript:`, `chrome://`): only `http(s)` ones open (`openSaved`), on edit the old address is not checked.
- A list row: tap — open, long-press and release — menu, long-press and drag — reorder. Dragging in `LazyColumn`: before each
  reorder `requestScrollToItem`, otherwise the list scrolls away after its first row.
- Bookmark icons are `web/BookmarkIcons.kt`, as on the PC: first the page's own icon `bookmark-icons/p_<sha1 of Bookmarks.key>.png` (chosen or imported on the PC, arrives
  by sync), and only without it the site icon (`HOME.md`, from the site root, when the row is shown). For history the network is not asked.

## History
- `History.rows` splits records by days once per list; the day key carries a number: after the clock is changed a day may occur twice,
  and equal keys crash `LazyColumn`.
- Deletion by the user is `AppData.deleteHistory`: written at once, not after 10 seconds.
- Clearing: `ClearHistoryDialog`, `History.without`; the period is counted back from the moment the window was opened. The last choice is `Settings.clearHistoryPeriod`, this phone only.
- Search (`data/Find.kt`, shared with tabs and bookmarks) is computed off the main thread.

## Further
- What the user deleted and what the 5000 limit pushed out are told apart by sync, as on the PC: the history is full and a vanished record is not newer than the oldest one — it was pushed out.
- A bookmark icon cannot be chosen by hand on the phone, only on the PC.
