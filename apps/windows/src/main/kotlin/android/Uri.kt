package android.net

import java.io.File

class Uri(val file: File) {
    val lastPathSegment: String get() = file.name
    override fun toString(): String = file.path
    override fun equals(other: Any?) = other is Uri && other.file == file
    override fun hashCode() = file.hashCode()

    companion object {
        fun parse(text: String) = Uri(File(text))
    }
}
