package io.github.oloko64.morsa

import android.app.Application
import io.github.oloko64.morsa.extract.ExtractController

class MorsaApplication : Application() {
    internal val extractor by lazy { ExtractController(this) }
}
