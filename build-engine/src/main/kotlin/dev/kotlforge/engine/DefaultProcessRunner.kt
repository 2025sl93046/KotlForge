package dev.kotlforge.engine

import java.io.File
import java.util.concurrent.TimeUnit

class DefaultProcessRunner : ProcessRunner {
    override fun run(
        command: List<String>,
        workingDir: File,
        timeoutSeconds: Long
    ): ProcessResult {
        val start = System.currentTimeMillis()

        val pb = ProcessBuilder(command).directory(workingDir)
        val env = pb.environment()
        resolveJavaHome()?.let { env["JAVA_HOME"] = it }
        System.getenv("ANDROID_HOME")?.let { env["ANDROID_HOME"] = it }
        val process = pb.start()

        val stdoutBuffer = StringBuilder()
        val stderrBuffer = StringBuilder()

        // Read stdout and stderr concurrently so neither pipe blocks the process
        val stdoutThread = Thread {
            process.inputStream.bufferedReader().forEachLine { line ->
                println(line)
                stdoutBuffer.appendLine(line)
            }
        }.also { it.start() }

        val stderrThread = Thread {
            process.errorStream.bufferedReader().forEachLine { line ->
                System.err.println(line)
                stderrBuffer.appendLine(line)
            }
        }.also { it.start() }

        val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
        val duration = System.currentTimeMillis() - start

        if (!finished) {
            process.destroyForcibly()
            stdoutThread.join(500)
            stderrThread.join(500)
            return ProcessResult(
                exitCode = -1,
                stdout = stdoutBuffer.toString(),
                stderr = "Process timed out after $timeoutSeconds seconds",
                durationMillis = duration
            )
        }

        stdoutThread.join()
        stderrThread.join()

        return ProcessResult(
            exitCode = process.exitValue(),
            stdout = stdoutBuffer.toString(),
            stderr = stderrBuffer.toString(),
            durationMillis = duration
        )
    }

    private fun resolveJavaHome(): String? {
        val fromEnv = System.getenv("JAVA_HOME")
        if (!fromEnv.isNullOrBlank() && File(fromEnv, "bin/java").exists()) return fromEnv

        // env JAVA_HOME is missing or points to a deleted JDK — discover via java_home utility (macOS)
        if (!System.getProperty("os.name").lowercase().contains("win")) {
            try {
                val result = ProcessBuilder("/usr/libexec/java_home")
                    .redirectErrorStream(true)
                    .start()
                val path = result.inputStream.bufferedReader().readText().trim()
                result.waitFor()
                if (path.isNotBlank() && File(path, "bin/java").exists()) return path
            } catch (_: Exception) {}
        }

        // Last resort: derive from the currently running JVM
        val javaExecutable = ProcessHandle.current().info().command().orElse(null) ?: return null
        return File(javaExecutable).parentFile?.parentFile?.absolutePath
    }
}
