package io.github.oloko64.morsa.compress

import io.github.oloko64.morsa.engine.CreateOptions
import io.github.oloko64.morsa.engine.KIB
import io.github.oloko64.morsa.engine.Lz4BlockSize
import io.github.oloko64.morsa.engine.MIB
import io.github.oloko64.morsa.engine.SevenZipMethod
import io.github.oloko64.morsa.engine.SevenZipOptions
import io.github.oloko64.morsa.engine.SingleFileOptions
import io.github.oloko64.morsa.engine.SolidMode
import io.github.oloko64.morsa.engine.StreamCompression
import io.github.oloko64.morsa.engine.TarOptions
import io.github.oloko64.morsa.engine.ZipEncryption
import io.github.oloko64.morsa.engine.ZipMethod
import io.github.oloko64.morsa.engine.ZipOptions

internal enum class ArchiveFormat(val extension: String, val initial: CreateOptions) {
    SEVEN_ZIP("7z", SevenZipOptions()),
    ZIP("zip", ZipOptions()),
    TAR("tar", TarOptions()),
    TAR_GZ("tar.gz", TarOptions(StreamCompression.Gzip())),
    TAR_XZ("tar.xz", TarOptions(StreamCompression.Xz())),
    TAR_ZST("tar.zst", TarOptions(StreamCompression.Zstd())),
    TAR_BZ2("tar.bz2", TarOptions(StreamCompression.Bzip2())),
    TAR_LZ4("tar.lz4", TarOptions(StreamCompression.Lz4())),
    GZ("gz", SingleFileOptions(StreamCompression.Gzip())),
    XZ("xz", SingleFileOptions(StreamCompression.Xz())),
    ZST("zst", SingleFileOptions(StreamCompression.Zstd()));

    /** Holds exactly one file and no name for it. */
    val isSingleFile get() = initial is SingleFileOptions
    val hasEncryption get() = this == SEVEN_ZIP || this == ZIP
}

/** The values offered on screen. Saved options with any other value fall back to the initial ones. */
internal object Choices {
    val dictionaries = listOf(1, 2, 4, 8, 16, 32, 64, 128, 256).map { it * MIB }
    val lzmaWords = listOf(null, 16, 32, 64, 128, 273)
    val deflateWords = listOf(null, 32, 64, 128, 258)
    val deflate64Words = listOf(null, 32, 64, 128, 257)
    val ppmdMemory = listOf(1, 4, 16, 32, 64, 128, 256).map { it * MIB }
    val sevenZipOrders = listOf(2, 4, 6, 8, 12, 16, 24, 32)
    val zipOrders = listOf(2, 4, 6, 8, 12, 16)
    val solids = listOf(SolidMode.On, SolidMode.Off) + listOf(16, 64, 256, 1024, 4096).map { SolidMode.Blocks(it * MIB) }
    val threads = listOf(1, 2, 3, 4, 6, 8, 12, 16)
    const val LONG_WINDOW_LOG = 27

    val sevenZipMethods = listOf(
        SevenZipMethod.Lzma2(), SevenZipMethod.Lzma(), SevenZipMethod.Ppmd(), SevenZipMethod.Bzip2,
        SevenZipMethod.Deflate(), SevenZipMethod.Store,
    )
    val zipMethods = listOf(
        ZipMethod.Deflate(), ZipMethod.Deflate64(), ZipMethod.Bzip2, ZipMethod.Lzma(), ZipMethod.Ppmd(), ZipMethod.Store,
    )

    fun levels(options: CreateOptions): IntRange? = when (options) {
        is SevenZipOptions -> if (options.method == SevenZipMethod.Store) null else 1..9
        is ZipOptions -> if (options.method == ZipMethod.Store) null else 1..9
        else -> when (options.stream) {
            null, StreamCompression.None -> null
            is StreamCompression.Zstd -> 1..19
            else -> 1..9
        }
    }

    fun dictionaryFor(level: Int): Long = dictionaries[
        when (level) {
            1 -> 0
            2 -> 1
            3 -> 2
            4 -> 3
            5 -> 4
            6, 7 -> 5
            else -> 6
        },
    ]
}

internal val CreateOptions.stream: StreamCompression?
    get() = when (this) {
        is TarOptions -> compression
        is SingleFileOptions -> compression
        else -> null
    }

internal fun CreateOptions.withStream(stream: StreamCompression): CreateOptions = when (this) {
    is TarOptions -> copy(compression = stream)
    is SingleFileOptions -> copy(compression = stream)
    else -> this
}

