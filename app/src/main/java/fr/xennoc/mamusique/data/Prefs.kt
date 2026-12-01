package fr.xennoc.mamusique.data

import android.content.Context

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    /** Dossier relatif surveillé ; null = tous les dossiers. */
    var folder: String?
        get() = sp.getString("folder", DEFAULT_FOLDER).takeIf { it != ALL }
        set(value) = sp.edit().putString("folder", value ?: ALL).apply()

    var onlineArtwork: Boolean
        get() = sp.getBoolean("online_artwork", true)
        set(value) = sp.edit().putBoolean("online_artwork", value).apply()

    companion object {
        const val DEFAULT_FOLDER = "Music/MaMusique/"
        private const val ALL = "*"
    }
}
