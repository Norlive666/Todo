package cn.norlive.focus.data

const val DEFAULT_THEME = "826CE5"
data class Swatch(val name: String, val hex: String)
val swatches = listOf(
    Swatch("雾紫", DEFAULT_THEME), Swatch("樱粉", "EB7499"),
    Swatch("晴空", "1DA6BB"), Swatch("薄荷", "21AC92"),
    Swatch("蓝莓", "557EE6"), Swatch("桃杏", "E78952"),
    Swatch("珊瑚", "EF6766"), Swatch("青柠", "80A848"),
    Swatch("丁香", "AF76D1"), Swatch("湖蓝", "4A97CD"),
    Swatch("玫瑰", "D96383"), Swatch("松石", "298C89"),
    Swatch("奶茶", "B88565"), Swatch("雾蓝", "738CB5"),
    Swatch("石墨", "636C7B"), Swatch("海军蓝", "434E85")
)
private val rgb = Regex("[0-9A-Fa-f]{6}")
fun normalizeTheme(raw: String): String? =
    raw.trim().removePrefix("#").takeIf(rgb::matches)?.uppercase()

fun themeName(hex: String) = swatches.firstOrNull { it.hex == hex }?.name ?: "自定义"
