package dev.kotlforge.deploy

import dev.kotlforge.engine.ProcessRunner
import dev.kotlforge.engine.DefaultProcessRunner
import java.io.File

class AdbForwarder(
    private val adb: File,
    private val processRunner: ProcessRunner = DefaultProcessRunner()
) {
    fun forward(hostPort: Int, devicePort: Int, deviceSerial: String?): Boolean {
        val cmd = buildList {
            add(adb.absolutePath)
            if (deviceSerial != null) { add("-s"); add(deviceSerial) }
            add("forward")
            add("tcp:$hostPort")
            add("tcp:$devicePort")
        }
        val result = processRunner.run(command = cmd, workingDir = adb.parentFile)
        return result.exitCode == 0
    }
}
