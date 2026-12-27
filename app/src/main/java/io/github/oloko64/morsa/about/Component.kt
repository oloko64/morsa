package io.github.oloko64.morsa.about

/** Software included in the app. The texts are files in the `licenses` assets, shown in order. */
internal class Component(
    val name: String,
    val license: String,
    val source: String,
    vararg val texts: String,
    val copyright: String? = null,
)

private const val APACHE = "Apache License 2.0"
private const val APACHE_TEXT = "apache-2.0.txt"

internal const val MORSA_SOURCE = "https://github.com/oloko64/morsa"
internal const val PRIVACY_POLICY = "$MORSA_SOURCE/blob/main/PRIVACY.md"

internal val morsaLicense = Component("Morsa", "MIT License", MORSA_SOURCE, "morsa.txt")

internal val sevenZip = Component(
    "7-Zip 26.06",
    "GNU LGPL 2.1 or later, unRAR restriction, BSD",
    "https://github.com/ip7z/7zip/tree/d3296e39e1f1f92c7b41c0c3848e65640428d42d",
    "7zip.txt",
    "unrar.txt",
    "lgpl-2.1.txt",
)

internal val thirdParty = listOf(
    sevenZip,
    Component(
        "libarchive-android 1.1.7",
        APACHE,
        "https://github.com/zhanghai/libarchive-android/tree/v1.1.7",
        APACHE_TEXT,
        copyright = "Copyright 2023 Google LLC",
    ),
    Component(
        "libarchive 3.8.8",
        "BSD",
        "https://github.com/libarchive/libarchive/tree/7219b0134d771dc4b51bf86b4d01761b87398b1b",
        "libarchive.txt",
    ),
    Component(
        "bzip2 1.0.8",
        "bzip2 license",
        "https://gitlab.com/bzip2/bzip2/-/tree/6a8690fc8d26c815e798c588f796eabe9d684cf0",
        "bzip2.txt",
    ),
    Component(
        "liblzma (XZ Utils) 5.8.4",
        "BSD Zero Clause License",
        "https://github.com/tukaani-project/xz/tree/d3e650e63c110e830fd5391e7f8b45df0b91d3da",
        "xz.txt",
    ),
    Component(
        "LZ4 1.10.0",
        "BSD 2-Clause License",
        "https://github.com/lz4/lz4/tree/ebb370ca83af193212df4dcbadcc5d87bc0de2f0/lib",
        "lz4.txt",
    ),
    Component(
        "Zstandard 1.5.7",
        "BSD 3-Clause License",
        "https://github.com/facebook/zstd/tree/f8745da6ff1ad1e7bab384bd1f9d742439278e99",
        "zstd.txt",
    ),
    Component(
        "Mbed TLS 3.6.7",
        APACHE,
        "https://github.com/Mbed-TLS/mbedtls/tree/068ff080b369adfac81509f9b57b2afabaf82dc5",
        APACHE_TEXT,
        copyright = "Copyright The Mbed TLS Contributors",
    ),
    Component("zlib", "zlib License", "https://android.googlesource.com/platform/external/zlib/", "zlib.txt"),
    Component(
        "LLVM libc++ and compiler-rt",
        "Apache License 2.0 with LLVM exceptions",
        "https://android.googlesource.com/toolchain/llvm-project/",
        "llvm.txt",
    ),
    Component(
        "AndroidX and Jetpack Compose",
        APACHE,
        "https://github.com/androidx/androidx",
        APACHE_TEXT,
        copyright = "Copyright The Android Open Source Project",
    ),
    Component(
        "Protocol Buffers (in Jetpack DataStore)",
        "BSD 3-Clause License",
        "https://github.com/protocolbuffers/protobuf",
        "protobuf.txt",
    ),
    Component(
        "Kotlin standard library",
        "Apache License 2.0, Boost, BSD",
        "https://github.com/JetBrains/kotlin",
        "kotlin.txt",
        APACHE_TEXT,
    ),
    Component(
        "kotlinx.coroutines, kotlinx.serialization and kotlinx.atomicfu",
        APACHE,
        "https://github.com/Kotlin",
        "kotlinx.txt",
        APACHE_TEXT,
    ),
    Component(
        "Okio",
        APACHE,
        "https://github.com/square/okio",
        APACHE_TEXT,
        copyright = "Copyright 2013 Square, Inc.",
    ),
    Component(
        "Guava ListenableFuture",
        APACHE,
        "https://github.com/google/guava",
        APACHE_TEXT,
        copyright = "Copyright (C) 2007 The Guava Authors",
    ),
    Component(
        "JSpecify",
        APACHE,
        "https://github.com/jspecify/jspecify",
        APACHE_TEXT,
        copyright = "Copyright 2018-2020 The JSpecify Authors",
    ),
    Component(
        "JetBrains Java annotations",
        APACHE,
        "https://github.com/JetBrains/java-annotations",
        APACHE_TEXT,
        copyright = "Copyright 2000-2016 JetBrains s.r.o.",
    ),
)

private val blankLines = Regex("\\n\\s*\\n")
private val startsLine = Regex("([^\\w\\s\"'(`<\\[]|\\(?\\w{1,3}[.)] |Copyright |All rights ).*")

/** License files break lines at about 75 characters, which is wider than a phone. Joins those lines and changes only spaces. */
internal fun paragraphs(text: String): List<String> = text.split(blankLines).filter { it.isNotBlank() }.map { paragraph ->
    val lines = paragraph.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val width = lines.maxOf { it.length }
    buildString {
        lines.forEachIndexed { i, line ->
            if (i > 0) {
                val wasFull = lines[i - 1].length + 1 + line.substringBefore(' ').length > width
                append(if (wasFull && !startsLine.matches(line)) ' ' else '\n')
            }
            append(line)
        }
    }
}
