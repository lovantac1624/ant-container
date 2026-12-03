package vn.antcontainer.auto

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import hieu9779.automate.core.detection.model.GrayImage
import java.io.File

/**
 * The single template loader for the in-app auto (M1 phase B).
 *
 * Every template lookup goes through here. Resolution order for a name:
 *  1. `<externalBase>/antauto/templates_vn/<name>` — the on-device store
 *     the harvest mode writes (Vietnamese-UI crops at the real frame size);
 *  2. the bundled asset `antauto/templates/<name>` (the English-UI crops
 *     copied from the VMOS build).
 *
 * The source of every template is logged, so a scan log always shows
 * whether the engine ran on harvested VN templates or EN fallbacks.
 */
class TemplateStore(
    private val assets: AssetManager,
    private val externalBase: File,
    private val log: (String) -> Unit
) {

    /** Directory the harvest mode writes harvested templates into. */
    val templatesVnDir: File = File(externalBase, "antauto/templates_vn")

    /** Directory the dump/harvest modes write full frames into. */
    val framesDir: File = File(externalBase, "antauto/frames")

    /**
     * Band-relative row-title templates (M2 harvest v2):
     * `templates_vn/rowtitles/rt_<seq>.png`, seq = panel traversal order.
     */
    val rowTitlesDir: File = File(templatesVnDir, "rowtitles")

    /** True when [name] exists as a harvested file in templates_vn. */
    fun hasExternal(name: String): Boolean = File(templatesVnDir, name).isFile

    /**
     * Loads template [name] as grayscale: harvested file first, bundled
     * asset second. Logs the winning source (or the failure). Null when
     * neither source yields a decodable PNG.
     */
    fun load(name: String): GrayImage? {
        val external = File(templatesVnDir, name)
        if (external.isFile) {
            val gray = grayFromFile(external)
            if (gray != null) {
                log("template $name: source=external templates_vn (${gray.width}x${gray.height}, ${external.length()} bytes)")
                return gray
            }
            log("template $name: external file ${external.absolutePath} exists but failed to decode; trying assets")
        }
        val fromAssets = AutoVision.grayFromAsset(assets, "antauto/templates/$name")
        if (fromAssets != null) {
            log("template $name: source=assets antauto/templates (${fromAssets.width}x${fromAssets.height})")
            return fromAssets
        }
        log("template $name: FAILED to load (no templates_vn file, no asset)")
        return null
    }

    /** Digit glyph templates still ship only as assets. */
    fun loadDigitGlyphs(): Int = AutoVision.loadDigitGlyphs(assets)

    /**
     * All harvested row-title templates as seq -> grayscale, in seq
     * order. Empty when harvest v2 has not run yet — identification
     * then reports every row's title as unmatched.
     */
    fun loadRowTitles(): Map<Int, GrayImage> {
        val out = java.util.TreeMap<Int, GrayImage>()
        val files = rowTitlesDir.listFiles()
        if (files == null) {
            log("rowtitle templates: ${rowTitlesDir.absolutePath} does not exist — run harvest (v2) first")
            return out
        }
        val nameRx = Regex("""rt_(\d+)\.png""")
        for (f in files) {
            val m = nameRx.matchEntire(f.name) ?: continue
            val seq = m.groupValues[1].toIntOrNull() ?: continue
            val gray = grayFromFile(f)
            if (gray != null) out[seq] = gray
            else log("rowtitle template ${f.name}: failed to decode — skipped")
        }
        log("rowtitle templates loaded: ${out.size} from ${rowTitlesDir.absolutePath}")
        return out
    }

    /** Raw text of the bundled quest catalog asset; null when unreadable. */
    fun questCatalogText(): String? {
        return try {
            assets.open("antauto/quests_vn.json").bufferedReader().use { it.readText() }
        } catch (error: Throwable) {
            log("quest catalog asset antauto/quests_vn.json unreadable: ${error.message}")
            null
        }
    }

    private fun grayFromFile(file: File): GrayImage? {
        val bmp = try {
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (error: Throwable) {
            null
        } ?: return null
        val gray = AutoVision.toGray(bmp)
        bmp.recycle()
        return gray
    }
}
