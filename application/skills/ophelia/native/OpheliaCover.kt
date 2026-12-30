package app.vivy.android

// A two-plate print. Only the visible opening participates: a later chapter, a
// device migration or a change of shelf order must not rebrand a volume.
internal data class CoverPlate(val color: String, val path: String)
internal data class CoverPrint(val paper: String, val ink: String, val plates: List<CoverPlate>)

private enum class Mark(words: String) {
    LEAF("plant garden seed leaf flower tree root grow bloom sprout herb orchard forest 种植 花园 种子 树 发芽 植物 叶子 花开"),
    ARCH("door home house room window welcome gate hall entrance shelter courtyard 门 家里 屋 窗 欢迎 庭院"),
    SOUND("music song voice sing choir melody note piano violin guitar rhythm sound concert 音乐 声音 歌 合唱 琴 旋律 节奏"),
    NIGHT("moon star planet dusk night moonlight 月亮 星 夜空 黄昏 月光"),
    DAY("sky sun sunset sunrise dawn light 天空 日出 黎明 日落"),
    WATER("water wave tide sea ocean river lake coast shore beach harbor reef rain 水面 浪 潮 海 河 湖 岸 雨"),
    RIDGE("hill mountain valley stone cliff peak rock summit field meadow 山 谷 岩石 峰 草地"),
    RAIL("train rail station 火车 车站"),
    ROUTE("road path walk journey travel trail bridge flight bicycle trip 路 步行 散步 旅行 桥 骑行");

    private val clues = words.split(' ')
    fun evidence(text: String, tokens: Set<String>) = clues.count {
        if (it[0] in 'a'..'z') it in tokens else it in text
    }
}

private val word = Regex("[a-z]+")
private fun tokens(text: String) = word.findAll(text).map { it.value.removeSuffix("s") }.toSet()