internal val CreateOptions.level: Int?
    get() = when (this) {
        is SevenZipOptions -> level
        is ZipOptions -> level
        else -> when (val stream = stream) {
            is StreamCompression.Gzip -> stream.level
            is StreamCompression.Bzip2 -> stream.level
            is StreamCompression.Xz -> stream.level
            is StreamCompression.Zstd -> stream.level
            is StreamCompression.Lz4 -> stream.level
            else -> null
        }
    }

/** Also moves the dictionary to the size that suits the level. It can still be changed afterwards. */
internal fun CreateOptions.withLevel(level: Int): CreateOptions = when (this) {
    is SevenZipOptions -> copy(level = level).withMethod(method)
    is ZipOptions -> copy(level = level).withMethod(method)
    else -> when (val stream = stream) {
        is StreamCompression.Gzip -> withStream(stream.copy(level = level))
        is StreamCompression.Bzip2 -> withStream(stream.copy(level = level))
        is StreamCompression.Xz -> withStream(stream.copy(level = level))
        is StreamCompression.Zstd -> withStream(stream.copy(level = level))
        is StreamCompression.Lz4 -> withStream(stream.copy(level = level))
        else -> this
    }
}

internal fun SevenZipOptions.withMethod(method: SevenZipMethod): SevenZipOptions = copy(
    method = when (method) {
        is SevenZipMethod.Lzma2 -> method.copy(dictionaryBytes = Choices.dictionaryFor(level))
        is SevenZipMethod.Lzma -> method.copy(dictionaryBytes = Choices.dictionaryFor(level))
        else -> method
    },
)

internal fun ZipOptions.withMethod(method: ZipMethod): ZipOptions =
    copy(method = if (method is ZipMethod.Lzma) method.copy(dictionaryBytes = Choices.dictionaryFor(level)) else method)

/** Turns options into text for storage. Unknown or invalid parts are replaced by the initial ones when reading. */
internal object OptionsCodec {
    fun encode(options: CreateOptions): String = buildMap<String, Any?> {
        put("level", options.level)
        when (options) {
            is SevenZipOptions -> {
                put("method", Choices.sevenZipMethods.indexOfFirst { it::class == options.method::class })
                when (val method = options.method) {
                    is SevenZipMethod.Lzma2 -> lzma(method.dictionaryBytes, method.wordSize)
                    is SevenZipMethod.Lzma -> lzma(method.dictionaryBytes, method.wordSize)
                    is SevenZipMethod.Ppmd -> ppmd(method.memoryBytes, method.order)
                    is SevenZipMethod.Deflate -> put("word", method.wordSize)
                    SevenZipMethod.Bzip2, SevenZipMethod.Store -> Unit
                }
                put(
                    "solid",
                    when (val solid = options.solid) {
                        SolidMode.On -> "on"
                        SolidMode.Off -> "off"
                        is SolidMode.Blocks -> solid.bytes / KIB
                    },
                )
                put("threads", options.threads)
                put("headers", options.encryptHeaders)
            }
            is ZipOptions -> {
                put("method", Choices.zipMethods.indexOfFirst { it::class == options.method::class })
                when (val method = options.method) {
                    is ZipMethod.Lzma -> lzma(method.dictionaryBytes, method.wordSize)
                    is ZipMethod.Ppmd -> ppmd(method.memoryBytes, method.order)
                    is ZipMethod.Deflate -> put("word", method.wordSize)
                    is ZipMethod.Deflate64 -> put("word", method.wordSize)
                    ZipMethod.Bzip2, ZipMethod.Store -> Unit
                }
                put("threads", options.threads)
                put("encryption", options.encryption)
            }
            is TarOptions, is SingleFileOptions -> when (val stream = options.stream) {
                is StreamCompression.Xz -> put("threads", stream.threads)
                is StreamCompression.Zstd -> {
                    put("threads", stream.threads)
                    put("long", stream.longDistanceWindowLog != null)
                }
                is StreamCompression.Lz4 -> {
                    put("block", stream.blockSize)
                    put("streamChecksum", stream.streamChecksum)
                    put("blockChecksum", stream.blockChecksum)
                }
                else -> Unit
            }
        }
    }.filterValues { it != null }.entries.joinToString(";") { "${it.key}=${it.value}" }

    private fun MutableMap<String, Any?>.lzma(dictionary: Long, word: Int?) {
        put("dictionary", dictionary / KIB)
        put("word", word)
    }

