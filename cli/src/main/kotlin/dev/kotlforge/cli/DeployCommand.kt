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
    private val pairAddress by option("--pair", help = "Pair with a device (omit value to be prompted)")
    private val pairingCode by option("--code", help = "Pairing code (prompted if not provided with --pair)")
    private val connectAddress by option("--connect", help = "Connect to a paired device (omit value to be prompted)")
    private val listDevices by option("--devices", help = "List saved devices").flag()
    private val interactive by option("--setup", help = "Interactive setup: pair and connect step by step").flag()

    override fun run() {
        val deployer = DeviceDeployer()

        // List saved devices
        if (listDevices) {
            val saved = deployer.listSavedDevices()
            if (saved.isEmpty()) {
                echo("No saved devices. Run: kotlforge deploy --setup")
            } else {
                echo("Saved devices (most recent first):")
                saved.forEachIndexed { i, d ->
                    val label = if (d.label != null) "  ${d.label}" else ""
                    echo("  ${i + 1}. ${d.ipPort}$label")
                }
            }
            return
        }

        // Interactive setup: walks through pair → connect step by step
        if (interactive || pairAddress != null) {
            runInteractivePair(deployer)
            return
        }

        // Connect only — prompt if address not given
        if (connectAddress != null) {
            val address = connectAddress!!
            echo("Connecting to $address...")
            val result = deployer.connect(address)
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

    private fun runInteractivePair(deployer: DeviceDeployer) {
        echo("")
        echo("WiFi Device Setup")
        echo("─────────────────────────────────────────────────")
        echo("Step 1: On your Android device, go to:")
        echo("        Settings → Developer Options → Wireless debugging")
        echo("        Tap 'Pair device with pairing code'")
        echo("")

        val address = pairAddress
            ?: currentContext.terminal.prompt("Pairing address (ip:port shown on device)")
            ?: return

        val code = pairingCode
            ?: currentContext.terminal.prompt("Pairing code (6-digit code shown on device)")
            ?: return

        echo("")
        echo("Pairing with $address...")
        val pairResult = deployer.pair(address, code)
        echo(pairResult.message)
        if (!pairResult.success) {
            throw ProgramResult(ExitCode.ENV_FAILED)
        }

        echo("")
        echo("Step 2: Back on the Wireless debugging screen,")
        echo("        note the IP address and port at the top (different from pairing port).")
        echo("")

        val connectAddr = currentContext.terminal.prompt("Connection address (ip:port shown at top of Wireless debugging screen)")
            ?: return

        echo("")
        echo("Connecting to $connectAddr...")
        val connectResult = deployer.connect(connectAddr)
        echo(connectResult.message)
        if (!connectResult.success) {
            throw ProgramResult(ExitCode.ENV_FAILED)
        }

        echo("")
        echo("Device saved. Future sessions will reconnect automatically.")
        echo("Run: kotlforge watch --project <path> --auto-deploy")
    }
}
