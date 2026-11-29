package dev.kotlforge.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.option
import dev.kotlforge.core.BuildRequest
import dev.kotlforge.deploy.DeviceDeployer
import dev.kotlforge.engine.GradleRunner

class DeployCommand : CliktCommand(
    name = "deploy",
    help = "Build and deploy an APK to a connected Android device over WiFi"
) {
    private val projectPath by option("--project", "-p", help = "Path to the Android project").default(".")
    private val variant by option("--variant", "-v", help = "Build variant (debug/release)").default("debug")
    private val deviceSerial by option("--device", "-d", help = "Target device serial (auto-selected if only one connected)")
    private val pairAddress by option("--pair", help = "Pair with a device: --pair <ip:port> --code <pairing-code>")
    private val pairingCode by option("--code", help = "Pairing code for WiFi pairing")
    private val connectAddress by option("--connect", help = "Connect to a paired device: --connect <ip:port>")
    private val listDevices by option("--devices", help = "List saved devices").flag()

    override fun run() {
        val deployer = DeviceDeployer()

        // List saved devices
        if (listDevices) {
            val saved = deployer.listSavedDevices()
            if (saved.isEmpty()) {
                echo("No saved devices. Connect one with: kotlforge deploy --connect <ip:port>")
            } else {
                echo("Saved devices (most recent first):")
                saved.forEachIndexed { i, d ->
                    val label = if (d.label != null) "  ${d.label}" else ""
                    echo("  ${i + 1}. ${d.ipPort}$label")
                }
            }
            return
        }

        // Handle WiFi pairing
        if (pairAddress != null) {
            val code = pairingCode ?: run { echo("Error: --code is required with --pair"); return }
            echo("Pairing with $pairAddress...")
            val result = deployer.pair(pairAddress!!, code)
            echo(result.message)
            if (!result.success) throw ProgramResult(ExitCode.ENV_FAILED)
            return
        }

        // Handle WiFi connect — saves device automatically on success
        if (connectAddress != null) {
            echo("Connecting to $connectAddress...")
            val result = deployer.connect(connectAddress!!)
            echo(result.message)
            if (!result.success) throw ProgramResult(ExitCode.ENV_FAILED)
            return
        }

        // Build then deploy
        echo("Building $variant variant at: $projectPath")
        val buildResult = GradleRunner().build(BuildRequest(projectDir = projectPath, variant = variant))
        if (!buildResult.success) {
            val error = buildResult.diagnostics.firstOrNull()
            echo("Build failed (exit ${buildResult.exitCode}): ${error?.message ?: "unknown error"}")
            throw ProgramResult(ExitCode.BUILD_FAILED)
        }

        val apk = buildResult.artifacts.firstOrNull()
        if (apk == null) {
            echo("Build succeeded but no APK found")
            throw ProgramResult(ExitCode.BUILD_FAILED)
        }

        echo("Installing ${apk.path}...")
        val deployResult = deployer.deploy(apk.path, deviceSerial)
        echo(deployResult.message)
        if (!deployResult.success) throw ProgramResult(ExitCode.BUILD_FAILED)
    }
}
