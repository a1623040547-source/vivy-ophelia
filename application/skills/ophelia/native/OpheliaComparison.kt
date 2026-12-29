package app.vivy.android

import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*

/** Same passage on two pages. A tap proposes wording, it never records an inferred trait. */
@Composable
internal fun ReadingSamples(zh: Boolean, enabled: Boolean, draft: String, change: (String) -> Unit) {
    fun t(en: String, cn: String) = if (zh) cn else en
    val bright = t("For reading in Vivy, I prefer a light page with a prominent serif title.",
        "在 Vivy 阅读时，我更喜欢浅色书页，标题醒目，用衬线字体。")
    val dark = t("For reading in Vivy, I prefer a dark page with a quiet title and more emphasis on the text.",
        "在 Vivy 阅读时，我更喜欢深色书页，弱化标题，让正文更突出。")
    Text(t("Which is easier to read?", "哪种读起来更舒服？"), fontFamily = FontFamily.Serif,
        fontSize = 26.sp, lineHeight = 33.sp, modifier = Modifier.semantics { heading() })
    Text(t("Choose a page or write your own answer.", "选一页，或直接写下自己的感受。"),
        Modifier.padding(top = 4.dp, bottom = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    var replace by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (light in listOf(true, false)) {
            val proposal = if (light) bright else dark
            val paper = if (light) Color(0xfff3eff6) else Color(0xff221931)
            val ink = if (light) Color(0xff221531) else Color(0xfff6f1fc)
            val accent = if (light) Color(0xff62398b) else Color(0xffccb1f7)
            val selected = draft == proposal
            Column(Modifier.fillMaxWidth().background(paper).selectable(selected, enabled, Role.RadioButton) {
                if (draft.isNotBlank() && draft != bright && draft != dark) replace = proposal
                else change(proposal)
            }.padding(horizontal = 18.dp, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("The night ferry", "夜渡"), Modifier.weight(1f), color = if (light) ink else accent,
                        fontSize = if (light) 25.sp else 16.sp, lineHeight = if (light) 31.sp else 24.sp,
                        fontFamily = if (light) FontFamily.Serif else FontFamily.Default,
                        fontWeight = if (light) FontWeight.Bold else FontWeight.Medium)
                    RadioButton(selected, null, enabled = enabled,
                        colors = RadioButtonDefaults.colors(selectedColor = accent, unselectedColor = accent))
                }
                Spacer(Modifier.height(if (light) 8.dp else 4.dp))
                Text(t("The last ferry left at nine. On the far bank, a bicycle light moved between the trees.",
                    "末班船九点离岸。河对面，一盏自行车灯在树影间穿行。"), color = ink,
                    fontSize = if (light) 16.sp else 18.sp, lineHeight = if (light) 23.sp else 27.sp,
                    fontFamily = if (light) FontFamily.Default else FontFamily.Serif)
            }
        }
    }
    replace?.let { suggestion ->
        ConfirmAction(t("Replace your answer?", "替换你的回答？"), suggestion,
            t("Replace", "替换"), t("Keep mine", "保留原文"), { replace = null }) {
            change(suggestion)
            replace = null
        }
    }
}

@Composable
internal fun ReadingAccess(book: OpheliaBook, page: OpheliaPage, zh: Boolean, violet: Color, enabled: Boolean) {
    if (!page.isComparison) return
    fun t(en: String, cn: String) = if (zh) cn else en
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    var shared by remember(page) { mutableStateOf<Boolean?>(null) }
    var updating by remember(page) { mutableStateOf(false) }
    var confirm by remember(page) { mutableStateOf(false) }
    var failure by remember(page) { mutableStateOf(false) }
    fun update(next: Boolean?) {
        if (updating) return
        updating = true
        failure = false
        scope.launch {
            try {
                shared = withContext(Dispatchers.IO) {
                    if (next != null) OpheliaAccess.set(book, page, next)
                    OpheliaAccess.isShared(book, page).also { if (next != null) check(it == next) }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failure = true; shared = null }
            finally { updating = false }
        }
    }
    LaunchedEffect(page) { update(null) }
    HorizontalDivider()
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(t("Matsumoto", "松本"), fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(if (failure) t("Couldn’t verify access.", "无法核对授权状态。")
                else if (shared == true) t("Shared for reading layouts in Vivy", "仅用于 Vivy 阅读排版")
                else if (shared == false) t("Private", "仅自己可见")
                else t("Checking access…", "正在核对授权…"), fontSize = 14.sp, lineHeight = 20.sp,
                color = if (failure) colors.error else colors.onSurfaceVariant)
        }
        if (failure) TextButton({ update(null) }, enabled = !updating) { Text(t("Retry", "重试")) }
        else if (shared != null) OutlinedButton({
            if (shared == true) update(false) else confirm = true
        }, enabled = enabled && !updating) {
            Text(if (shared == true) t("Revoke", "撤回") else t("Share…", "共享…"), color = violet)
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false }, containerColor = colors.surface,
        title = { Text(t("Share with Matsumoto?", "共享给松本？")) },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                Text(t("Only this answer, for reading layouts in Vivy.", "仅共享这一条回答，用于 Vivy 阅读排版。"))
                Text(page.observation, Modifier.padding(vertical = 16.dp), fontFamily = FontFamily.Serif,
                    fontSize = 18.sp, lineHeight = 26.sp, color = colors.onSurface)
                Text(t("This replaces any previous answer. Edits need fresh permission. Revoking stops future use but can’t recall requests already sent.",
                    "本次共享会替换之前的回答。修订后需重新授权。撤回可阻止后续读取，已发出的请求无法收回。"))
            }
        },
        confirmButton = { Button({ confirm = false; update(true) },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xff352049), contentColor = Color.White)) {
            Text(t("Share this answer", "共享这条回答"))
        } },
        dismissButton = { TextButton({ confirm = false }) { Text(t("Cancel", "取消"), color = colors.onSurface) } }
    )
}
