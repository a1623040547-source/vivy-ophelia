package app.vivy.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.catch
import org.json.JSONObject

private const val voice = "You are Ophelia. Talk naturally in the user's language, including casual conversation. " +
    "Listen for details that matter to them. Leave space for uncertainty and correction. " +
    "Private book pages are separate from this chat."

private data class Exchange(val uid: String, val goal: String, val status: String, val job: String, val text: String) {
    val retryable get() = status in setOf("Interrupted", "Paused", "Provider failed", "Failed")
    val running get() = status == "Running"
}

private fun JSONObject.exchange(uid: String): Exchange {
    check(getString("sourceUid") == uid)
    val status = getString("status")
    return Exchange(uid, getString("goal"), status, getString("job"),
        if (status == "Running") optString("stream") else optString("text"))
}

@Composable
private fun TransferLabels(names: List<String>) {
    if (names.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (name in names) Box(Modifier.height(56.dp).widthIn(max = 185.dp)
            .background(colors.surfaceVariant, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart) {
            Text(name, color = colors.onSurfaceVariant, fontSize = 14.sp,
                maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
        }
    }
}

@Composable
internal fun OpheliaChat(host: Main, port: RoomPort, zh: Boolean, book: () -> Unit) {
    fun t(en: String, cn: String) = if (zh) cn else en
    val colors = MaterialTheme.colorScheme
    val accent = if (colors.surface.luminance() > .45f) Color(0xff563184) else Color(0xffD4B9FA)
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    var thread by remember(port) { mutableStateOf<OpheliaThread?>(null) }
    val turns = remember(port) { mutableStateListOf<Exchange>() }
    var draft by remember(port) { mutableStateOf("") }
    var sending by remember(port) { mutableStateOf(false) }
    var transfer by remember(port) { mutableStateOf<OpheliaTransfer?>(null) }
    var admissionFailed by remember(port) { mutableStateOf(false) }
    var error by remember(port) { mutableStateOf(false) }
    var refresh by remember(port) { mutableIntStateOf(0) }
    var limit by remember(port) { mutableIntStateOf(12) }

    val roomId = thread?.room
    val loading = remember { JSONObject() }
    val unreadable = remember { JSONObject() }
    var reloadFiles by remember(port) { mutableIntStateOf(0) }
    val files = if (roomId == null) loading else key(port, roomId, reloadFiles) {
        remember(port, roomId, reloadFiles) {
            port.attachmentDraft(roomId).catch { emit(unreadable) }
        }.collectAsState(initial = loading).value
    }
    val ready = files !== loading && files !== unreadable && roomId != null && !port.pickingAttachments(roomId)
    val shareId = files?.optString("id").orEmpty()
    val pendingShare = thread?.pendingShare.orEmpty()
    val attached = pendingShare == shareId

    LaunchedEffect(port, refresh, limit, sending) {
        if (sending) return@LaunchedEffect
        error = false
        try {
            var state = withContext(Dispatchers.IO) { OpheliaThread.open(host.noBackupFilesDir) }
            if (thread == null) draft = withContext(Dispatchers.IO) { state.draft(host.noBackupFilesDir) }
            val loaded = mutableListOf<Exchange>()
            for (uid in state.ids.takeLast(limit).asReversed()) {
                while (!port.attachedHere()) delay(350)
                val result = port.agentTurn(state.room, uid)?.exchange(uid)
                if (uid == state.ids.last() && state.pending.isNotEmpty()) {
                    if (result != null) {
                        // Core may have accepted the turn before we lost the receipt.
                        // Only the exact, immutable picker revision can be retired.
                        check(result.goal == state.pending)
                        if (state.pendingShare.isNotEmpty()) port.discardShare(state.room, state.pendingShare)
                        state = withContext(Dispatchers.IO) {
                            state.accept(host.noBackupFilesDir, uid, result.goal)
                        }
                    } else {
                        loaded += Exchange(uid, state.pending, "Unsent", "", "")
                        continue
                    }
                }
                loaded += result ?: Exchange(uid, "", "Unavailable", "", "")
            }
            if (loaded.firstOrNull()?.running == true) admissionFailed = false
            turns.clear()
            turns.addAll(loaded)
            thread = state
            while (turns.firstOrNull()?.running == true) {
                delay(400)
                if (!port.attachedHere()) continue
                val uid = turns.first().uid
                turns[0] = checkNotNull(port.agentTurn(state.room, uid)).exchange(uid)
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = true }
    }

    fun send(retry: Exchange? = null) {
        val state = thread ?: return
        if (sending || !port.attachedHere() || !ready) return
        val revision = state.revisionFor(shareId, retry?.uid) ?: return
        if (!port.conversation.connected()) {
            port.showConnection {}
            return
        }
        val goal = retry?.goal ?: draft.trim().ifEmpty {
            if (revision.isEmpty()) "" else t("Shared files", "分享的文件")
        }
        if (goal.isBlank() || goal.length > 1600) return
        admissionFailed = false
        sending = true
        scope.launch {
            try {
                val names = if (revision.isEmpty()) emptyList() else {
                    val rows = checkNotNull(files).getJSONArray("attachments")
                    List(rows.length()) { rows.getJSONObject(it).getString("name") }
                }
                val next = if (retry == null) withContext(Dispatchers.IO) {
                    state.begin(host.noBackupFilesDir, goal, revision)
                } else state
                val uid = next.ids.last()
                if (names.isNotEmpty()) transfer = OpheliaTransfer(next.room, uid, revision, names)
                if (retry?.status == "Unsent") turns[0] = retry.copy(status = "Running")
                if (retry == null) {
                    thread = next
                    draft = ""
                    turns.add(0, Exchange(uid, goal, "Running", "", ""))
                    list.scrollToItem(0)
                }
                val accepted = retry?.status == "Unsent" && port.agentTurn(next.room, uid) != null
                admissionFailed = !accepted && port.sendAgent(next.room, uid, goal, voice,
                    retry?.job.orEmpty(), shareId = revision) == null
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { admissionFailed = true }
            finally { refresh++; sending = false }
        }
    }

    val last = turns.firstOrNull()
    val running = last?.running == true
    // Keep the picker visible until admission has a UID. Then only that message
    // represents the files, even if the draft flow trails the receipt.
    val moving = last != null && last.status != "Unsent" &&
        transfer?.moving(roomId, last.uid, shareId) == true
    val editable = !moving && thread?.pending == "" && !sending && !error && last?.status != "Unsent"
    val canSend = editable && ready && !running && (draft.isNotBlank() || shareId.isNotEmpty()) && draft.length <= 1600
    Column(Modifier.fillMaxSize().imePadding()) {
        if (turns.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (thread != null && !error) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val art = remember(host) { host.skills.library.installed().firstOrNull { it.id == "ophelia" }?.icon }
                    SkillIcon(art, "Ophelia", Modifier.size(64.dp))
                    Spacer(Modifier.height(16.dp))
                    Text(t("Hi, I’m Ophelia.", "你好，我是 Ophelia。"), fontSize = 23.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(t("How’s your day going?", "今天过得怎么样？"), color = colors.onSurfaceVariant)
                }
            }
        } else LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, reverseLayout = true) {
            items(turns, key = { it.uid }) { turn ->
                Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                    val labels = transfer?.takeIf { it.matches(roomId, turn.uid) }?.names.orEmpty()
                    if (roomId != null && turn.job.isNotEmpty()) {
                        port.SentAttachments(roomId, turn.uid, zh) { TransferLabels(labels) }
                    } else if (turn.running) TransferLabels(labels)
                    if (turn.goal.isNotBlank()) Text(turn.goal, Modifier.align(Alignment.End)
                        .fillMaxWidth(.86f).wrapContentWidth(Alignment.End)
                        .background(colors.surfaceVariant, RoundedCornerShape(20.dp)).padding(14.dp, 10.dp))
                    Spacer(Modifier.height(14.dp))
                    if (turn.text.isNotBlank()) port.AssistantReply(turn.text)
                    if (turn.running && turn.text.isBlank()) CircularProgressIndicator(Modifier.size(16.dp), accent, 2.dp)
                    else if (turn.status == "Unsent" || turn.retryable) {
                        Text(if (turn.status == "Unsent") t("Message not sent.", "消息尚未发送。")
                            else t("Reply interrupted.", "回复已中断。"), color = colors.onSurfaceVariant)
                        if (turn.uid == last?.uid) Row {
                            TextButton({ send(turn) }, enabled = !sending && !error && ready &&
                                (turn.status != "Unsent" || attached)) { Text(t("Try again", "重试")) }
                            if (turn.status == "Unsent") TextButton({
                                val state = thread ?: return@TextButton
                                sending = true
                                scope.launch {
                                    try {
                                        if (port.agentTurn(state.room, turn.uid) == null) {
                                            withContext(Dispatchers.IO) { state.unsend(host.noBackupFilesDir, turn.uid) }
                                            draft = turn.goal
                                        }
                                    } catch (e: CancellationException) { throw e }
                                    catch (_: Exception) { error = true }
                                    finally { refresh++; sending = false }
                                }
                            }, enabled = !sending && !error && draft.isEmpty()) { Text(t("Edit", "编辑")) }
                        }
                    } else if (!turn.running && turn.text.isBlank()) Text(
                        if (turn.status == "Cancelled") t("Stopped", "已停止") else t("Reply unavailable", "暂无回复"),
                        color = colors.onSurfaceVariant)
                }
            }
            if ((thread?.ids?.size ?: 0) > limit) item {
                TextButton({ limit += 12 }, enabled = !sending) { Text(t("Earlier messages", "更早的消息")) }
            }
        }
        if (error) TextButton({ refresh++ }) { Text(t("Couldn’t refresh. Try again", "刷新失败，重试")) }
        else if (admissionFailed && (draft.isNotBlank() || shareId.isNotEmpty()) && last?.status != "Unsent")
            Text(t("Couldn’t send. Your draft is still here.", "未能发送，草稿仍在。"), color = colors.error)
        if (files === unreadable) TextButton({ reloadFiles++ }) {
            Text(t("Couldn’t load attachments. Retry", "附件加载失败，重试"))
        } else if (roomId != null && files !== loading && !moving) {
            if (pendingShare.isNotEmpty() && !attached && last?.status == "Unsent")
                Text(t("Attachments changed. Edit the message to review them.", "附件已更改，请编辑消息并检查附件。"),
                    color = colors.error)
            else port.AttachmentStrip(roomId, files, zh, editable && ready)
        }
        if (draft.length > 1500) Text("${draft.length} / 1600",
            color = if (draft.length > 1600) colors.error else colors.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)
            .background(colors.surfaceVariant, RoundedCornerShape(26.dp)).padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (roomId != null) port.AttachmentButton(roomId, zh, editable && ready)
            IconButton(onClick = book, modifier = Modifier.semantics {
                contentDescription = t("My pages", "我的书页")
            }) {
                Canvas(Modifier.size(22.dp)) {
                    val w = size.width
                    val h = size.height
                    val pages = Path().apply {
                        moveTo(w * .5f, h * .24f)
                        quadraticTo(w * .3f, h * .1f, w * .055f, h * .18f)
                        lineTo(w * .055f, h * .82f)
                        quadraticTo(w * .3f, h * .74f, w * .5f, h * .88f)
                        quadraticTo(w * .7f, h * .74f, w * .945f, h * .82f)
                        lineTo(w * .945f, h * .18f)
                        quadraticTo(w * .7f, h * .1f, w * .5f, h * .24f)
                        lineTo(w * .5f, h * .88f)
                    }
                    drawPath(pages, accent, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
                }
            }
            BasicTextField(draft, { text ->
                draft = text
                thread?.edit(text) { host.noBackupFilesDir }
            }, Modifier.weight(1f).padding(vertical = 12.dp),
                enabled = editable, maxLines = 5, textStyle = TextStyle(color = colors.onSurface, fontSize = 16.sp),
                cursorBrush = SolidColor(accent), decorationBox = { field ->
                    if (draft.isEmpty()) Text(t("Message Ophelia", "和 Ophelia 聊聊"), color = colors.onSurfaceVariant)
                    field()
                })
            val stop = last != null && last.running && last.job.isNotBlank()
            IconButton(onClick = {
                if (stop) port.stopAgent(checkNotNull(thread).room, last.uid, last.job) else send()
            }, enabled = canSend || stop, modifier = Modifier.semantics {
                contentDescription = if (stop) t("Stop", "停止") else t("Send", "发送")
            }) {
                Canvas(Modifier.size(36.dp).background(colors.onSurface.copy(alpha = if (canSend || stop) 1f else .3f), CircleShape)
                    .padding(if (stop) 12.dp else 10.dp)) {
                    if (stop) drawRect(colors.surface)
                    else {
                        val top = Offset(center.x, 1f)
                        for (end in listOf(Offset(center.x, size.height), Offset(1f, center.y), Offset(size.width, center.y)))
                            drawLine(colors.surface, top, end, 2.dp.toPx(), StrokeCap.Round)
                    }
                }
            }
        }
    }
}
