package io.github.oloko64.morsa

import android.app.LocaleManager
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import io.github.oloko64.morsa.about.PRIVACY_POLICY
import io.github.oloko64.morsa.about.morsaLicense
import io.github.oloko64.morsa.about.paragraphs
import io.github.oloko64.morsa.about.sevenZip
import io.github.oloko64.morsa.about.thirdParty
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.Locale

class AboutFlowTest : FlowTest() {
    private fun license(name: String) =
        paragraphs(context.assets.open("licenses/$name").bufferedReader().use { it.readText() })

    @Test
    fun listsEveryComponentAndShowsItsLicense() {
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        find(R.string.settings).click()
        scrollTo(R.string.about).click()
        find(context.getString(R.string.about_version, version))
        findContaining(PRIVACY_POLICY)
        find(morsaLicense.name)
        find(morsaLicense.license)
        thirdParty.forEach { scrollTo(it.name) }

        scrollTo(sevenZip.name).click()
        find(R.string.about_seven_zip)
        findContaining(sevenZip.source)
        sevenZip.texts.forEach { scrollTo(license(it).first()) }

        device.pressBack()
        find(sevenZip.name)
        device.pressBack()
        find(R.string.settings)
        device.pressBack()
        find(R.string.home_extract)
    }

    @Test
    fun speaksPortuguese() {
        assumeTrue("Needs a language setting for each app", Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
        val locales = context.getSystemService(LocaleManager::class.java)
        val before = locales.applicationLocales
        val portuguese = context.createConfigurationContext(
            Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag("pt")) },
        )
        try {
            locales.applicationLocales = LocaleList.forLanguageTags("pt")
            find(portuguese.getString(R.string.settings)).click()
            scrollTo("Sobre").click()
            find(portuguese.getString(R.string.about_description))
            scrollTo("Software de terceiros")
            scrollTo(sevenZip.name).click()
            find(portuguese.getString(R.string.about_seven_zip))
            scrollTo(license("lgpl-2.1.txt").first())
        } finally {
            locales.applicationLocales = before
        }
    }
}
