package com.iwankurnia.gallery.feature.organise.vault

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One hidden photo or video: what is needed to show it and to put it back where it came from. */
@Serializable
data class VaultEntry(
    /** Random id; the encrypted file is vault/<id>.bin. */
    val id: String,
    val displayName: String,
    val mimeType: String,
    val dateTaken: Long,
    val dateAdded: Long = 0L,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    /** MediaStore RELATIVE_PATH it came from, e.g. "DCIM/Camera/". */
    val relativePath: String,
    val isVideo: Boolean,
    val durationMs: Long = 0L,
    val orientation: Int = 0,
    val hiddenAt: Long = 0L,
)

@Serializable
data class VaultIndex(val version: Int = 1, val entries: List<VaultEntry> = emptyList())

/** JSON for the index. The vault stores it encrypted (index.bin), never as plain text on disk. */
object VaultIndexCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    fun encode(index: VaultIndex): String = json.encodeToString(VaultIndex.serializer(), index)
    fun decode(text: String): VaultIndex = json.decodeFromString(VaultIndex.serializer(), text)
}
