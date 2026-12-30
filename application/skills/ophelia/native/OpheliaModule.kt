package app.vivy.android

import androidx.compose.foundation.selection.selectable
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
        if (recipient == "matsumoto") DesignUse.entries.map { it.key }.toSet() else emptySet()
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
        OpheliaChat(host, port, zh) { writer, recent, quote ->
            val options = mutableStateOf<(@Composable () -> Unit)?>(null)
            host.pages.open(if (zh) "书架" else "Bookshelf", scroll = false, privateInput = true, action = {
                options.value?.invoke()
            }) { page ->
                ReadingRoom(host, writer, zh, options, { selection ->
                    if (page.isShowing && port.current()) {
                        quote(selection)
                        page.dismiss()
                    }
                }) {
                    host.pages.open(if (zh) "笔记与共享" else "Notes & sharing", scroll = false, privateInput = true) { archive ->
                        Archive(host, zh, recent, { entry ->
                            if (archive.isShowing && port.current()) {
                                quote(writer.quote(entry))
                                archive.dismiss()
                                if (page.isShowing) page.dismiss()
                            }
                        }, { if (archive.isShowing) archive.dismiss() })
                    }
                }
            }
        }
    }

    // The trial surface has no room lease. Never expose personal records there.
    @Composable override fun Page(host: Main, route: String, zh: Boolean, open: (String) -> Unit) {
        Text(if (zh) "在应用中打开 Ophelia 即可聊天。" else "Open Ophelia in Applications to chat.")
    }

    @Composable private fun Archive(host: Main, zh: Boolean, recent: () -> List<NoteSource>, quote: (OpheliaPage) -> Unit, close: () -> Unit) {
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
        var picking by remember { mutableStateOf(false) }
        var reading by remember { mutableStateOf<OpheliaPage?>(null) }
        var earlier by remember { mutableStateOf(emptyList<OpheliaPage>()) }
        var summarizing by remember { mutableStateOf(false) }
        var editing by remember { mutableStateOf(false) }
        var source by remember { mutableStateOf("") }
        var words by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf("") }
        var discard by remember { mutableStateOf(false) }
        var deleting by remember { mutableStateOf(false) }
        fun newNote() {
            source = DesignUse.READING.title
            words = ""
            editing = true
            error = ""
        }
        val page = reading
        val changed = if (summarizing) words != page?.confirmed?.text.orEmpty() ||
            source != (page?.confirmed?.purpose ?: DesignUse.READING).title
        else (page != null && source != page.situation) || words != page?.observation.orEmpty()
        fun edit(entry: OpheliaPage) {
            source = entry.situation
            words = entry.observation
            editing = true
            error = ""
        }
        fun leaveEditor() {
            summarizing = false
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
            reading = null
        }
        LaunchedEffect(host) { load() }
        val back by rememberUpdatedState<() -> Unit>({
            when {
                busy -> Unit
                picking -> picking = false
                editing && changed -> discard = true
                editing -> leaveEditor()
                else -> { earlier = emptyList(); reading = null; error = "" }
            }
        })
        val intercept = picking || editing || page != null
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
                if (busy) ShelfStatus(t("Opening excerpts…", "正在打开摘录…"), true)
                if (!busy && error.isNotEmpty()) TextButton(onClick = { load() }) { Text(t("Try again", "重试")) }
                return@Column
            }
            val button = ButtonDefaults.buttonColors(containerColor = Color(0xff352049), contentColor = Color.White)
            when {
                picking -> {
                    val options = recent().filter { item ->
                        val id = OpheliaBook.pageId(item.room, item.uid)
                        pages.none { it.id == id }
                    }
                    LazyColumn(Modifier.fillMaxSize()) {
                        item {
                            Text(t("Save a reply", "收藏回复"), fontFamily = FontFamily.Serif, fontSize = 22.sp)
                            Text(t("Tap to save your message and the final reply privately.",
                                "轻点即可私存你的消息与最后一条回复。"), Modifier.padding(vertical = 12.dp),
                                color = colors.onSurfaceVariant)
                            if (options.isEmpty()) Text(t("No new replies here.", "暂无新回复。"))
                        }
                        items(options, key = { it.uid }) { item ->
                            Column(Modifier.fillMaxWidth().clickable(enabled = !busy) {
                                perform(t("Couldn’t save this reply.", "未能收藏这条回复。")) {
                                    check(recent().any { it.room == item.room && it.uid == item.uid &&
                                        it.question == item.question && it.answer == item.answer })
                                    val saved = withContext(Dispatchers.IO) {
                                        bookNow.keep(item.room, item.uid, item.question, item.answer)
                                    }
                                    pages = listOf(saved) + pages.filterNot { it.id == saved.id }
                                    picking = false
                                    reading = saved
                                }
                            }.padding(vertical = 16.dp)) {
                                Text(item.question, fontFamily = FontFamily.Serif, fontSize = 19.sp,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(item.answer, Modifier.padding(top = 6.dp), color = colors.onSurfaceVariant,
                                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                            HorizontalDivider()
                        }
                    }
                }
                editing -> {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        if (summarizing || page == null || page.isComparison) {
                            Text(t("For Vivy", "用于 Vivy"), style = MaterialTheme.typography.titleMedium)
                            DesignUse.entries.forEach { use ->
                                Row(Modifier.fillMaxWidth().selectable(source == use.title, enabled = !busy,
                                    role = Role.RadioButton) { source = use.title }.heightIn(min = 48.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(source == use.title, null)
                                    Text(use.label(zh), Modifier.padding(start = 12.dp))
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            if (summarizing) {
                                Text(t("Confirm only what fits. The original exchange stays private.",
                                    "只写下你认可的偏好。原对话仍然私密。"), color = colors.onSurfaceVariant)
                                Spacer(Modifier.height(12.dp))
                            }
                            PaperField(t("My preference", "我的偏好"),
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
                        Text(if (summarizing && words.isBlank() && page?.confirmed != null)
                            t("Remove this preference and revoke access.", "移除偏好并撤销授权。")
                            else if (summarizing || page == null || page.isComparison) t("Saved privately. Share after review.", "保存后仅自己可见，可再确认共享。")
                            else if (page.confirmed != null) t("Editing clears the preference and its access.", "修订将清除偏好及授权。")
                            else t("Only this page changes.", "修改只影响这一页。"), Modifier.weight(1f).padding(end = 10.dp),
                            color = colors.onSurfaceVariant, fontSize = 14.sp)
                        Button(onClick = {
                            perform(t("Couldn’t save. Your draft is still here.", "保存失败，草稿仍在。")) {
                                val saved = withContext(Dispatchers.IO) {
                                    if (summarizing) bookNow.confirmDesign(requireNotNull(page),
                                        DesignUse.entries.single { it.title == source }, words.takeIf { it.isNotBlank() })
                                    else if (page == null || page.isComparison)
                                        bookNow.designNote(page, DesignUse.entries.single { it.title == source }, words)
                                    else bookNow.revise(page, source, words)
                                }
                                pages = listOf(saved) + pages.filterNot { it.id == saved.id }
                                reading = saved
                                earlier = emptyList()
                                leaveEditor()
                                scope.launch { index.scrollToItem(0) }
                            }
                        }, enabled = !busy && changed && (source.isNotBlank() || words.isNotBlank()) &&
                            source.length <= 8000 && words.length <= 8000 &&
                            (if (summarizing) words.length <= 512 && (words.isNotBlank() || page?.confirmed != null)
                            else page?.isComparison == false || (words.isNotBlank() && words.length <= 512)), colors = button) {
                            Text(if (summarizing) {
                                if (words.isBlank()) t("Remove", "移除") else t("Confirm", "确认")
                            } else if (page == null) t("Save note", "保存笔记") else t("Save changes", "保存修改"))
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
                            if (!page.isComparison) TextButton(onClick = {
                                source = (page.confirmed?.purpose ?: DesignUse.READING).title
                                words = page.confirmed?.text.orEmpty()
                                summarizing = true
                                editing = true
                            }, enabled = !busy) {
                                Text(if (page.confirmed == null) t("Save a preference", "提炼偏好")
                                    else t("Edit preference", "修订偏好"), color = violet)
                            }
                            if (page.designUse != null) ReadingAccess(bookNow, page, zh, violet, !busy)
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
                        Text(t("What should Matsumoto know?", "想让松本了解什么？"), fontFamily = FontFamily.Serif, fontSize = 22.sp)
                        Text(t("Choose one design note to share. Your books and chats stay private.", "可选择一条设计偏好共享。书和对话仍然私密。"),
                            Modifier.padding(vertical = 16.dp), color = colors.onSurfaceVariant)
                        if (recent().isNotEmpty()) TextButton({ picking = true }) {
                            Text(t("From chat", "从对话选取"), color = violet)
                        }
                        Button(onClick = { newNote() }, colors = button) { Text(t("Write a note", "写笔记")) }
                        TextButton(onClick = close) { Text(t("Back to bookshelf", "回到书架"), color = violet) }
                    }
                }
                else -> {
                    LazyColumn(Modifier.fillMaxWidth().weight(1f), state = index) {
                        item {
                            Row {
                                TextButton({ newNote() }) { Text(t("New design note", "新建设计笔记"), color = violet) }
                                if (recent().isNotEmpty()) TextButton({ picking = true }) {
                                    Text(t("From chat", "从对话选取"), color = violet)
                                }
                            }
                        }
                        items(pages, key = { it.id }) { entry ->
                            Column(Modifier.fillMaxWidth().clickable { reading = entry }.padding(vertical = 18.dp)) {
                                Text(date.format(Date(entry.updatedAt)), color = violet, fontSize = 14.sp)
                                Spacer(Modifier.height(6.dp))
                                Text(if (entry.isComparison) entry.designUse?.label(zh) ?: entry.situation else entry.situation.ifBlank { entry.observation }, fontFamily = FontFamily.Serif,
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
                    reading = null
                    earlier = emptyList()
                }
            }
        }
    }

    @Composable private fun Passage(entry: OpheliaPage, violet: Color, zh: Boolean) {
        fun t(en: String, cn: String) = if (zh) cn else en
        SelectionContainer {
            Column(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 32.dp)) {
                if (entry.isComparison) {
                    Text("Vivy · " + (entry.designUse?.label(zh) ?: entry.situation),
                        color = violet, fontSize = 15.sp, lineHeight = 22.sp)
                    Spacer(Modifier.height(12.dp))
                } else if (entry.situation.isNotBlank()) {
                    Text(t("Source", "来源"), color = violet, fontSize = 14.sp)
                    Text(entry.situation, fontFamily = FontFamily.Serif, fontSize = 26.sp, lineHeight = 36.sp)
                    Spacer(Modifier.height(22.dp))
                }
                if (entry.observation.isNotBlank()) {
                    if (!entry.isComparison) HorizontalDivider(Modifier.width(36.dp).padding(bottom = 15.dp), color = violet)
                    if (!entry.isComparison) Text(t("Interpretation · Confidence unknown", "解读 · 可信度未核实"),
                        color = violet, fontSize = 14.sp)
                    Text(entry.observation, fontSize = 18.sp, lineHeight = 29.sp)
                }
                entry.confirmed?.let { note ->
                    Spacer(Modifier.height(18.dp))
                    Text(t("Confirmed by you", "你已确认") + " · " + note.purpose.label(zh),
                        color = violet, fontSize = 14.sp)
                    Text(note.text, fontSize = 18.sp, lineHeight = 28.sp)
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