    private fun MutableMap<String, Any?>.ppmd(memory: Long, order: Int) {
        put("memory", memory / KIB)
        put("order", order)
    }

    fun decode(format: ArchiveFormat, text: String): CreateOptions {
        val values = text.split(';').mapNotNull { part ->
            part.split('=', limit = 2).takeIf { it.size == 2 }?.let { (key, value) -> key to value }
        }.toMap()
        fun int(key: String) = values[key]?.toIntOrNull()
        fun <T> pick(value: T?, choices: List<T>, initial: T) = if (value != null && value in choices) value else initial
        fun bytes(key: String, choices: List<Long>) = pick(values[key]?.toLongOrNull()?.times(KIB), choices, 16 * MIB)
        fun word(choices: List<Int?>) = int("word")?.takeIf { it in choices }
        fun flag(key: String, initial: Boolean) = values[key]?.toBooleanStrictOrNull() ?: initial
        val threads = int("threads")?.takeIf { it in Choices.threads }

        val options = when (val initial = format.initial) {
            is SevenZipOptions -> SevenZipOptions(
                method = when (Choices.sevenZipMethods.getOrNull(int("method") ?: 0) ?: initial.method) {
                    is SevenZipMethod.Lzma2 ->
                        SevenZipMethod.Lzma2(bytes("dictionary", Choices.dictionaries), word(Choices.lzmaWords))
                    is SevenZipMethod.Lzma ->
                        SevenZipMethod.Lzma(bytes("dictionary", Choices.dictionaries), word(Choices.lzmaWords))
                    is SevenZipMethod.Ppmd ->
                        SevenZipMethod.Ppmd(bytes("memory", Choices.ppmdMemory), pick(int("order"), Choices.sevenZipOrders, 6))
                    is SevenZipMethod.Deflate -> SevenZipMethod.Deflate(word(Choices.deflateWords))
                    SevenZipMethod.Bzip2 -> SevenZipMethod.Bzip2
                    SevenZipMethod.Store -> SevenZipMethod.Store
                },
                solid = when (val solid = values["solid"]) {
                    "off" -> SolidMode.Off
                    else -> pick(solid?.toLongOrNull()?.let { SolidMode.Blocks(it * KIB) }, Choices.solids, SolidMode.On)
                },
                threads = threads,
                encryptHeaders = flag("headers", initial.encryptHeaders),
            )
            is ZipOptions -> ZipOptions(
                method = when (Choices.zipMethods.getOrNull(int("method") ?: 0) ?: initial.method) {
                    is ZipMethod.Deflate -> ZipMethod.Deflate(word(Choices.deflateWords))
                    is ZipMethod.Deflate64 -> ZipMethod.Deflate64(word(Choices.deflate64Words))
                    is ZipMethod.Lzma -> ZipMethod.Lzma(bytes("dictionary", Choices.dictionaries), word(Choices.lzmaWords))
                    is ZipMethod.Ppmd ->
                        ZipMethod.Ppmd(bytes("memory", Choices.ppmdMemory), pick(int("order"), Choices.zipOrders, 8))
                    ZipMethod.Bzip2 -> ZipMethod.Bzip2
                    ZipMethod.Store -> ZipMethod.Store
                },
                threads = threads,
                // ZipCrypto is weak, so it has to be chosen again each time.
                encryption = ZipEncryption.entries.find { it.name == values["encryption"] && it != ZipEncryption.ZIP_CRYPTO }
                    ?: initial.encryption,
            )
            is TarOptions, is SingleFileOptions -> when (val stream = initial.stream) {
                is StreamCompression.Xz -> initial.withStream(stream.copy(threads = threads))
                is StreamCompression.Zstd -> initial.withStream(
                    stream.copy(
                        threads = threads,
                        longDistanceWindowLog = if (flag("long", false)) Choices.LONG_WINDOW_LOG else null,
                    ),
                )
                is StreamCompression.Lz4 -> initial.withStream(
                    stream.copy(
                        blockSize = Lz4BlockSize.entries.find { it.name == values["block"] } ?: stream.blockSize,
                        streamChecksum = flag("streamChecksum", stream.streamChecksum),
                        blockChecksum = flag("blockChecksum", stream.blockChecksum),
                    ),
                )
                else -> initial
            }
        }
        val level = int("level")?.takeIf { level -> Choices.levels(options)?.let { level in it } == true } ?: return options
        return when (options) {
            is SevenZipOptions -> options.copy(level = level)
            is ZipOptions -> options.copy(level = level)
            else -> options.withLevel(level)
        }
    }
}
