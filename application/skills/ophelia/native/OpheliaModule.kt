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
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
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
                    val actions = mutableStateOf<(@Composable () -> Unit)?>(null)
                    host.pages.open(if (zh) "个人笔记" else "Personal notes", scroll = false, privateInput = true,
                        action = { actions.value?.invoke() }) { archive ->
                        Archive(host, zh, port, recent, actions) { entry ->
                            if (archive.isShowing && port.current()) {
                                quote(writer.quote(entry))
                                archive.dismiss()
                                if (page.isShowing) page.dismiss()
                            }
                        }
                    }
                }
            }
        }
    }

    // The trial surface has no room lease. Never expose personal records there.
    @Composable override fun Page(host: Main, route: String, zh: Boolean, open: (String) -> Unit) {
        Text(if (zh) "在应用中打开 Ophelia 即可聊天。" else "Open Ophelia in Applications to chat.")
    }

    @Composable private fun Archive(host: Main, zh: Boolean, room: RoomPort, recent: () -> List<NoteSource>, actions: MutableState<(@Composable () -> Unit)?>, quote: (OpheliaPage) -> Unit) {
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
        var preview by remember { mutableStateOf<NoteSource?>(null) }
        var picking by remember { mutableStateOf(false) }
        var query by remember { mutableStateOf("") }
        var browse by remember { mutableStateOf(false) }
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
            source = ""
            words = ""
            editing = true
            error = ""
        }
        val page = reading
        fun preference(entry: OpheliaPage) {
            source = entry.confirmed?.purpose?.title.orEmpty()
            words = entry.confirmed?.text.orEmpty()
            summarizing = true
            editing = true
            error = ""
        }
        val toolbar by rememberUpdatedState<@Composable () -> Unit> {
            if (page != null && !page.isComparison && !editing) key(page.id, page.revision) {
                var expanded by remember { mutableStateOf(false) }
                Box {
                    IconButton({ expanded = true }, Modifier.semantics {
                        contentDescription = t("Note options", "笔记选项")
                    }, enabled = !busy) { Text("•••") }
                    AnchoredMenu(expanded, { expanded = false }) {
                        DropdownMenuItem({ Text(if (page.confirmed == null)
                            t("Write a preference for Matsumoto…", "为松本写一条偏好…")
                            else t("Edit your preference…", "编辑偏好…")) },
                            { expanded = false; preference(page) })
                    }
                }
            }
        }
        DisposableEffect(actions) {
            actions.value = { toolbar() }
            onDispose { actions.value = null }
        }
        val purpose = DesignUse.entries.singleOrNull { it.title == source }
        val changed = if (summarizing) words != page?.confirmed?.text.orEmpty() ||
            source != page?.confirmed?.purpose?.title.orEmpty()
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
                preview != null -> { preview = null; error = "" }
                picking -> { picking = false; query = ""; browse = false; error = "" }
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
            val available = recent().filter { item ->
                pages.none { it.id == OpheliaBook.pageId(item.room, item.uid) }
            }
            val button = ButtonDefaults.buttonColors(containerColor = Color(0xff352049), contentColor = Color.White)
            when {
                picking -> {
                    val selected = preview
                    if (selected == null) {
                        val options = available.filter { it.matches(query, browse) }
                        LazyColumn(Modifier.fillMaxSize().imePadding()) {
                            item {
                                Text(t("Find a conversation", "查找对话"), fontFamily = FontFamily.Serif, fontSize = 22.sp)
                                OutlinedTextField(query, { query = it.take(120).trimEnd { c -> c.isHighSurrogate() }; browse = false },
                                    label = { Text(t("Words you wrote", "你说过的话")) }, singleLine = true,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp))
                                if (query.isBlank() && !browse) {
                                    ReadingAction(t("Browse my messages", "浏览我发的消息"), "", !busy) { browse = true }
                                } else if (options.isEmpty()) Text(t("No matching messages.", "没有匹配的消息。"))
                            }
                            items(options, key = { it.uid }) { item ->
                                ReadingAction(item.question.take(120).trimEnd { it.isHighSurrogate() } +
                                    if (item.question.length > 120) "…" else "", "", !busy) { preview = item }
                            }
                        }
                    } else key(selected.uid) {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            Text(t("Your message", "你的消息"), color = violet)
                            Text(selected.question, Modifier.padding(vertical = 16.dp),
                                fontFamily = FontFamily.Serif, fontSize = 23.sp, lineHeight = 31.sp)
                            Text(t("Ophelia’s reply", "奥菲莉娅的回复"), Modifier.padding(bottom = 8.dp), color = violet)
                            room.AssistantReply(selected.answer)
                            Spacer(Modifier.height(24.dp))
                            Button(onClick = {
                                perform(t("This exchange is no longer available.", "这段对话已不可用。")) {
                                    check(recent().any { it.room == selected.room && it.uid == selected.uid &&
                                        it.question == selected.question && it.answer == selected.answer })
                                    val saved = withContext(Dispatchers.IO) {
                                        bookNow.keep(selected.room, selected.uid, selected.question, selected.answer)
                                    }
                                    pages = listOf(saved) + pages.filterNot { it.id == saved.id }
                                    preview = null
                                    picking = false
                                    query = ""
                                    browse = false
                                    reading = saved
                                }
                            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy, colors = button) { Text(t("Save privately", "仅为自己保存")) }
                        }
                    }
                }
                editing -> {
                    val scoped = summarizing || page?.isComparison == true
                    val limit = if (scoped) 512 else 8000
                    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())) {
                        if (summarizing) {
                            Text(t("Your preference", "你的偏好"), Modifier.testTag("ophelia-share/draft"),
                                fontFamily = FontFamily.Serif, fontSize = 22.sp)
                            Text(t("Write what you prefer in Vivy. Your note stays private.",
                                "写下你使用 Vivy 时的偏好。原笔记保持私密。"), Modifier.padding(vertical = 12.dp))
                            DesignUse.entries.forEach { use ->
                                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    .selectable(use == purpose, !busy, Role.RadioButton) { source = use.title },
                                    verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(use == purpose, null, colors = RadioButtonDefaults.colors(selectedColor = violet))
                                    Text(use.label(zh), Modifier.padding(start = 12.dp))
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                        } else if (scoped) {
                            Text(requireNotNull(page?.designUse).label(zh), color = violet)
                            Spacer(Modifier.height(16.dp))
                        } else if (page != null && page.situation.isNotBlank()) {
                            PaperField(t("Source", "来源"), "", source, violet, true, !busy) { source = it }
                            Spacer(Modifier.height(22.dp))
                        }
                        PaperField(if (summarizing) t("For Matsumoto", "给松本") else if (scoped) t("Correct text", "修订内容") else t("Note", "笔记"),
                            t("In your own words", "写下自己的想法"), words, violet, false, !busy) { words = it }
                        if (scoped && words.length > 450) Text("${words.length} / 512",
                            color = if (words.length > limit) colors.error else colors.onSurfaceVariant)
                        Text(when {
                            summarizing && page?.confirmed == null -> t("Save privately first. You decide whether to share.", "先私存，再决定是否共享。")
                            summarizing && words.isBlank() -> t("Remove this preference and revoke access.", "移除偏好并撤销授权。")
                            scoped -> t("Editing ends future access.", "修订后会撤销授权。")
                            page?.confirmed != null -> t("Editing clears the preference and its access.", "修订将清除偏好及授权。")
                            else -> t("Only you can see this note.", "只有你能看到这条笔记。")
                        }, Modifier.padding(vertical = 14.dp), color = colors.onSurfaceVariant, fontSize = 14.sp)
                        Button(onClick = {
                            perform(t("Couldn’t save. Your draft is still here.", "保存失败，草稿仍在。")) {
                                val saved = withContext(Dispatchers.IO) {
                                    when {
                                        page == null -> bookNow.add("", words)
                                        summarizing -> bookNow.confirmDesign(page,
                                            requireNotNull(purpose), words.takeIf { it.isNotBlank() })
                                        page.isComparison -> bookNow.designNote(page, requireNotNull(page.designUse), words)
                                        else -> bookNow.revise(page, source, words)
                                    }
                                }
                                pages = listOf(saved) + pages.filterNot { it.id == saved.id }
                                reading = saved
                                earlier = emptyList()
                                leaveEditor()
                                scope.launch { index.scrollToItem(0) }
                            }
                        }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            enabled = !busy && changed && source.length <= 8000 && words.length <= limit &&
                                (!summarizing || purpose != null) &&
                                (words.isNotBlank() || (summarizing && page?.confirmed != null) || (!scoped && source.isNotBlank())), colors = button) {
                            Text(when {
                                summarizing && page?.confirmed == null -> t("Save privately", "仅为自己保存")
                                summarizing && words.isBlank() -> t("Remove", "移除")
                                page == null -> t("Save privately", "仅为自己保存")
                                else -> t("Save changes", "保存修改")
                            })
                        }
                    }
                }
                page != null -> key(page.id, page.revision) {
                    LazyColumn(Modifier.fillMaxSize()) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(date.format(Date(page.updatedAt)).replace(" AM","\u00a0AM").replace(" PM","\u00a0PM"), Modifier.weight(1f), fontSize = 14.sp,
                                    color = colors.onSurfaceVariant)
                                TextButton(onClick = { edit(page) }, enabled = !busy) {
                                    Text(t("Edit", "修订"), color = violet)
                                }
                                IconButton(onClick = { deleting = true }, enabled = !busy,
                                    modifier = Modifier.semantics { contentDescription = t("Delete page", "删除书页") }) {
                                    Glyph("delete", colors.onSurfaceVariant, Modifier.size(20.dp))
                                }
                            }
                            Passage(page, violet, zh, room)
                            ReadingAction(t("Quote in chat", "在对话中引用"), "", !busy) { quote(page) }
                            page.confirmed?.let { prior ->
                                ReadingAction(t("Correct text", "修订内容"), prior.purpose.label(zh), !busy) {
                                    preference(page)
                                }
                            }
                            if (page.designUse != null) ReadingAccess(bookNow, page, zh, violet, !busy)
                            if (page.revision > 1) {
                                ReadingAction(if (earlier.isEmpty()) t("Earlier versions", "查看早期版本")
                                    else t("Hide earlier versions", "收起早期版本"), "", !busy) {
                                    if (earlier.isNotEmpty()) earlier = emptyList()
                                    else perform(t("Couldn’t read earlier versions.", "无法读取早期版本。")) {
                                        earlier = withContext(Dispatchers.IO) { bookNow.history(page).drop(1) }
                                    }
                                }
                            }
                        }
                        items(earlier, key = { it.revision }) { previous ->
                            Text(t("Version ${previous.revision}", "第 ${previous.revision} 版") +
                                " · " + date.format(Date(previous.updatedAt)), color = colors.onSurfaceVariant, fontSize = 14.sp)
                            Passage(previous, violet, zh, room)
                        }
                    }
                }
                pages.isEmpty() -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 42.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Glyph("file", violet, Modifier.size(40.dp))
                    Spacer(Modifier.height(18.dp))
                    Text(t("Keep a thought", "留下一点想法"), fontFamily = FontFamily.Serif, fontSize = 22.sp)
                    Text(t("A private space for your own words and passages you choose.", "在这里私下保存自己的文字和你选取的片段。"),
                        Modifier.padding(vertical = 16.dp), color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                    Button(onClick = { newNote() }, colors = button, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(t("Write a note", "写笔记"))
                    }
                    if (available.isNotEmpty()) {
                        Spacer(Modifier.height(28.dp))
                        ReadingAction(t("Find a conversation", "查找对话"), t("Search your own messages", "搜索自己发过的消息")) { picking = true }
                    }
                }
                else -> {
                    LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("ophelia-notes/index"), state = index) {
                        item {
                            ReadingAction(t("Write a note", "写笔记"), "", icon = "edit") { newNote() }
                            if (available.isNotEmpty()) ReadingAction(t("Find a conversation", "查找对话"), "", icon = "file") { picking = true }
                        }
                        items(pages, key = { it.id }) { entry ->
                            Column(Modifier.fillMaxWidth().clickable { reading = entry }.padding(vertical = 18.dp)) {
                                Text(date.format(Date(entry.updatedAt)), color = violet, fontSize = 14.sp)
                                Spacer(Modifier.height(6.dp))
                                Text(if (entry.isComparison) entry.designUse?.label(zh) ?: entry.situation else entry.situation.ifBlank { NoteReading.preview(entry.observation) }, fontFamily = FontFamily.Serif,
                                    fontSize = 23.sp, lineHeight = 30.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                if (entry.isComparison && entry.observation.isNotBlank()) {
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

    @Composable private fun PrivateNote(source: String) {
        val text = noteTypography(source)
        Text(text, Modifier.fillMaxWidth().testTag("ophelia-notes/passage").padding(top = 8.dp),
            fontSize = 18.sp, lineHeight = 29.sp)
    }

    @Composable private fun Passage(entry: OpheliaPage, violet: Color, zh: Boolean, room: RoomPort) {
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
                    if (!entry.isComparison) Text(if (entry.situation.isEmpty()) t("Private note", "私人笔记") else t("Saved excerpt", "已保存的摘录"),
                        color = violet, fontSize = 14.sp)
                    if (entry.isComparison) Text(entry.observation, fontSize = 18.sp, lineHeight = 29.sp)
                    else if (entry.situation.isBlank()) PrivateNote(entry.observation)
                    else room.AssistantReply(entry.observation)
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


@Composable
internal fun noteTypography(source: String, compact: Boolean = false): androidx.compose.ui.text.AnnotatedString {
    val lines = remember(source) { NoteReading.lines(source) }
    return remember(lines, compact) {
        buildAnnotatedString {
            lines.forEachIndexed { i, line ->
                if (i > 0) append('\n')
                val start = length
                if (line.bullet) append("•  ")
                for (run in line.runs) when {
                    run.bold -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(run.text) }
                    run.code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(run.text) }
                    else -> append(run.text)
                }
                if (line.heading) addStyle(SpanStyle(fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.SemiBold, fontSize = if (compact) 18.sp else 23.sp), start, length)
            }
        }
    }
}
