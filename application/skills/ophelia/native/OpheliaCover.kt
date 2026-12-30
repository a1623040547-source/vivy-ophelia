package app.vivy.android

// A two-plate print. Only the visible opening participates: a later chapter, a
// device migration or a change of shelf order must not rebrand a volume.
internal data class CoverPlate(val color: String, val path: String)
internal data class CoverPrint(val paper: String, val ink: String, val plates: List<CoverPlate>)

private enum class Mark(words: String) {
    LEAF("plant garden seed leaf flower tree root grow bloom sprout herb orchard forest 种植 花园 种子 树 发芽 植物 叶子 花开"),
    ARCH("door home house room window welcome gate hall entrance shelter courtyard 门 家里 屋 窗 欢迎 庭院"),
    SOUND("music song voice sing choir melody note piano violin guitar rhythm sound concert 音乐 声音 歌 合唱 琴 旋律 节奏"),
    ORBIT("moon sky star planet sun sunset sunrise dawn dusk light 月亮 星 夜空 天空 日出 黎明 黄昏 日落"),
    WATER("water wave tide sea ocean river lake coast shore beach harbor reef rain 水面 浪 潮 海 河 湖 岸 雨"),
    RIDGE("hill mountain valley stone cliff peak rock summit field meadow 山 谷 岩石 峰 草地"),
    ROUTE("road path walk journey train rail station travel trail bridge flight bicycle trip 路 步行 散步 旅行 火车 车站 桥 骑行");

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
    val subject = best(Mark.LEAF, Mark.ARCH, Mark.SOUND, Mark.ORBIT)
    val ground = best(Mark.WATER, Mark.RIDGE, Mark.ROUTE)
    val dark = subject == Mark.ORBIT || subject == Mark.SOUND || ground == Mark.RIDGE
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
            for (i in 0..5) {
                val x = i * 11
                cut(if (i == 2) accent else ink,
                    "M$x 98 Q${x+68} -60 ${x+103} 93 Q${x+68} -36 $x 98")
            }
        }
        Mark.ORBIT -> cut(accent, "M69 40 C69 2 127 2 127 40 C127 78 69 78 69 40")
        else -> Unit
    }
    val horizon = if (subject == null) 0 else 32
    when (ground) {
        Mark.WATER -> {
            cut(mid, "M0 ${horizon+31} Q39 ${horizon-1} 86 ${horizon+28} T180 ${horizon+19} V108 H0 Z")
            cut(ink, "M0 76 C65 112 88 43 160 69 V108 H0 Z")
            cut(paper, "M12 89 C78 104 88 62 153 81 C88 69 75 111 12 89")
        }
        Mark.RIDGE -> {
            cut(mid, "M0 89 L60 ${horizon+10} L132 108 H0 Z")
            cut(ink, "M24 108 L113 ${horizon+19} L160 73 V108 Z")
        }
        Mark.ROUTE -> {
            cut(mid, "M0 108 Q28 74 111 ${horizon+16} Q65 75 57 108 Z")
            cut(ink, "M72 108 Q77 72 116 ${horizon+16} Q89 74 135 108 Z")
        }
        else -> if (subject == null) {
            // A wordless colophon made from line lengths, without exposing body text.
            val lines = body.lineSequence().filter { it.isNotBlank() }.take(6).toList()
            for (i in 0..5) {
                val x = 24 + (lines.getOrNull(i)?.length ?: title.length + i * 17) % 92
                cut(if (i == 2) accent else ink, "M19 ${28+i*10} H${x+20} v5 H19 Z")
            }
        }
    }
    return CoverPrint(paper, ink, plates)
}
