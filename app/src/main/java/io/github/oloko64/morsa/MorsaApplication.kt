package io.github.oloko64.morsa

import android.app.Application
import io.github.oloko64.morsa.compress.CompressController
import io.github.oloko64.morsa.extract.ExtractController
import io.github.oloko64.morsa.job.Job
import io.github.oloko64.morsa.settings.SettingsRepository

class MorsaApplication : Application() {
    internal val settings by lazy { SettingsRepository(this) }
    internal val extractor by lazy { ExtractController(this, settings) }
    internal val compressor by lazy { CompressController(this, settings) }
    internal val jobs: List<Job> get() = listOf(extractor, compressor)
}
