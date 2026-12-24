package app.thetahatch.tvhome.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.thetahatch.tvhome.nas.Kind
import app.thetahatch.tvhome.nas.NasEntry
import app.thetahatch.tvhome.nas.Names
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 右の一覧に、いまフォーカスを移す合図（at を変えるたびに 1 回）。target＝選ぶ物のパス（無ければ先頭）。 */
data class FocusAsk(val at: Int, val target: String? = null)

/**
 * 左に棚（または同じ段のフォルダ）、右になかみのサムネ（キッズホームのビデオと同じ形）。
 * 左で上下すると、少し待って右が変わる。右の左はしで ← を押すと、左のいま開いている行へ戻る。
 */
@Composable
fun NasPanes(
    kind: Kind,
    side: List<NasEntry>,
    selected: String?,
    list: List<NasEntry>,
    focus: FocusAsk,
    title: @Composable () -> Unit,
    notice: (@Composable () -> Unit)?,
    label: (NasEntry) -> String,
    sub: (NasEntry) -> String?,
    cached: (NasEntry) -> Bitmap?,
    cover: suspend (NasEntry) -> Bitmap?,
    onSide: (NasEntry, enter: Boolean) -> Unit,
    onEnter: (NasEntry) -> Unit,
    onMenu: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val p = LocalPalette.current
    val grid = rememberLazyGridState()
    val column = rememberLazyListState()
    val sideFr = remember { FocusRequester() }
    val gridFr = remember { FocusRequester() }
    var aim by remember { mutableIntStateOf(0) }
    var at by remember(selected) { mutableIntStateOf(0) }
    var sideAt by remember { mutableStateOf<String?>(null) }
    // 左の選び直しは、左で上下キーを押したときだけ（画面が入れかわって、たまたまフォーカスが来た分は数えない）
    var byKey by remember { mutableStateOf(false) }
    var asked by remember { mutableIntStateOf(0) }
    val two = side.isNotEmpty()
    val cols = when { kind == Kind.BOOK -> 1; two -> 4; kind == Kind.MUSIC -> 6; else -> 5 }

    suspend fun settle() { repeat(2) { withFrameNanos { } } }
    fun toGrid(i: Int) { scope.launch {
        if (list.isEmpty()) return@launch
        aim = i.coerceIn(0, list.size - 1)
        grid.scrollToItem((aim / cols) * cols)
        settle(); runCatching { gridFr.requestFocus() }
    } }
    fun toSide() { scope.launch {
        val i = side.indexOfFirst { it.path == selected }.coerceAtLeast(0)
        if (column.layoutInfo.visibleItemsInfo.none { it.index == i }) column.scrollToItem((i - 2).coerceAtLeast(0))
        settle(); runCatching { sideFr.requestFocus() }
    } }

    val ready = list.isNotEmpty()
    LaunchedEffect(focus.at, ready, two) {
        if (focus.at == asked) return@LaunchedEffect
        if (ready) { asked = focus.at; toGrid(list.indexOfFirst { it.path == focus.target }) }
    }
    LaunchedEffect(selected) { if (sideAt != null) grid.scrollToItem(0) }
    // 左の一覧は、開いている行が見えるように
    LaunchedEffect(side, selected) {
        val i = side.indexOfFirst { it.path == selected }
        if (sideAt == null && i > 0) column.scrollToItem((i - 2).coerceAtLeast(0))
    }
    // すばやく送っている間は読まない
    LaunchedEffect(sideAt) {
        val e = side.firstOrNull { it.path == sideAt } ?: return@LaunchedEffect
        if (e.path != selected) { delay(350); onSide(e, false) }
    }

    Column(
        Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            if (e.key == Key.Menu && e.type == KeyEventType.KeyUp) { onMenu(); true } else false
        }.padding(start = 40.dp, end = 40.dp, top = 20.dp),
    ) {
        title()
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxSize()) {
            if (two) {
                LazyColumn(
                    Modifier.width(214.dp).fillMaxHeight().onPreviewKeyEvent { e ->
                        if (e.key == Key.DirectionUp || e.key == Key.DirectionDown) byKey = true
                        if (e.key != Key.DirectionRight) return@onPreviewKeyEvent false
                        if (e.type == KeyEventType.KeyDown) {
                            val to = side.firstOrNull { it.path == sideAt }
                            if (to != null && to.path != selected) onSide(to, true) else toGrid(at)
                        }
                        true
                    },
                    state = column,
                    contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(side, key = { it.path }) { e ->
                        val on = e.path == selected
                        Focusable(
                            Modifier.fillMaxWidth(), { if (on) toGrid(at) else onSide(e, true) },
                            focusRequester = if (on) sideFr else null, scaleTo = 1.02f, onFocus = { if (byKey || on) sideAt = e.path },
                        ) { focused ->
                            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.width(5.dp).fillMaxHeight().background(if (on) p.accent else p.panel))
                                T(label(e), Modifier.padding(horizontal = 10.dp), size = 15.sp, lines = 2, color = if (on || focused) p.fg else p.muted,
                                    weight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                            }
                        }
                    }
                }
                Spacer(Modifier.width(18.dp))
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                notice?.invoke()
                LazyVerticalGrid(
                    GridCells.Fixed(cols),
                    Modifier.fillMaxSize().onPreviewKeyEvent { e ->
                        if (two && e.key == Key.DirectionLeft && at % cols == 0) { if (e.type == KeyEventType.KeyDown) toSide(); true } else false
                    },
                    state = grid,
                    contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(if (kind == Kind.BOOK) 0.dp else 12.dp),
                ) {
                    itemsIndexed(list, key = { _, e -> e.path }) { i, e ->
                        val fr = if (i == aim) gridFr else null
                        val seen = { at = i; sideAt = null; byKey = false }
                        if (kind == Kind.BOOK) BookRow(label(e), sub(e), e.dir, fr, seen) { onEnter(e) }
                        else NasTile(kind, e, label(e), sub(e), cached, cover, fr, seen) { onEnter(e) }
                    }
                }
            }
        }
    }
}

