package io.github.oloko64.morsa.engine

/**
 * [order] holds indices into the resolved list. [missing] names the absent parts that can be deduced: gaps, a
 * missing first part and the final .zip of a .z01 set. [archiveName] has no part suffix, such as photos.7z.
 */
data class VolumeSet(val archiveName: String, val order: List<Int>, val missing: List<String>)

internal enum class VolumeStyle { WHOLE, RAW, RAR, OLD_RAR, SPANNED_ZIP }

object VolumeNames {
    private const val MIN_DIGITS = 3
    private const val OLD_RAR_LETTERS = 100
    private val RAW = Regex("""(.+)\.([0-9]{3,5})""")
    private val RAR = Regex("""(.+)(\.part)([0-9]{1,5})(\.rar)""", RegexOption.IGNORE_CASE)
    private val OLD_RAR = Regex("""(.+)\.([rs])([0-9]{2})""", RegexOption.IGNORE_CASE)
    private val SPANNED_ZIP = Regex("""(.+)\.(z)([0-9]{2,5})""", RegexOption.IGNORE_CASE)

    /** [number] counts from 0. The final .zip of a spanned set has no number of its own. */
    private class Part(val style: VolumeStyle, val archiveName: String, val number: Int, val nameOf: (Int) -> String)

    /** True for any part of a split archive that shows it in its name: name.7z.001, name.part1.rar, name.r00, name.z01. */
    fun isVolume(name: String): Boolean = parse(name) != null

    /** Name of part [index], counted from 0: photos.7z.001, or photos.7z.1000 after 999 parts. */
    fun nameOf(archiveName: String, index: Int): String = "$archiveName.${pad(index + 1, MIN_DIGITS)}"

    /**
     * Puts the parts in order. The .rar of a .r00 set and the .zip of a .z01 set count as parts.
     *
     * Throws [IllegalArgumentException] when the names do not belong to a single archive.
     */
    fun resolve(names: List<String>): VolumeSet {
        require(names.isNotEmpty()) { "No parts" }
        val parts = names.map(::parse)
        val sample = parts.filterNotNull().minByOrNull { it.nameOf(it.number).length }
        if (sample == null) {
            require(names.size == 1) { "Not parts of the same archive: $names" }
            return VolumeSet(names.single(), listOf(0), emptyList())
        }
        val count = parts.maxOf { (it?.number ?: 0) + 1 }
        val hasUnnumberedPart = sample.style == VolumeStyle.OLD_RAR || sample.style == VolumeStyle.SPANNED_ZIP
        val numbers = parts.mapIndexed { i, part ->
            val belongs = if (part != null) part.style == sample.style else hasUnnumberedPart
            require(belongs && (part?.archiveName ?: names[i]).equals(sample.archiveName, ignoreCase = true)) {
                "Not parts of the same archive: $names"
            }
            part?.number ?: if (sample.style == VolumeStyle.SPANNED_ZIP) count else 0
        }
        require(numbers.distinct().size == numbers.size) { "The same part appears twice: $names" }
        val expected = if (sample.style == VolumeStyle.SPANNED_ZIP) 0..count else 0 until count
        return VolumeSet(
            archiveName = sample.archiveName,
            order = names.indices.sortedBy { numbers[it] },
            missing = (expected - numbers.toSet()).map { if (it == count) sample.archiveName else sample.nameOf(it) },
        )
    }

    internal fun styleOf(names: List<String>): VolumeStyle = names.firstNotNullOfOrNull(::parse)?.style ?: VolumeStyle.WHOLE

    private fun parse(name: String): Part? {
        RAW.matchEntire(name)?.let { match ->
            val (base, digits) = match.destructured
            return part(VolumeStyle.RAW, base, digits.toInt() - 1) { "$base.${pad(it + 1, digits.length)}" }
        }
        RAR.matchEntire(name)?.let { match ->
            val (base, label, digits, extension) = match.destructured
            return part(VolumeStyle.RAR, base + extension, digits.toInt() - 1) {
                base + label + pad(it + 1, digits.length) + extension
            }
        }
        OLD_RAR.matchEntire(name)?.let { match ->
            val (base, letter, digits) = match.destructured
            val upper = letter[0].isUpperCase()
            val archiveName = base + if (upper) ".RAR" else ".rar"
            val number = 1 + (letter[0].lowercaseChar() - 'r') * OLD_RAR_LETTERS + digits.toInt()
            return part(VolumeStyle.OLD_RAR, archiveName, number) {
                val start = if (upper) 'R' else 'r'
                if (it == 0) archiveName else "$base.${start + (it - 1) / OLD_RAR_LETTERS}${pad((it - 1) % OLD_RAR_LETTERS, 2)}"
            }
        }
        SPANNED_ZIP.matchEntire(name)?.let { match ->
            val (base, letter, digits) = match.destructured
            val archiveName = base + if (letter == "Z") ".ZIP" else ".zip"
            return part(VolumeStyle.SPANNED_ZIP, archiveName, digits.toInt() - 1) { "$base.$letter${pad(it + 1, 2)}" }
        }
        return null
    }

    private fun part(style: VolumeStyle, archiveName: String, number: Int, nameOf: (Int) -> String) =
        if (number < 0) null else Part(style, archiveName, number, nameOf)

    private fun pad(number: Int, digits: Int) = number.toString().padStart(digits, '0')
}
