package app.vivy.android

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier

// Compose in an isolated test surface. No room, network, user records or persistence.
@Composable
internal fun OpheliaShelfSample() {
    val volumes = remember {
        listOf(
            "The Quiet Between Trains" to "## Platform light\n\nA long window catches the platform clock. For one second it has two hands and two shadows. The train moves. The shadows travel.\n\n## A later train\n\nThe light comes back before the sound does.",
            "A Room for Sound" to "## Two notes\n\nA note ends at the piano. In the stairwell it lasts another breath.",
            "A long title in the margins of a very small book" to "## Reflow\n\n" + (1..90).joinToString("\n\n") { "§ $it · A folded map, a window, a pale line running through the hills. 暮色慢慢落下，风向变了。" } + "\n\n§ 91 · “Last line?” — 终章。🌒"
        ).mapIndexed { i, (title,text) -> OpheliaVolume("proof-${listOf(1,0,4)[i]}",title,text,1L,0L,emptyList(),false) }
    }
    var selected by remember { mutableStateOf<OpheliaVolume?>(null) }
    val book = selected
    if (book == null) VolumeGrid(volumes,false,Modifier.fillMaxSize(),{selected=it})
    else androidx.compose.foundation.layout.Column {
        TextButton({selected=null}) { Text("Bookshelf") }
        VolumeReader(book,false) { selected=null }
    }
}