internal fun coverPrint(title: String, opening: String): CoverPrint {
    val start = opening.take(2800).trimStart().substringBefore("\n## ")
    val heading = if (start.startsWith("## ")) start.substringBefore('\n') else ""
    val body = start.removePrefix(heading).lowercase()
    val label = "$title $heading".lowercase()
    val bodyWords = tokens(body)
    val labelWords = tokens(label)
    val weights = Mark.entries.associateWith { it.evidence(body, bodyWords) * 2 + it.evidence(label, labelWords) }
    fun best(vararg options: Mark) = options.maxBy { weights.getValue(it) }.takeIf { weights.getValue(it) > 0 }
    // Prefer the broader landscape to a vehicle when evidence is tied.
    val ground = best(Mark.WATER, Mark.RIDGE, Mark.ROUTE, Mark.RAIL)
    // Keep heavy silhouettes apart. Transit leaves the sky clear; a doorway
    // already occupies the entire foreground, so never run a road through it.
    val subject = if (ground == Mark.RAIL) best(Mark.NIGHT, Mark.DAY)
        else best(Mark.LEAF, Mark.SOUND, Mark.NIGHT, Mark.ARCH, Mark.DAY)
    val dark = subject == Mark.NIGHT || subject == Mark.DAY || subject == Mark.SOUND || ground == Mark.RIDGE
    val paper = if (dark) "#261C37" else "#F3EDDF"
    val ink = if (dark) "#FFF2DB" else "#281A36"
    val mid = if (dark) "#927AB2" else "#AA95C2"
    val accent = if (dark) "#E7AD86" else "#B05138"
    val plates = mutableListOf<CoverPlate>()
    // 160 x 108, from the lower trim edge. Broad shapes survive the smallest grid.
    fun cut(color: String, path: String) { plates.add(CoverPlate(color, path)) }
    when (subject) {
        Mark.LEAF -> {
            cut(mid, "M97 108 Q61 72 89 12 Q123 55 97 108 M88 89 Q96 34 152 23 Q150 70 88 89")
            cut(ink, "M89 108 Q77 52 25 42 Q29 94 89 108 M96 108 Q113 67 150 69 Q137 104 96 108")
            cut(accent, "M87 108 L92 30 L90 108 Z")
        }
        Mark.ARCH -> {
            cut(mid, "M39 108 V54 C39 0 121 0 121 54 V108 Z")
            cut(ink, "M56 108 V54 C56 21 104 21 104 54 V108 Z")
            cut(accent, "M56 108 V57 L88 43 V108 Z")
            cut(paper, "M79 74 H83 V78 H79 Z")
        }
        Mark.SOUND -> {
            // Leave open space under the suspended notes for a second plate.
            for (i in 0..4) {
                val y = i * 7
                cut(mid, "M0 ${y+23} C52 ${y-5} 95 ${y+55} 160 ${y+12} v2 C95 ${y+57} 52 ${y-3} 0 ${y+25} Z")
            }
            cut(ink, "M62 21 L114 10 V53 H109 V23 L67 32 V65 H62 Z")
            cut(accent, "M67 64 C67 51 42 59 42 70 C42 83 67 75 67 64 M114 53 C114 40 89 48 89 59 C89 72 114 64 114 53")
        }
        Mark.NIGHT -> {
            cut(ink, "M51 9 C15 19 25 69 70 55 Q36 51 51 9")
            cut(mid, "M106 9 L109 20 L119 23 L109 26 L106 37 L103 26 L93 23 L103 20 Z")
        }
        Mark.DAY -> cut(accent, "M69 40 C69 2 127 2 127 40 C127 78 69 78 69 40")
        else -> Unit
    }
    // A shallow landscape strip must not obscure the subject.
    val horizon = when (subject) {
        null -> 0
        Mark.NIGHT, Mark.DAY -> 32
        else -> 68
    }
    when (ground) {
        Mark.RAIL -> {
            val y = if (subject == null) 34 else 57
            cut(mid, "M0 $y H103 Q130 $y 154 ${y+30} H0 Z")
            cut(ink, "M0 ${y+29} H154 Q170 ${y+43} 141 ${y+43} H0 Z")
            cut(paper, "M109 ${y+6} Q125 ${y+6} 140 ${y+21} H109 Z")
            for (x in 6..94 step 18) {
                cut(if (x == 60) accent else paper, "M$x ${y+6} h12 v15 h-12 Z")
            }
            cut(ink, "M0 ${y+46} H160 v2 H0 Z")
        }
        Mark.WATER -> {
            val y = if (horizon > 32) 87 else 66
            cut(mid, "M0 ${horizon+26} Q39 ${horizon+1} 86 ${horizon+21} T180 ${horizon+19} V108 H0 Z")
            cut(ink, "M0 ${y+10} C65 ${y+46} 88 ${y-23} 160 ${y+3} V120 H0 Z")
            if (y == 66) cut(paper, "M12 89 C78 104 88 62 153 81 C88 69 75 111 12 89")
        }
        Mark.RIDGE -> {
            cut(mid, "M0 89 L60 ${horizon+10} L132 108 H0 Z")
            cut(ink, "M24 108 L113 ${horizon+19} L160 73 V108 Z")
        }
        Mark.ROUTE -> if (subject == Mark.ARCH) {
            cut(ink, "M0 108 L56 91 H104 L160 108 Z")
            cut(paper, "M0 108 L56 91 H88 L48 108 Z")
        } else {
            cut(mid, "M0 108 Q28 74 111 ${horizon+16} Q65 75 57 108 Z")
            cut(ink, "M72 108 Q77 72 116 ${horizon+16} Q89 74 135 108 Z")
        }
        else -> if (subject == null) {
            // Unillustrated edition: a folded folio and ribbon. No inference
            // about the subject or reproduction of a private passage.
            val fold = 62 + title.codePointCount(0, title.length).coerceAtMost(32)
            cut(mid, "M18 36 Q52 27 $fold 49 V108 Q52 86 18 94 Z")
            cut(ink, "M$fold 49 Q105 29 146 34 V94 Q105 89 $fold 108 Z")
            cut(paper, "M$fold 49 Q100 17 134 17 V83 Q106 81 $fold 108 Z")
            cut(mid, "M$fold 49 Q88 16 113 9 V76 Q93 78 $fold 108 Z")
            cut(accent, "M36 34 H48 V87 L42 80 L36 87 Z")
        }
    }
    return CoverPrint(paper, ink, plates)
}
