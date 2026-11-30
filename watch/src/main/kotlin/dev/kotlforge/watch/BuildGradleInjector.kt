package dev.kotlforge.watch

import java.io.File
import java.security.MessageDigest

/**
 * Temporarily injects a JVMTI SwapAgent into the target project's app/build.gradle.kts
 * so the built APK can receive hot-swap bytecode via a localhost socket.
 *
 * When the project uses FAIL_ON_PROJECT_REPOS in settings.gradle.kts, mavenLocal()
 * is injected there instead of in app/build.gradle.kts.
 *
 * All modified files are backed up to ~/.kotlforge/backup/<project-hash>/
 * and always restored on exit — even on crash.
 */
class BuildGradleInjector(private val projectDir: File) {

    private val appBuildGradle  = File(projectDir, "app/build.gradle.kts")
    private val settingsGradle  = File(projectDir, "settings.gradle.kts")
    private val backupDir       = File(System.getProperty("user.home"), ".kotlforge/backup/${projectHash()}")
    private val backupFile      = File(backupDir, "app-build.gradle.kts.bak")
    private val settingsBackup  = File(backupDir, "settings.gradle.kts.bak")

    companion object {
        const val INJECTION_MARKER         = "// kotlforge-lightning-injected"
        private const val SETTINGS_MARKER  = "// kotlforge-mavenlocal-injected"

        private val APP_INJECTION_BLOCK = """

$INJECTION_MARKER
dependencies {
    debugImplementation("dev.kotlforge:swap-agent:0.1.0")
}
android {
    buildFeatures { buildConfig = true }
    defaultConfig {
        buildConfigField("int", "KOTLFORGE_SWAP_PORT", "7777")
    }
}
"""

        private val APP_INJECTION_BLOCK_WITH_REPO = """

$INJECTION_MARKER
repositories {
    mavenLocal()
}
dependencies {
    debugImplementation("dev.kotlforge:swap-agent:0.1.0")
}
android {
    buildFeatures { buildConfig = true }
    defaultConfig {
        buildConfigField("int", "KOTLFORGE_SWAP_PORT", "7777")
    }
}
"""
    }

    fun inject(): Boolean {
        restoreIfBackupExists()

        if (!appBuildGradle.exists()) {
            println("[lightning] app/build.gradle.kts not found — lightning mode requires a standard app module layout")
            return false
        }

        backupDir.mkdirs()

        // Always try to inject mavenLocal() into settings.gradle.kts first (works for both
        // FAIL_ON_PROJECT_REPOS and PREFER_PROJECT modes). Falls back to app-level repo block
        // only when settings.gradle.kts doesn't exist or has no dependencyResolutionManagement block.
        val settingsInjected = injectMavenLocalIntoSettings()

        val original = appBuildGradle.readText()
        if (!original.contains(INJECTION_MARKER)) {
            backupFile.writeText(original)
            val block = if (settingsInjected) APP_INJECTION_BLOCK else APP_INJECTION_BLOCK_WITH_REPO
            appBuildGradle.appendText(block)
            println("[lightning] SwapAgent injected into app/build.gradle.kts (backup at ${backupFile.absolutePath})")
        } else {
            println("[lightning] SwapAgent already injected")
        }

        return true
    }

    private fun injectMavenLocalIntoSettings(): Boolean {
        if (!settingsGradle.exists()) return false
        val original = settingsGradle.readText()
        if (original.contains(SETTINGS_MARKER)) return true

        val dmIdx = original.indexOf("dependencyResolutionManagement")
        if (dmIdx == -1) return false

        val repoIdx = original.indexOf("repositories {", dmIdx)
        if (repoIdx == -1) {
            println("[lightning] WARNING: Could not locate dependencyResolutionManagement.repositories in settings.gradle.kts — mavenLocal() not added")
            return false
        }

        val insertPos = repoIdx + "repositories {".length
        val patched = original.substring(0, insertPos) +
            "\n    mavenLocal() $SETTINGS_MARKER" +
            original.substring(insertPos)

        settingsBackup.writeText(original)
        settingsGradle.writeText(patched)
        println("[lightning] mavenLocal() injected into settings.gradle.kts (backup at ${settingsBackup.absolutePath})")
        return true
    }

    fun restore() {
        if (backupFile.exists()) {
            appBuildGradle.writeText(backupFile.readText())
            backupFile.delete()
            println("[lightning] app/build.gradle.kts restored from backup")
        }
        if (settingsBackup.exists()) {
            settingsGradle.writeText(settingsBackup.readText())
            settingsBackup.delete()
            println("[lightning] settings.gradle.kts restored from backup")
        }
        backupDir.delete()
    }

    fun restoreIfBackupExists() {
        if (backupFile.exists() || settingsBackup.exists()) {
            println("[lightning] Found leftover backup from previous session — restoring files")
            restore()
        }
    }

    private fun projectHash(): String {
        val bytes = MessageDigest.getInstance("MD5").digest(projectDir.absolutePath.toByteArray())
        return bytes.take(6).joinToString("") { "%02x".format(it) }
    }
}
