package io.github.sampathkosireddy.homemediaserver

/**
 * Where a picked folder lives, for display: "primary:DCIM/Camera" becomes
 * "Phone storage › DCIM" (the folder's own name is shown separately).
 */
object FolderLabels {
    private val SD_CARD = Regex("[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}")

    fun location(treeDocumentId: String): String {
        val volume = treeDocumentId.substringBefore(':')
        val path = treeDocumentId.substringAfter(':', "")
        val volumeName = when {
            volume == "primary" -> "Phone storage"
            volume.matches(SD_CARD) -> "SD card"
            volume == "home" -> "Documents"
            else -> "Storage"
        }
        val parents = path.split('/').filter { it.isNotEmpty() }.dropLast(1)
        return (listOf(volumeName) + parents).joinToString(" › ")
    }
}
