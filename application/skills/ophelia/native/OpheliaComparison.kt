package app.vivy.android

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReadingAccess(book: OpheliaBook, page: OpheliaPage, zh: Boolean, violet: Color, enabled: Boolean) {
    val summary = page.projection ?: return
    val use = page.designUse?.label(zh) ?: return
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
    FlowRow(
        Modifier.fillMaxWidth().testTag("ophelia-share/access").padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Column(Modifier.align(Alignment.CenterVertically)) {
            Text(t("Matsumoto", "松本"), fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(if (failure) t("Couldn’t verify access.", "无法核对授权状态。")
                else if (shared == true) t("Vivy · $use", "Vivy · $use")
                else if (shared == false) t("Private", "仅自己可见")
                else t("Checking access…", "正在核对授权…"), fontSize = 14.sp, lineHeight = 20.sp,
                color = if (failure) colors.error else colors.onSurfaceVariant)
        }
        if (failure) TextButton({ update(null) }, modifier = Modifier.align(Alignment.CenterVertically), enabled = !updating) { Text(t("Retry", "重试")) }
        else if (shared != null) OutlinedButton({
            if (shared == true) update(false) else confirm = true
        }, modifier = Modifier.align(Alignment.CenterVertically), enabled = enabled && !updating) {
            Text(if (shared == true) t("Revoke", "撤回") else t("Share…", "共享…"), color = violet)
        }
    }
    if (confirm) AlertDialog(modifier = Modifier.testTag("ophelia-share/consent"),
        onDismissRequest = { confirm = false }, containerColor = colors.surface,
        title = { Text(t("Share with Matsumoto?", "共享给松本？")) },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                Text(t("Only this preference, for Vivy · $use.", "仅共享这条偏好，用于 Vivy · $use。"))
                Text(summary, Modifier.padding(vertical = 16.dp), fontFamily = FontFamily.Serif,
                    fontSize = 18.sp, lineHeight = 26.sp, color = colors.onSurface)
                Text(t("This replaces any previous shared preference, even for a different purpose. Editing makes it private. Revoking stops future reads but cannot recall model requests already sent.",
                    "本次共享将替换之前共享的偏好，即使用途不同。修订后需重新授权。撤回可阻止后续读取，已发出的请求无法收回。"))
            }
        },
        confirmButton = { Button({ confirm = false; update(true) },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xff352049), contentColor = Color.White)) {
            Text(t("Share", "共享偏好"))
        } },
        dismissButton = { TextButton({ confirm = false }) { Text(t("Cancel", "取消"), color = colors.onSurface) } }
    )
}
