package app.vivy.android

import androidx.compose.foundation.*
import androidx.compose.animation.core.*
import app.vivy.android.OpheliaWriter.Stage
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlin.math.sin

@Composable
internal fun LibraryGlyph(ink: Color) {
    Canvas(Modifier.size(21.dp)) {
        val u = size.width / 21
        for (x in listOf(3f,8f,14f)) drawLine(ink, Offset(x*u, if(x==8f) 2*u else 4*u),
            Offset((if (x==14f) 18f else x)*u,18*u), 2.5f*u, StrokeCap.Round)
    }
}

@Composable
private fun OpenBook() {
    Canvas(Modifier.widthIn(max = 244.dp).fillMaxWidth(.8f).aspectRatio(1.64f)) {
        val w = size.width
        val h = size.height
        val fold = w/2
        drawOval(Color.Black.copy(.09f), Offset(.02f*w, .72f*h), Size(.96f*w, .22f*h))
        for (side in listOf(-1,1)) {
            for (i in 0..7) {
                val lift = i / 7f
                val edge = fold + side * w * (.49f - .12f*lift*lift)
                val mid = fold + side * w * .19f
                val y = h*(.34f-.30f*lift)
                val spine = h*(.47f-.09f*lift)
                val depth = h*(.46f+.07f*lift)
                val leaf = Path().apply {
                    moveTo(fold, spine)
                    quadraticTo(mid, y-.02f*h, edge, y)
                    lineTo(edge, y+depth)
                    quadraticTo(mid, y+depth-.02f*h, fold, spine+depth)
                    close()
                }
                if (i == 0) drawPath(leaf, Color(0xff443255))
                else {
                    drawPath(leaf, Brush.linearGradient(listOf(Color(0xffbfb0ac),
                        if (side < 0) Color(0xfffcf3e5) else Color(0xfff3e9dc),Color(0xffe8dece)),
                        Offset(fold,0f),Offset(edge,0f)))
                    drawPath(leaf, Color(0xffac9d93).copy(.6f), style = androidx.compose.ui.graphics.drawscope.Stroke(.5.dp.toPx()))
                }
            }
        }
        val ribbon = Path().apply {
            moveTo(fold,.35f*h)
            quadraticTo(.57f*w, .21f*h, .66f*w,.16f*h)
            lineTo(.66f*w,.78f*h)
            lineTo(.64f*w,.74f*h)
            lineTo(.62f*w,.81f*h)
            lineTo(.62f*w,.21f*h)
            close()
        }
        drawPath(ribbon,Color(0xff684d83))
    }
}

@Composable
internal fun ShelfStatus(label: String, working: Boolean, action: (@Composable () -> Unit)? = null) {
    val ink = MaterialTheme.colorScheme.onSurface
    val accent = if (ink.luminance() < .45f) Color(0xff684687) else Color(0xffd6bcea)
    val turn = remember { Animatable(0f) }
    LaunchedEffect(working) {
        turn.snapTo(0f)
        if (!working || !android.animation.ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
        delay(220)
        turn.animateTo(1f, infiniteRepeatable(tween(1750, easing = FastOutSlowInEasing)))
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (working) {
            Canvas(Modifier.size(28.dp)) {
                val u = size.width/28
                val base = Offset(14*u,23*u)
                for (x in listOf(2f,26f,26f-24f*turn.value)) {
                    val y = if (x == 2f || x == 26f) 6f else 6f-5f*sin(turn.value*3.14159f)
                    val sheet = Path().apply {
                        moveTo(14*u,9*u)
                        quadraticTo((x+14)*.5f*u,y*u,x*u,y*u)
                        lineTo(x*u,(y+14)*u)
                        quadraticTo((x+14)*.5f*u,(y+14)*u,base.x,base.y)
                        close()
                    }
                    drawPath(sheet, accent.copy(alpha=.08f))
                    drawPath(sheet, accent, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                }
            }
            Spacer(Modifier.width(12.dp))
        }
        Text(label, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            color = ink.copy(.77f), fontSize = 14.sp, lineHeight = 20.sp)
        action?.invoke()
    }
}

@Composable
internal fun ReadingAction(title: String, detail: String, enabled: Boolean = true, icon: String? = null, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val accent = if (colors.surface.luminance() > .45f) Color(0xff583583) else Color(0xffd4b9fa)
    HorizontalDivider(color = colors.onSurface.copy(alpha = .12f))
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = open)
        .heightIn(min = 56.dp).padding(horizontal = 4.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Glyph(icon, accent, Modifier.size(22.dp))
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = colors.onSurface.copy(alpha = if (enabled) 1f else .5f),
                fontWeight = FontWeight.Medium, fontSize = 17.sp, lineHeight = 23.sp)
            if (detail.isNotBlank()) Text(detail, color = colors.onSurfaceVariant, fontSize = 14.sp, lineHeight = 20.sp)
        }
        Glyph("arrow", accent, Modifier.size(18.dp).rotate(-90f))
    }
}

