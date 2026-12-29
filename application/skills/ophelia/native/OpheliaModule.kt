package app.vivy.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.Locale

internal class OpheliaModule : SkillModule, SkillPages, SideRoom, TaskPreferenceSource {
    override fun purposes(recipient: String) =
        if (recipient == "matsumoto") setOf("reading_layout") else emptySet()
    override fun preference(context: android.content.Context, recipient: String, project: String, purpose: String): String? {
        if (project != "/vivy" || purpose !in purposes(recipient)) return null
        return OpheliaAccess.latest(OpheliaBook.inDirectory(context.noBackupFilesDir), recipient, project, purpose)
    }
    override val id = "ophelia"
    override val routes = setOf(id)
    override val actions = emptySet<String>()
    override fun ownsScroll(route: String) = true
    override fun execute(guide: SkillGuide, request: JSONObject) = guide.fail("unavailable")

    @Composable override fun Content(host: Main, port: RoomPort, zh: Boolean) {
        val scope = rememberCoroutineScope()
        var kept by remember(host) { mutableStateOf(emptySet<String>()) }
        val saving = remember(host) { mutableStateMapOf<String, Boolean>() }
        LaunchedEffect(host) {
            val index = withContext(Dispatchers.IO) {
                try { OpheliaBook.index(host.noBackupFilesDir) }
                catch (_: Exception) { emptySet() } // The book itself reports failures and offers retry.
            }
            kept = kept + index
        }
        fun open(id: String?, quote: (OpheliaPage) -> Unit) {
            host.pages.open(if (zh) "我的书" else "My book", scroll = false, privateInput = true) { page ->
                Archive(host, zh, id, { kept = it }, { entry ->
                    if (page.isShowing && port.current()) {
                        quote(entry)
                        page.dismiss()
                    }
                }, { if (page.isShowing) page.dismiss() })
            }
        }
        OpheliaChat(host, port, zh, ::open, kept) { room, uid, question, answer ->
            if (saving.put(uid, true) == null) scope.launch {
                try {
                    if (answer.length > 8000) {
                        host.message(if (zh) "内容超过单页上限，原文仍在对话里。" else "Too long for one page. Your conversation is unchanged.")
                        return@launch
                    }
                    val page = withContext(Dispatchers.IO) {
                        OpheliaBook.inDirectory(host.noBackupFilesDir).keep(room, uid, question, answer)
                    }
                    kept = kept + page.id
                    if (port.attachedHere()) host.message(if (zh) "已收入我的书" else "Saved to My book")
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    if (port.attachedHere()) host.message(if (zh) "无法保存。原文仍在对话里。" else "Couldn’t save. Your conversation is unchanged.")
                } finally { saving.remove(uid) }
            }
        }
    }

    // The trial surface has no room lease. Never expose personal records there.
    @Composable override fun Page(host: Main, route: String, zh: Boolean, open: (String) -> Unit) {
        Text(if (zh) "在应用中打开 Ophelia 即可聊天。" else "Open Ophelia in Applications to chat.")
    }

