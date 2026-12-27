package io.github.oloko64.morsa.engine

const val KIB = 1024L
const val MIB = 1024L * KIB

sealed interface CreateOptions

sealed interface SevenZipMethod {
    data class Lzma2(val dictionaryBytes: Long = 16 * MIB, val wordSize: Int? = null) : SevenZipMethod
    data class Lzma(val dictionaryBytes: Long = 16 * MIB, val wordSize: Int? = null) : SevenZipMethod
    data class Ppmd(val memoryBytes: Long = 16 * MIB, val order: Int = 6) : SevenZipMethod
    data object Bzip2 : SevenZipMethod
    data class Deflate(val wordSize: Int? = null) : SevenZipMethod
    data object Store : SevenZipMethod
}

sealed interface SolidMode {
    data object Off : SolidMode
    data object On : SolidMode
    data class Blocks(val bytes: Long) : SolidMode
}

data class SevenZipOptions(
    val method: SevenZipMethod = SevenZipMethod.Lzma2(),
    val level: Int = 5,
    val solid: SolidMode = SolidMode.On,
    val threads: Int? = null,
    val encryptHeaders: Boolean = true,
) : CreateOptions

sealed interface ZipMethod {
    data class Deflate(val wordSize: Int? = null) : ZipMethod
    data class Deflate64(val wordSize: Int? = null) : ZipMethod
    data object Bzip2 : ZipMethod
    data class Lzma(val dictionaryBytes: Long = 16 * MIB, val wordSize: Int? = null) : ZipMethod
    data class Ppmd(val memoryBytes: Long = 16 * MIB, val order: Int = 8) : ZipMethod
    data object Store : ZipMethod
}

enum class ZipEncryption { AES_256, AES_192, AES_128, ZIP_CRYPTO }

data class ZipOptions(
    val method: ZipMethod = ZipMethod.Deflate(),
    val level: Int = 5,
    val threads: Int? = null,
    val encryption: ZipEncryption = ZipEncryption.AES_256,
) : CreateOptions

/** Without a number of threads, one is used. */
sealed interface StreamCompression {
    data object None : StreamCompression
    data class Gzip(val level: Int = 6) : StreamCompression
    data class Bzip2(val level: Int = 9) : StreamCompression
    data class Xz(val level: Int = 6, val threads: Int? = null) : StreamCompression

    /** [longDistanceWindowLog] enables long-distance matching. Values above 27 need extra flags to extract. */
    data class Zstd(val level: Int = 3, val longDistanceWindowLog: Int? = null, val threads: Int? = null) : StreamCompression
    data class Lz4(
        val level: Int = 1,
        val blockSize: Lz4BlockSize = Lz4BlockSize.MIB_4,
        val streamChecksum: Boolean = true,
        val blockChecksum: Boolean = false,
    ) : StreamCompression
}

enum class Lz4BlockSize(internal val code: Int) { KIB_64(4), KIB_256(5), MIB_1(6), MIB_4(7) }

data class TarOptions(val compression: StreamCompression = StreamCompression.None) : CreateOptions

/** Compresses exactly one file without a container, such as .gz or .zst. */
data class SingleFileOptions(val compression: StreamCompression) : CreateOptions
