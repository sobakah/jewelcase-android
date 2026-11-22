package io.github.sobakah.jewelcase.mobile.library.db

import androidx.room.TypeConverter

/** Lists of names as one column, joined with the unit separator (never in a tag value). */
class Converters {
    @TypeConverter
    fun fromList(list: List<String>): String = list.joinToString(SEPARATOR)

    @TypeConverter
    fun toList(joined: String): List<String> = if (joined.isEmpty()) emptyList() else joined.split(SEPARATOR)

    private companion object {
        const val SEPARATOR = "\u001f"
    }
}