    @Composable private fun Archive(host: Main, zh: Boolean, selected: String?, onPages: (Set<String>) -> Unit, quote: (OpheliaPage) -> Unit, close: () -> Unit) {
        fun t(en: String, cn: String) = if (zh) cn else en
        val port = remember(host) { host.pages.top }
        val scope = rememberCoroutineScope()
        val colors = MaterialTheme.colorScheme
        val violet = if (colors.surface.luminance() > .45f) Color(0xff583583) else Color(0xffd4b9fa)
        val date = remember(zh) {
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, if (zh) Locale.CHINA else Locale.US)
        }
        val index = rememberLazyListState()
        var book by remember { mutableStateOf<OpheliaBook?>(null) }
        var pages by remember { mutableStateOf(emptyList<OpheliaPage>()) }
        var reading by remember { mutableStateOf<OpheliaPage?>(null) }
        var earlier by remember { mutableStateOf(emptyList<OpheliaPage>()) }
        var editing by remember { mutableStateOf(false) }
        var source by remember { mutableStateOf("") }
        var words by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf("") }
        var discard by remember { mutableStateOf(false) }
        var deleting by remember { mutableStateOf(false) }
        val page = reading
        val changed = source != page?.situation.orEmpty() || words != page?.observation.orEmpty()
        fun edit(entry: OpheliaPage) {
            source = entry.situation
            words = entry.observation
            editing = true
            error = ""
        }
        fun leaveEditor() {
            editing = false
            source = ""
            words = ""
            error = ""
        }
        fun perform(failure: String, block: suspend () -> Unit) {
            if (busy) return
            busy = true
            error = ""
            scope.launch {
                try { block() }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { error = failure }
                finally { busy = false }
            }
        }
        fun load() = perform(t("Couldn’t open your pages.", "暂时无法打开书页。")) {
            val (file, entries) = withContext(Dispatchers.IO) {
                val b = OpheliaBook.inDirectory(host.noBackupFilesDir)
                b to b.pages()
            }
            book = file
            pages = entries
            onPages(entries.map { it.id }.toSet())
            reading = entries.firstOrNull { it.id == selected }
        }
        LaunchedEffect(host) { load() }
        val back by rememberUpdatedState<() -> Unit>({
            when {
                busy -> Unit
                editing && changed -> discard = true
                editing -> leaveEditor()
                else -> { earlier = emptyList(); reading = null; error = "" }
            }
        })
        val intercept = editing || page != null
        DisposableEffect(port, intercept) {
            val handler: () -> Unit = { back() }
            if (intercept && port != null) port.onBack = handler
            onDispose { if (port != null && port.onBack === handler) port.onBack = null }
        }
        val bookNow = book
        Column(Modifier.fillMaxSize()) {
            if (error.isNotEmpty()) Text(error, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = colors.error)
            if (bookNow == null) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                if (!busy && error.isNotEmpty()) TextButton(onClick = { load() }) { Text(t("Try again", "重试")) }
                return@Column
            }
            val button = ButtonDefaults.buttonColors(containerColor = Color(0xff352049), contentColor = Color.White)
            when {
                editing && page != null -> {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        if (page.isComparison) {
                            PaperField(t("My reading preference", "我的阅读偏好"),
                                t("In Vivy, I’d prefer…", "在 Vivy 中，我希望……"), words, violet, false, !busy) { words = it }
                            if (words.length > 450) Text("${words.length} / 512", fontSize = 14.sp,
                                color = if (words.length > 512) colors.error else colors.onSurfaceVariant)
                        } else {
                            PaperField(t("Source", "来源"),
                                "", source, violet, true, !busy) { source = it }
                            Spacer(Modifier.height(22.dp))
                            PaperField(t("Note", "笔记"),
                                "", words, violet, false, !busy) { words = it }
                        }
                        Spacer(Modifier.height(20.dp))
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(t("Only this page changes.", "修改只影响这一页。"), Modifier.weight(1f).padding(end = 10.dp),
                            color = colors.onSurfaceVariant, fontSize = 14.sp)
                        Button(onClick = {
                            perform(t("Couldn’t save. Your draft is still here.", "保存失败，草稿仍在。")) {
                                val saved = withContext(Dispatchers.IO) {
                                    bookNow.revise(page, source, words)
                                }
                                pages = listOf(saved) + pages.filterNot { it.id == saved.id }
                                reading = saved
                                earlier = emptyList()
                                leaveEditor()
                                scope.launch { index.scrollToItem(0) }
                            }
                        }, enabled = !busy && changed && (source.isNotBlank() || words.isNotBlank()) &&
                            source.length <= 8000 && words.length <= 8000 &&
                            (!page.isComparison || (words.isNotBlank() && words.length <= 512)), colors = button) {
                            Text(t("Save changes", "保存修改"))
                        }
                    }
                }
                page != null -> key(page.id, page.revision) {
                    LazyColumn(Modifier.fillMaxSize()) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(date.format(Date(page.updatedAt)), Modifier.weight(1f), fontSize = 14.sp,
                                    color = colors.onSurfaceVariant)
                                TextButton(onClick = { edit(page) }, enabled = !busy) {
                                    Text(t("Edit", "修订"), color = violet)
                                }
                                IconButton(onClick = { deleting = true }, enabled = !busy,
                                    modifier = Modifier.semantics { contentDescription = t("Delete page", "删除书页") }) {
                                    Glyph("delete", colors.onSurfaceVariant, Modifier.size(20.dp))
                                }
                            }
                            Passage(page, violet, zh)
                            OutlinedButton(onClick = { quote(page) }, enabled = !busy) {
                                Text(t("Quote in chat", "在对话中引用"))
                            }
                            if (page.isComparison) ReadingAccess(bookNow, page, zh, violet, !busy)
                            if (page.revision > 1) {
                                HorizontalDivider()
                                TextButton(onClick = {
                                    if (earlier.isNotEmpty()) earlier = emptyList()
                                    else perform(t("Couldn’t read earlier versions.", "无法读取早期版本。")) {
                                        earlier = withContext(Dispatchers.IO) { bookNow.history(page).drop(1) }
                                    }
                                }, enabled = !busy, contentPadding = PaddingValues(0.dp)) {
                                    Text(if (earlier.isEmpty()) t("Earlier versions", "查看早期版本")
                                        else t("Hide earlier versions", "收起早期版本"), color = violet)
                                }
                            }
                        }
                        items(earlier, key = { it.revision }) { previous ->
                            Text(t("Version ${previous.revision}", "第 ${previous.revision} 版") +
                                " · " + date.format(Date(previous.updatedAt)), color = colors.onSurfaceVariant, fontSize = 14.sp)
                            Passage(previous, violet, zh)
                        }
                    }
                }
                pages.isEmpty() -> Box(Modifier.fillMaxSize().padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        BookMark(violet, false)
                        Spacer(Modifier.height(16.dp))
                        Text(t("Worth keeping", "值得留下的片刻"), fontFamily = FontFamily.Serif, fontSize = 26.sp)
                        Spacer(Modifier.height(12.dp))
                        Text(t("A line you love, an idea, a different way of seeing yourself. Tap the bookmark under a reply to keep that exchange here, just for you.",
                            "喜欢的一句话、一个灵感，或你眼中不一样的自己。轻点回复下的书签，就能把这段对话留给自己。"),
                            textAlign = TextAlign.Center, color = colors.onSurfaceVariant, lineHeight = 24.sp)
                        Spacer(Modifier.height(12.dp))
                        TextButton(onClick = close) { Text(t("Back to chat", "回到对话"), color = violet) }
                    }
                }
                else -> {
                    LazyColumn(Modifier.fillMaxWidth().weight(1f), state = index) {
                        items(pages, key = { it.id }) { entry ->
                            Column(Modifier.fillMaxWidth().clickable { reading = entry }.padding(vertical = 18.dp)) {
                                Text(date.format(Date(entry.updatedAt)), color = violet, fontSize = 14.sp)
                                Spacer(Modifier.height(6.dp))
                                Text(if (entry.isComparison) t("Reading layout", "阅读排版") else entry.situation.ifBlank { entry.observation }, fontFamily = FontFamily.Serif,
                                    fontSize = 23.sp, lineHeight = 30.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                if (entry.situation.isNotBlank() && entry.observation.isNotBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(entry.observation, color = colors.onSurfaceVariant, fontSize = 16.sp,
                                        lineHeight = 23.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
            if (discard) ConfirmAction(t("Discard changes?", "放弃修改？"),
                t("Your unsaved words will be lost.", "尚未保存的文字将丢失。"),
                t("Discard", "放弃"), t("Keep writing", "继续写"), { discard = false }) {
                discard = false
                leaveEditor()
            }
            if (deleting && page != null) ConfirmAction(t("Delete this page?", "删除这一页？"),
                t("Earlier versions will also be deleted. Chat messages stay intact.", "此页的所有版本都将删除，对话原文不受影响。"),
                t("Delete", "删除"), t("Cancel", "取消"), { deleting = false }) {
                deleting = false
                perform(t("Couldn’t delete the page.", "删除失败。")) {
                    withContext(Dispatchers.IO) { bookNow.withdraw(page) }
                    pages = pages.filterNot { it.id == page.id }
                    onPages(pages.map { it.id }.toSet())
                    reading = null
                    earlier = emptyList()
                }
            }
        }
    }

    @Composable private fun Passage(entry: OpheliaPage, violet: Color, zh: Boolean) {
        SelectionContainer {
            Column(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 32.dp)) {
                if (entry.isComparison) {
                    Text(if (zh) "《夜渡》排版对照 · Vivy 阅读" else "The night ferry · Vivy reading layout study",
                        color = violet, fontSize = 15.sp, lineHeight = 22.sp)
                    Spacer(Modifier.height(12.dp))
                } else if (entry.situation.isNotBlank()) {
                    Text(entry.situation, fontFamily = FontFamily.Serif, fontSize = 26.sp, lineHeight = 36.sp)
                    Spacer(Modifier.height(22.dp))
                }
                if (entry.observation.isNotBlank()) {
                    if (!entry.isComparison) HorizontalDivider(Modifier.width(36.dp).padding(bottom = 15.dp), color = violet)
                    Text(entry.observation, fontSize = 18.sp, lineHeight = 29.sp)
                }
            }
        }
    }

    @Composable private fun PaperField(label: String, prompt: String, value: String, violet: Color,
                                       title: Boolean, enabled: Boolean, change: (String) -> Unit) {
        val colors = MaterialTheme.colorScheme
        var focused by remember { mutableStateOf(false) }
        val style = TextStyle(color = colors.onSurface, fontFamily = if (title) FontFamily.Serif else FontFamily.Default,
            fontSize = if (title) 24.sp else 18.sp, lineHeight = if (title) 32.sp else 28.sp)
        Text(label, color = if (focused) violet else colors.onSurfaceVariant, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        BasicTextField(value = value, onValueChange = change, enabled = enabled, cursorBrush = SolidColor(violet),
            textStyle = style, minLines = 2, maxLines = 7, modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = label }.padding(vertical = 12.dp),
            decorationBox = { input ->
                Box {
                    if (value.isEmpty()) Text(prompt, style = style.copy(color = colors.onSurfaceVariant))
                    input()
                }
            })
        HorizontalDivider(color = if (focused) violet else colors.outline)
        if (value.length > 8000) Text("${value.length} / 8000", color = colors.error)
    }
}