@Composable
private fun BookRow(title: String, sub: String?, dir: Boolean, fr: FocusRequester?, onFocus: () -> Unit, onClick: () -> Unit) {
    val p = LocalPalette.current
    Focusable(Modifier.fillMaxWidth().padding(vertical = 3.dp), onClick, focusRequester = fr, scaleTo = 1.02f, onFocus = onFocus) {
        Row(Modifier.fillMaxWidth().padding(16.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
            T((if (dir) "📁  " else "📖  ") + title, Modifier.weight(1f), size = 18.sp)
            sub?.let { T(it, size = 15.sp, color = p.accent) }
        }
    }
}

/** サムネの 1 つ。絵がまだ・無いときは絵文字。縦長の絵（ポスター）は切らずに収める。 */
@Composable
private fun NasTile(
    kind: Kind, e: NasEntry, title: String, sub: String?,
    cached: (NasEntry) -> Bitmap?, cover: suspend (NasEntry) -> Bitmap?,
    fr: FocusRequester?, onFocus: () -> Unit, onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val img by produceState(cached(e), e.path, e.mtime) { if (value == null) value = cover(e) }
    Focusable(Modifier.fillMaxWidth(), onClick, focusRequester = fr, scaleTo = 1.05f, onFocus = onFocus) { focused ->
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().aspectRatio(if (kind == Kind.MUSIC) 1f else 16f / 9f).background(p.raised), contentAlignment = Alignment.Center) {
                val b = img
                if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = if (kind == Kind.VIDEO && b.height > b.width) ContentScale.Fit else ContentScale.Crop)
                else T(if (e.dir && Names.season(e.name) == null) kind.icon else if (e.dir) "📂" else ITEM_ICON.getValue(kind), size = 28.sp)
                sub?.let {
                    Box(Modifier.align(Alignment.BottomStart).background(p.bg.copy(alpha = 0.75f)).padding(horizontal = 6.dp, vertical = 2.dp)) { T(it, size = 12.sp, color = p.accent) }
                }
            }
            Box(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                T(title, size = 14.sp, weight = if (focused) FontWeight.SemiBold else FontWeight.Normal, lines = 2)
            }
        }
    }
}

private val ITEM_ICON = mapOf(Kind.MUSIC to "♪", Kind.VIDEO to "▶", Kind.BOOK to "📖", Kind.PHOTO to "🖼")