@Composable
internal fun ReadingRoom(host: Main, writer: OpheliaWriter, zh: Boolean,
                         options: MutableState<(@Composable () -> Unit)?>, quote: (OpheliaQuote) -> Unit, archive: () -> Unit) {
    fun t(en: String, cn: String) = if (zh) cn else en
    val scope = rememberCoroutineScope()
    val workspace = if (writer.hostProject) "" else {
        val target = skillTarget(host) ?: return
        val project = target.optString("projectName").ifBlank { t("Current project", "当前工程") }
        val folder = target.optString("root").trimEnd('/')
        val location = when {
            target.optString("path").startsWith("/local/") -> t("On device", "本机")
            target.optString("path").startsWith("/shared/") -> t("Shared", "共享")
            else -> ""
        }
        listOf(location, project, target.optString("distinguish"), folder).filter { it.isNotBlank() }.joinToString(" · ")
    }
    var books by remember { mutableStateOf<List<OpheliaVolume>?>(null) }
    var auto by remember { mutableStateOf(false) }
    var request by remember { mutableStateOf<Boolean?>(null) }
    var saving by remember { mutableStateOf(false) }
    val busy = saving || writer.working
    var loaded by remember { mutableIntStateOf(-1) }
    var notice by remember { mutableStateOf("") }
    fun update(work: suspend () -> Unit = {}) {
        if (saving) return
        saving = true
        notice = ""
        scope.launch {
            try {
                work()
                val generation = writer.revision
                books = writer.books()
                loaded = generation
                auto = writer.automatic()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { notice = t("Couldn’t update the shelf.", "书架未能更新。") }
            finally { saving = false }
        }
    }
    LaunchedEffect(writer, writer.revision, saving) {
        if (!saving && (books == null || loaded != writer.revision) && notice.isEmpty()) update()
    }
    Column(Modifier.fillMaxSize()) {
        val count = books?.size ?: 0
        val stage = writer.stage
        val retry = stage == Stage.FAILED || stage == Stage.INTERRUPTED
        val status = when {
            notice.isNotEmpty() -> notice
            books == null -> t("Opening the shelf…", "正在打开书架…")
            stage == Stage.REVIEW -> t("Reading recent conversations…", "正在回顾最近的对话…")
            stage == Stage.WRITE -> t("Writing a chapter…", "正在撰写章节…")
            stage == Stage.CHECK -> t("Checking the sources…", "正在核对出处…")
            stage == Stage.INTERRUPTED -> t("Review interrupted.", "整理中断。")
            stage == Stage.FAILED -> t("Couldn’t finish the chapter.", "本次整理未完成。")
            stage == Stage.QUIET -> t("No new chapter yet.", "还没有新的章节。")
            stage == Stage.SAVED && count > 0 -> t("Chapter saved", "章节已保存")
            count > 0 -> if (zh) "共 $count 本" else if (count == 1) "1 book" else "$count books"
            else -> ""
        }
        // A project distinction matters off the main shelf. Idle counts need no status bar.
        val label = listOf(workspace, status.takeIf { stage != Stage.IDLE || notice.isNotEmpty() || books == null }.orEmpty())
            .filter { it.isNotBlank() }.joinToString(" · ")
        if (label.isNotBlank() || busy) ShelfStatus(label, busy) {
            if (notice.isNotEmpty()) TextButton({ update() }) { Text(t("Refresh", "刷新")) }
            else if (retry) TextButton({ request = false }) { Text(t("Try again", "重试")) }
        }
        val notes: @Composable () -> Unit = {
            ReadingAction(t("Personal notes", "个人笔记"), t("Your notes and saved passages", "你的笔记和摘录"),
                icon = "file", open = archive)
        }
        books?.let { list ->
            if (list.isEmpty()) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Top) {
                    Spacer(Modifier.height(24.dp))
                    OpenBook()
                    Spacer(Modifier.height(24.dp))
                    Text(t("Your first chapter", "第一章"), fontFamily = FontFamily.Serif,
                        fontSize = 24.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(10.dp))
                    Text(if (auto) t("When a theme emerges in our conversations, I’ll write about it here.",
                        "当我们聊出一个共同的主题，我会在这里写下它。")
                        else t("I can look back through our conversations for a theme worth writing about.",
                            "我可以把我们聊过的同一个话题，慢慢写成一本书。"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 22.sp, textAlign = TextAlign.Center)
                    if (!auto && !retry) {
                        Spacer(Modifier.height(18.dp))
                        val reviewLabel: @Composable () -> Unit = {
                            Text(t("Review recent conversations", "回顾最近的对话"))
                        }
                        FilledTonalButton(onClick = { request = false }, enabled = !busy) {
                            ProvideTextStyle(TextStyle(textAlign = TextAlign.Center), content = reviewLabel)
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                    notes()
                }
            } else VolumeGrid(list, zh, Modifier.weight(1f), footer = notes, open = { volume ->
                host.pages.open(volume.title, scroll = false, paged = true, privateInput = true) { page ->
                    DisposableEffect(page) {
                        page.titleContent = {
                            Text(volume.title, fontFamily = FontFamily.Serif, fontSize = 17.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                        }
                        onDispose { page.titleContent = null }
                    }
                    VolumeReader(volume, zh, remember(volume.id) { writer.reading(volume.id) }, { section, excerpt ->
                        if (page.isShowing) {
                            page.dismiss()
                            quote(writer.quote(volume, section, excerpt))
                        }
                    }) { change ->
                        if (change == null) writer.deny(volume) else writer.correct(volume,change)
                        if (page.isShowing) page.dismiss()
                        update()
                    }
                }
            })
        }
    }
    // The toolbar owns the popup anchor. Its actions use the current shelf state.
    val toolbar by rememberUpdatedState<@Composable () -> Unit> {
        var expanded by remember { mutableStateOf(false) }
        val ready = books != null
        Box {
            IconButton({ expanded = true }, Modifier.semantics {
                contentDescription = t("Shelf options", "书架选项")
            }) { Text("•••") }
            if (request == null) AnchoredMenu(expanded, { expanded = false }, Modifier.width(248.dp)) {
                if (ready) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        .toggleable(auto, enabled = !busy, role = Role.Switch) { enable ->
                            expanded = false
                            if (enable) request = true else update { writer.automatic(false) }
                        }.padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(t("Automatic chapters", "自动续写"), Modifier.weight(1f).padding(end = 8.dp),
                            style = MaterialTheme.typography.bodyLarge)
                        Switch(auto, onCheckedChange = null, enabled = !busy)
                    }
                    if (books?.isNotEmpty() == true || auto) DropdownMenuItem(
                        { Text(t("Review recent conversations", "整理最近的对话")) },
                        { expanded = false; request = false }, enabled = !busy)
                }
            }
        }
    }
    DisposableEffect(options) {
        options.value = { toolbar() }
        onDispose { options.value = null }
    }
    request?.let { ongoing ->
        AlertDialog(onDismissRequest = { request = null },
            title = { Text(if (ongoing) t("Allow automatic chapters?", "允许自动续写？") else t("Look for a chapter?", "试着写一章？")) },
            text = { Text(t("Your selected model receives up to six of your recent messages from this project, plus recent book titles and first chapter headings from this shelf. No attachments. Usage may count toward your plan.",
                "Ophelia 会把你在当前工程说过的最近至多六条消息和本书架的近期书名、首章标题发给所选模型，可能消耗额度。不发送附件。") +
                if (ongoing) t("\n\nThis repeats as you chat. Turn it off in Shelf options.", "\n\n你继续聊天时将自动整理，可随时在此关闭。") else "") },
            confirmButton = { TextButton(onClick = {
                request = null
                if (ongoing) update { writer.automatic(true) } else writer.review(automatic = false)
            }) { Text(if (ongoing) t("Allow", "允许") else t("Just once", "仅这一次")) } },
            dismissButton = { TextButton(onClick = { request = null }) { Text(t("Cancel", "取消")) } })
    }
}

@Composable
internal fun VolumeGrid(list: List<OpheliaVolume>, zh: Boolean, modifier: Modifier,
                        open: (OpheliaVolume) -> Unit, footer: (@Composable () -> Unit)? = null) {
    val scale = LocalDensity.current.fontScale.coerceIn(1f, 2f)
    LazyVerticalGrid(columns = GridCells.Adaptive(126.dp * scale), modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(22.dp),
        contentPadding = PaddingValues(vertical = 16.dp, horizontal = 5.dp)) {
        items(list, key = { it.id }) { v ->
            Column(Modifier.clickable(onClickLabel = if (zh) "阅读" else "Read") { open(v) }) {
                val cover = remember(v.title, v.text) { coverPrint(v.title, v.text) }
                val ink = Color(android.graphics.Color.parseColor(cover.ink))
                val paper = Color(android.graphics.Color.parseColor(cover.paper))
                val plates = remember(cover) {
                    cover.plates.map { Color(android.graphics.Color.parseColor(it.color)) to
                        PathParser().parsePathString(it.path).toPath() }
                }
                Box(Modifier.fillMaxWidth().aspectRatio(.69f).shadow(4.dp, RoundedCornerShape(2.dp))
                    .background(paper).clipToBounds()) {
                    Canvas(Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        translate(top = h - w * 108f / 160f) {
                            scale(w / 160f, pivot = Offset.Zero) {
                                for ((color, path) in plates) drawPath(path, color)
                            }
                        }
                        drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(.24f),Color.White.copy(.16f),
                            Color.Black.copy(.17f),Color.Transparent), endX=w*.07f), size = Size(w*.07f,h))
                    }
                    Column(Modifier.fillMaxWidth().fillMaxHeight(.53f).padding(start = 16.dp,end = 9.dp,top = 10.dp)) {
                        Text("OPHELIA", fontSize = 9.sp, letterSpacing = 1.6.sp, color = ink)
                        Spacer(Modifier.height(8.dp))
                        Text(v.title, fontFamily = FontFamily.Serif, fontSize = 17.sp, lineHeight = 20.sp,
                            color = ink, overflow = TextOverflow.Ellipsis, maxLines = 3)
                    }
                }
                Spacer(Modifier.height(9.dp))
                val count = remember(v.text) { chapters(v.text).size }
                Text(if (zh) "共 $count 章" else if (count == 1) "1 chapter" else "$count chapters",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (footer != null) item(span = { GridItemSpan(maxLineSpan) }) { footer() }
    }
}


// Keep selection actions in the reader footer. A platform floating toolbar
// can keep drawing above the next chapter after its selection is gone.
private class PageToolbar : TextToolbar {
    var copy by mutableStateOf<(() -> Unit)?>(null)
    var selectPage by mutableStateOf<(() -> Unit)?>(null)
    override val status get() = if (copy != null || selectPage != null)
        TextToolbarStatus.Shown else TextToolbarStatus.Hidden

    override fun showMenu(rect: androidx.compose.ui.geometry.Rect, onCopyRequested: (() -> Unit)?,
                          onPasteRequested: (() -> Unit)?, onCutRequested: (() -> Unit)?,
                          onSelectAllRequested: (() -> Unit)?) {
        copy = onCopyRequested
        selectPage = onSelectAllRequested
    }
    override fun hide() {
        copy = null
        selectPage = null
    }
}

private data class Leaf(val chapter: Int, val layout: TextLayoutResult, val from: Int, val to: Int,
                        val top: Float, val bottom: Float)

@Composable
internal fun VolumeReader(book: OpheliaVolume, zh: Boolean, reading: OpheliaWriter.Reading? = null,
                          quote: ((Int, String) -> Unit)? = null, save: suspend (String?) -> Unit) {
    fun t(en: String, cn: String) = if (zh) cn else en
    val scope = rememberCoroutineScope()
    val paper = MaterialTheme.colorScheme.surface
    val ink = MaterialTheme.colorScheme.onSurface
    var type by remember { mutableIntStateOf(reading?.size ?: 18) }
    var leading by remember { mutableStateOf(reading?.relaxed ?: false) }
    var immersive by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf("") }
    var jump by remember(book.id) { mutableIntStateOf(-1) }
    var editing by remember { mutableStateOf("") }
    var sectionIndex by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val chapters = remember(book.text) { chapters(book.text) }
    val measurer = rememberTextMeasurer()
    val toolbar = remember(book.id) { PageToolbar() }
    val focus = LocalFocusManager.current
    var folio by remember { mutableStateOf("") }
    var visible by remember(book.id, book.revision) { mutableStateOf<Leaf?>(null) }
    var chapter by remember(book.id) { mutableIntStateOf((reading?.anchor?.chapter ?: 0).coerceIn(0,chapters.lastIndex.coerceAtLeast(0))) }
    var offset by remember(book.id) { mutableIntStateOf((reading?.anchor?.offset ?: 0).coerceAtLeast(0)) }
    fun apply(change: String?) {
        if (busy) return
        busy = true
        scope.launch {
            try { save(change); dialog = "" }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            finally { busy = false }
        }
    }
    Column(Modifier.fillMaxSize().background(paper)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(vertical = 14.dp)) {
            val margin = if (maxWidth < 380.dp) 22.dp else 28.dp
            val density = LocalDensity.current
            val width = (constraints.maxWidth - 2 * with(density) { margin.roundToPx() }).coerceAtLeast(1)
            val height = constraints.maxHeight
            val pages = remember(measurer, width, height, type, leading, ink, chapters) {
                buildList {
                    chapters.forEachIndexed { index, text ->
                        val article = buildAnnotatedString {
                            if (text.startsWith("## ")) {
                                withStyle(SpanStyle(fontSize = (type + 7).sp)) {
                                    append(text.substringBefore('\n').drop(3))
                                }
                                val body = text.substringAfter('\n', "").trimStart()
                                if (body.isNotEmpty()) {
                                    append("\n\n")
                                    append(body)
                                }
                            } else append(text)
                        }
                        val layout = measurer.measure(article, style = TextStyle(color = ink, fontFamily = FontFamily.Serif,
                            fontSize = type.sp, lineHeight = (type*(if (leading) 1.85f else 1.61f)).sp), constraints = Constraints(maxWidth = width))
                        var first = 0
                        while (first < layout.lineCount) {
                            val top = layout.getLineTop(first)
                            var last = first
                            while (last + 1 < layout.lineCount && layout.getLineBottom(last+1)-top <= height) last++
                            if (last == layout.lineCount-2 && last-first >= 3) last--
                            val end = if (last == layout.lineCount-1) article.length else layout.getLineStart(last+1)
                            add(Leaf(index, layout, layout.getLineStart(first), end,
                                top, layout.getLineBottom(last)))
                            first = last + 1
                        }
                    }
                }
            }
            if (pages.isEmpty()) return@BoxWithConstraints
            key(pages) {
                // Preserve the original character across repeated size changes. Re-anchoring
                // at each reflowed page start would move the reader backwards on every tap.
                val start = remember(pages) {
                    val anchor = ReadingAnchor(chapter, offset)
                    pages.indexOfLast { anchor.includesStart(it.chapter, it.from) }
                        .coerceAtLeast(0)
                }
                val pager = rememberPagerState(initialPage = start) { pages.size }
                LaunchedEffect(pager) {
                    var previous = start
                    snapshotFlow { pager.settledPage }.collect { index ->
                        if (index != previous) {
                            chapter = pages[index].chapter
                            offset = pages[index].from
                            reading?.move(chapter, offset)
                            previous = index
                        }
                        visible = pages[index]
                        folio = "${index + 1} / ${pages.size}"
                    }
                }
                fun clearSelection() {
                    focus.clearFocus()
                    if (toolbar.status == TextToolbarStatus.Shown) toolbar.hide()
                }
                // Adjacent pages stay composed. Drop selection as soon as the page starts moving.
                LaunchedEffect(pager) {
                    snapshotFlow { pager.isScrollInProgress }.collect { if (it) clearSelection() }
                }
                fun go(page: Int) {
                    if (page in pages.indices) scope.launch { pager.animateScrollToPage(page) }
                }
                HorizontalPager(pager, Modifier.fillMaxSize(), pageSpacing = 16.dp, beyondViewportPageCount = 1) { index ->
                    val page = pages[index]
                    val passage = page.layout.layoutInput.text.subSequence(page.from, page.to)
                    Box(Modifier.fillMaxSize().padding(horizontal = margin).clipToBounds().pointerInput(index, passage) {
                        detectTapGestures {
                            when {
                                it.x < size.width * .32f -> go(index - 1)
                                it.x > size.width * .68f -> go(index + 1)
                                toolbar.status == TextToolbarStatus.Shown -> clearSelection()
                                else -> immersive = !immersive
                            }
                        }
                    }) {
                        CompositionLocalProvider(LocalTextToolbar provides toolbar) {
                            SelectionContainer {
                                Text(passage, Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                                    style = page.layout.layoutInput.style)
                            }
                        }
                    }
                }
                LaunchedEffect(pager, jump) {
                    if (jump >= 0) {
                        val target = pages.indexOfFirst { it.chapter == jump }
                        if (target >= 0) pager.animateScrollToPage(target)
                        jump = -1
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 8.dp)) {
            if (toolbar.status == TextToolbarStatus.Shown) {
                Row(Modifier.align(Alignment.Center).horizontalScroll(rememberScrollState())) {
                    toolbar.copy?.let { copy ->
                        TextButton({ copy(); focus.clearFocus(); toolbar.hide() }) { Text(t("Copy", "复制")) }
                    }
                    toolbar.selectPage?.let { select ->
                        TextButton(select) { Text(t("Select page", "选择本页")) }
                    }
                }
                return@Box
            }
            Text(folio, Modifier.align(Alignment.Center), color = ink.copy(.68f), fontSize = 13.sp,
                fontFamily = FontFamily.Serif, maxLines = 1)
            if (!immersive) Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    IconButton({ dialog = "contents" }, Modifier.semantics { contentDescription = t("Contents", "目录") }) {
                        LibraryGlyph(ink)
                    }
                    AnchoredMenu(dialog == "contents", { dialog = "" }, Modifier.width(260.dp).heightIn(max = 320.dp)) {
                        chapters.forEachIndexed { i, section ->
                            DropdownMenuItem({
                                Text(section.substringBefore('\n').removePrefix("## ").take(100),
                                    fontFamily = FontFamily.Serif, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }, { dialog = ""; jump = i },
                                modifier = Modifier.semantics { selected = i == chapter },
                                leadingIcon = { Text((i + 1).toString()) },
                                trailingIcon = if (i == chapter) ({ Text("✓") }) else null)
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Box {
                    IconButton({ dialog = "type" }, Modifier.semantics { contentDescription = t("Text size", "字号") }) {
                        Text("Aa", fontFamily = FontFamily.Serif, color = ink)
                    }
                    AnchoredMenu(dialog == "type", { dialog = "" }, Modifier.width(232.dp)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            fun resize(size: Int) { type = size; reading?.style(size, leading) }
                            IconButton({ resize(type-2) }, Modifier.semantics { contentDescription = t("Smaller text", "缩小字号") },
                                enabled = type > 16) { Text("A−") }
                            Text("$type", Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                                textAlign = TextAlign.Center, fontFamily = FontFamily.Serif, fontSize = 18.sp)
                            IconButton({ resize(type+2) }, Modifier.semantics { contentDescription = t("Larger text", "放大字号") },
                                enabled = type < 24) { Text("A+") }
                        }
                        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(leading, role = Role.Switch) {
                            leading = it
                            reading?.style(type, it)
                        }.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(t("Extra line spacing", "宽松行距"), Modifier.weight(1f).padding(end = 8.dp))
                            Switch(leading, onCheckedChange = null)
                        }
                    }
                }
                Box {
                    IconButton({ dialog = "options" }, Modifier.semantics { contentDescription = t("Book options", "图书选项") }) {
                        Text("•••", color = ink)
                    }
                    if (dialog !in listOf("sources", "correct", "remove")) AnchoredMenu(dialog == "options", { dialog = "" }) {
                        fun choose(name: String) { failed = false; dialog = name }
                        visible?.let { leaf ->
                            val text = leaf.layout.layoutInput.text.text.substring(leaf.from, leaf.to)
                            if (quote != null && text.isNotBlank()) {
                                DropdownMenuItem({ Text(t("Quote in chat", "引用到对话")) }, {
                                    dialog = ""
                                    quote(leaf.chapter, text)
                                })
                            }
                        }
                        DropdownMenuItem({ Text(t("View sources", "查看依据")) }, { sectionIndex = chapter.coerceIn(chapters.indices); choose("sources") })
                        DropdownMenuItem({ Text(t("Correct text", "修订正文")) }, { sectionIndex = chapter.coerceIn(chapters.indices)
                            editing = chapters[sectionIndex].removePrefix("## ")
                            choose("correct") })
                        DropdownMenuItem({ Text(t("Remove book", "移除本书"), color = MaterialTheme.colorScheme.error) },
                            { choose("remove") })
                    }
                }
            }
        }
    }
    if (dialog in listOf("sources","correct","remove")) {
        val correcting = dialog == "correct"
        val removing = dialog == "remove"
        val before = chapters[sectionIndex.coerceIn(chapters.indices)]
        val revised = if (before.startsWith("## ")) "## $editing" else editing
        val change = chapters.mapIndexed { i, value -> if (i == sectionIndex) revised else value }.joinToString("\n\n")
        fun cancel() { if (!busy) { dialog = ""; editing = "" } }
        AlertDialog(onDismissRequest = ::cancel,
            title = { Text(when {
                removing -> t("Remove “${book.title}”?", "移除《${book.title}》？")
                correcting -> t("Correct text", "修订正文")
                else -> t("Sources for chapter ${sectionIndex + 1}", "第 ${sectionIndex + 1} 章的依据")
            }) },
            text = { Column {
                if (failed) Text(t("Couldn’t save. Reopen the book to check for changes.", "保存失败，请重新打开查看。"),
                    color = MaterialTheme.colorScheme.error)
                when {
                    removing -> Text(t("The conversation stays. These passages won’t be used for another book.",
                        "原对话将保留。这些段落不会再次用于成书。"))
                    correcting -> OutlinedTextField(editing, { if (it.length <= 12000) editing = it }, enabled = !busy, maxLines = 7,
                        supportingText = { Text(t("Your revision won’t be rewritten automatically.", "此后将保留你的修订，不再自动续写此书。")) })
                    else -> Column(Modifier.verticalScroll(rememberScrollState())) {
                        val cited = book.sources.filter { it.chapter == sectionIndex }
                        cited.forEach { Text(it.quote, Modifier.padding(vertical = 10.dp)) }
                        val legacy = book.sources.filter { it.chapter < 0 }
                        if (legacy.isNotEmpty()) {
                            var show by remember { mutableStateOf(false) }
                            if (cited.isEmpty()) Text(t("This older chapter has no individual source links.",
                                "旧章节没有单独标注来源。"))
                            TextButton({ show = !show }) {
                                Text(if (show) t("Hide earlier book sources", "收起早期全书资料")
                                    else t("Earlier sources for the whole book", "查看早期全书资料"))
                            }
                            if (show) legacy.forEach { Text(it.quote, Modifier.padding(vertical = 10.dp)) }
                        }
                    }
                }
            } },
            confirmButton = { TextButton(onClick = {
                if (removing) apply(null) else if (correcting) apply(change) else cancel()
            }, enabled = !busy && (!correcting || (editing.substringBefore('\n').isNotBlank() && change.length <= 12000 && revised != before && editing.lineSequence().none { it.startsWith("## ") }))) {
                Text(if (removing) t("Remove", "移除") else if (correcting) t("Save", "保存") else t("Done", "完成"),
                    color = if (removing && !busy) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.Unspecified)
            } },
            dismissButton = { if (correcting || removing) TextButton(::cancel, enabled = !busy) { Text(t("Cancel","取消")) } })
    }
}
