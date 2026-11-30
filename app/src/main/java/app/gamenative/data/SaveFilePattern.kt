package app.gamenative.data

import app.gamenative.enums.PathType
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class SaveFilePattern(
    val root: PathType,
    val path: String,
    val pattern: String,
    val recursive: Int = 0,
    val uploadRoot: PathType = root,
    val uploadPath: String = path,
    val siblings: List<String> = emptyList(),
) {
    val prefix: String
        get() = keepPath("%${root.name}%${path.replace("\\", "/")}")

    val substitutedPath: String
        get() = keepPath(path).replace("\\", File.separator)
}

private fun keepPath(value: String): String = value
