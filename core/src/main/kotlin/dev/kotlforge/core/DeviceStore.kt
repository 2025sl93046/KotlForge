package dev.kotlforge.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class SavedDevice(
    val ipPort: String,
    val label: String? = null
)

@Serializable
private data class DeviceStoreData(val devices: List<SavedDevice> = emptyList())

object DeviceStore {
    private val storeFile = File(System.getProperty("user.home"), ".kotlforge/devices.json")
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    fun load(): List<SavedDevice> {
        if (!storeFile.exists()) return emptyList()
        return try {
            json.decodeFromString(DeviceStoreData.serializer(), storeFile.readText()).devices
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addDevice(ipPort: String, label: String? = null) {
        val updated = listOf(SavedDevice(ipPort, label)) + load().filter { it.ipPort != ipPort }
        save(updated.take(5))
    }

    fun removeDevice(ipPort: String) {
        save(load().filter { it.ipPort != ipPort })
    }

    fun latest(): SavedDevice? = load().firstOrNull()

    private fun save(devices: List<SavedDevice>) {
        storeFile.parentFile.mkdirs()
        storeFile.writeText(json.encodeToString(DeviceStoreData.serializer(), DeviceStoreData(devices)))
    }
}
