package io.github.oloko64.morsa.engine

import android.os.ParcelFileDescriptor

internal object SevenZipWriter {
    fun create(
        volumeBytes: Long,
        openVolume: (Int) -> ParcelFileDescriptor,
        items: List<SourceItem>,
        options: SevenZipOptions,
        password: String?,
        progress: ProgressListener,
    ) = create(volumeBytes, openVolume, "7z", items, sevenZipProperties(options, password != null), password, progress)

    fun create(
        volumeBytes: Long,
        openVolume: (Int) -> ParcelFileDescriptor,
        items: List<SourceItem>,
        options: ZipOptions,
        password: String?,
        progress: ProgressListener,
    ) = create(volumeBytes, openVolume, "zip", items, zipProperties(options, password != null), password, progress)

    private fun create(
        volumeBytes: Long,
        openVolume: (Int) -> ParcelFileDescriptor,
        format: String,
        items: List<SourceItem>,
        properties: Map<String, String>,
        password: String?,
        progress: ProgressListener,
    ) {
        val callback = object : SevenZipNative.CreateCallback {
            override fun openVolume(index: Int) = openVolume.invoke(index).detachFd()
            override fun openInput(index: Int) = items[index].open().detachFd()
            override fun onSourceChanged(index: Int): Unit = throw ArchiveException.SourceChanged(items[index].path)
            override fun onPacked(bytes: Long) = progress.onPacked(bytes)
            override fun onProgress(completed: Long, total: Long) = progress.onProgress(completed, total)
        }
        SevenZipNative.check(
            SevenZipNative.create(
                volumeBytes = volumeBytes,
                format = format,
                optionNames = properties.keys.toTypedArray(),
                optionValues = properties.values.toTypedArray(),
                paths = Array(items.size) { items[it].path },
                directories = BooleanArray(items.size) { items[it].isDirectory },
                sizes = LongArray(items.size) { items[it].size },
                times = LongArray(items.size) { items[it].modifiedMillis ?: -1 },
                password = password,
                callback = callback,
            )
        )
    }

    private fun sevenZipProperties(options: SevenZipOptions, encrypted: Boolean) = buildMap {
        put("x", options.level.toString())
        put(
            "0",
            when (val method = options.method) {
                is SevenZipMethod.Lzma2 -> method("LZMA2", "d" to bytes(method.dictionaryBytes), "fb" to method.wordSize)
                is SevenZipMethod.Lzma -> method("LZMA", "d" to bytes(method.dictionaryBytes), "fb" to method.wordSize)
                is SevenZipMethod.Ppmd -> method("PPMd", "mem" to bytes(method.memoryBytes), "o" to method.order)
                is SevenZipMethod.Deflate -> method("Deflate", "fb" to method.wordSize)
                SevenZipMethod.Bzip2 -> "BZip2"
                SevenZipMethod.Store -> "Copy"
            },
        )
        put(
            "s",
            when (val solid = options.solid) {
                SolidMode.Off -> "off"
                SolidMode.On -> "on"
                is SolidMode.Blocks -> bytes(solid.bytes)
            },
        )
        options.threads?.let { put("mt", it.toString()) }
        if (encrypted) put("he", if (options.encryptHeaders) "on" else "off")
    }

    private fun zipProperties(options: ZipOptions, encrypted: Boolean) = buildMap {
        put("x", options.level.toString())
        put(
            "m",
            when (val method = options.method) {
                is ZipMethod.Deflate -> method("Deflate", "fb" to method.wordSize)
                is ZipMethod.Deflate64 -> method("Deflate64", "fb" to method.wordSize)
                is ZipMethod.Lzma -> method("LZMA", "d" to bytes(method.dictionaryBytes), "fb" to method.wordSize)
                is ZipMethod.Ppmd -> method("PPMd", "mem" to bytes(method.memoryBytes), "o" to method.order)
                ZipMethod.Bzip2 -> "BZip2"
                ZipMethod.Store -> "Copy"
            },
        )
        options.threads?.let { put("mt", it.toString()) }
        if (encrypted) {
            put(
                "em",
                when (options.encryption) {
                    ZipEncryption.AES_256 -> "AES256"
                    ZipEncryption.AES_192 -> "AES192"
                    ZipEncryption.AES_128 -> "AES128"
                    ZipEncryption.ZIP_CRYPTO -> "ZipCrypto"
                },
            )
        }
    }

    private fun bytes(value: Long) = "${value}b"

    private fun method(name: String, vararg parameters: Pair<String, Any?>) =
        parameters.filter { it.second != null }.joinToString("") { ":${it.first}=${it.second}" }.let { name + it }
}
