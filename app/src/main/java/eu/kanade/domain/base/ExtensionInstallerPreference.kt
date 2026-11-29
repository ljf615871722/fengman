package eu.kanade.domain.base

import android.content.Context
import eu.kanade.domain.base.BasePreferences.ExtensionInstaller
import eu.kanade.tachiyomi.util.system.hasMiuiPackageInstaller
import eu.kanade.tachiyomi.util.system.isShizukuInstalled
import kotlinx.coroutines.CoroutineScope
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.getEnum

class ExtensionInstallerPreference(
    private val context: Context,
    preferenceStore: PreferenceStore,
) : Preference<ExtensionInstaller> {

    private val basePref = preferenceStore.getEnum(key(), defaultValue())

    // Fork (personal use): one-time migration for existing installs. Upstream shipped
    // PACKAGEINSTALLER (or LEGACY on MIUI) as the default, which pops a system dialog.
    // Those values are almost certainly the untouched default rather than a deliberate
    // choice, so move them to PRIVATE once. A user who actively picked SHIZUKU or
    // PRIVATE is left alone. The marker guarantees this runs only a single time, so a
    // user who later switches back to PACKAGEINSTALLER is not overridden again.
    private val migratedToPrivate = preferenceStore.getBoolean("extension_installer_private_migration", false)

    override fun key() = "extension_installer"

    val entries get() = ExtensionInstaller.entries.run {
        if (context.hasMiuiPackageInstaller) {
            filter { it != ExtensionInstaller.PACKAGEINSTALLER }
        } else {
            toList()
        }
    }

    // Fork (personal use): default to PRIVATE so extension updates install entirely
    // inside the app with no system installer dialog. Upstream defaulted to
    // PACKAGEINSTALLER (which still pops the system confirmation on non-privileged
    // apps) and fell back to LEGACY on MIUI. PRIVATE bypasses the system package
    // manager altogether, so it works the same on MIUI and every other OEM.
    // SHIZUKU / PACKAGEINSTALLER / LEGACY remain selectable in Settings.
    override fun defaultValue() = ExtensionInstaller.PRIVATE

    private fun check(value: ExtensionInstaller): ExtensionInstaller {
        when (value) {
            ExtensionInstaller.PACKAGEINSTALLER -> {
                if (context.hasMiuiPackageInstaller) return ExtensionInstaller.LEGACY
            }
            ExtensionInstaller.SHIZUKU -> {
                if (!context.isShizukuInstalled) return defaultValue()
            }
            else -> {}
        }
        return value
    }

    override fun get(): ExtensionInstaller {
        if (!migratedToPrivate.get()) {
            val stored = basePref.get()
            // Only move the two installer values that were ever shipped as a default.
            // SHIZUKU / PRIVATE are deliberate user choices and are preserved.
            if (stored == ExtensionInstaller.PACKAGEINSTALLER ||
                stored == ExtensionInstaller.LEGACY
            ) {
                basePref.set(ExtensionInstaller.PRIVATE)
            }
            migratedToPrivate.set(true)
        }
        val value = basePref.get()
        val checkedValue = check(value)
        if (value != checkedValue) {
            basePref.set(checkedValue)
        }
        return checkedValue
    }

    override fun set(value: ExtensionInstaller) {
        basePref.set(check(value))
    }

    override fun isSet() = basePref.isSet()

    override fun delete() = basePref.delete()

    override fun changes() = basePref.changes()

    override fun stateIn(scope: CoroutineScope) = basePref.stateIn(scope)
}
