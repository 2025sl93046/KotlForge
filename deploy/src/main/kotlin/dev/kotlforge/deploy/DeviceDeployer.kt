package dev.kotlforge.deploy

import dev.kotlforge.core.DeviceStore
import dev.kotlforge.core.SavedDevice
import dev.kotlforge.engine.ProcessRunner
import dev.kotlforge.engine.DefaultProcessRunner
import java.io.File

data class DeployResult(
    val success: Boolean,
    val deviceSerial: String? = null,
    val message: String
)

class DeviceDeployer(
    private val processRunner: ProcessRunner = DefaultProcessRunner()
) {

    fun deploy(apkPath: String, deviceSerial: String? = null, installMode: InstallMode = InstallMode.STANDARD): DeployResult {
        val adb = AdbLocator.locate()
            ?: return DeployResult(
                success = false,
                message = "ADB not found. Install Android SDK and set ANDROID_HOME, or add adb to PATH."
            )

        val detector = DeviceDetector(adb, processRunner)
        var devices = detector.listDevices().filter { it.isOnline }

        // No device online — try reconnecting to the last saved device automatically
        if (devices.isEmpty()) {
            val saved = DeviceStore.latest()
            if (saved != null) {
                println("[deploy] No device online — auto-reconnecting to ${saved.ipPort}...")
                val reconnect = WifiConnector(adb, processRunner).connect(saved.ipPort)
                if (reconnect.isSuccess) {
                    devices = detector.listDevices().filter { it.isOnline }
                } else {
                    DeviceStore.removeDevice(saved.ipPort)
                    return DeployResult(
                        success = false,
                        message = "Auto-reconnect to ${saved.ipPort} failed. Run: kotlforge deploy --connect <ip:port>"
                    )
                }
            }
        }

        if (devices.isEmpty()) {
            return DeployResult(
                success = false,
                message = "No devices connected. Connect a device via USB or pair over WiFi with: kotlforge deploy --pair <ip:port> --code <code>"
            )
        }

        val target = when {
            deviceSerial != null -> {
                devices.find { it.serial == deviceSerial }
                    ?: return DeployResult(success = false, message = "Device '$deviceSerial' not found. Connected: ${devices.map { it.serial }}")
            }
            devices.size == 1 -> devices.first()
            else -> return DeployResult(
                success = false,
                message = "Multiple devices connected. Specify one with --device: ${devices.map { it.serial }}"
            )
        }

        val installer = ApkInstaller(adb, processRunner)
        return installer.install(apkPath, target.serial, installMode).fold(
            onSuccess = { DeployResult(success = true, deviceSerial = target.serial, message = "Installed on ${target.serial}") },
            onFailure = { DeployResult(success = false, deviceSerial = target.serial, message = it.message ?: "Unknown error") }
        )
    }

    fun pair(ipPort: String, pairingCode: String): DeployResult {
        val adb = AdbLocator.locate()
            ?: return DeployResult(success = false, message = "ADB not found. Set ANDROID_HOME or add adb to PATH.")

        return WifiPairing(adb, processRunner).pair(ipPort, pairingCode).fold(
            onSuccess = { DeployResult(success = true, message = "Paired with $ipPort") },
            onFailure = { DeployResult(success = false, message = it.message ?: "Pairing failed") }
        )
    }

    fun connect(ipPort: String): DeployResult {
        val adb = AdbLocator.locate()
            ?: return DeployResult(success = false, message = "ADB not found. Set ANDROID_HOME or add adb to PATH.")

        return WifiConnector(adb, processRunner).connect(ipPort).fold(
            onSuccess = {
                DeviceStore.addDevice(ipPort)
                DeployResult(success = true, message = "Connected to $ipPort (saved for auto-reconnect)")
            },
            onFailure = { DeployResult(success = false, message = it.message ?: "Connection failed") }
        )
    }

    fun forwardPort(hostPort: Int, devicePort: Int, deviceSerial: String?): Boolean {
        val adb = AdbLocator.locate() ?: return false
        return AdbForwarder(adb, processRunner).forward(hostPort, devicePort, deviceSerial)
    }

    fun restartActivity(packageName: String, activityName: String, deviceSerial: String?): Boolean {
        val adb = AdbLocator.locate() ?: return false
        val cmd = buildList {
            add(adb.absolutePath)
            if (deviceSerial != null) { add("-s"); add(deviceSerial) }
            add("shell"); add("am"); add("start")
            add("-n"); add("$packageName/$activityName")
            add("--activity-clear-top")
        }
        val result = processRunner.run(command = cmd, workingDir = adb.parentFile)
        return result.exitCode == 0
    }

    fun listSavedDevices(): List<SavedDevice> = DeviceStore.load()
}
