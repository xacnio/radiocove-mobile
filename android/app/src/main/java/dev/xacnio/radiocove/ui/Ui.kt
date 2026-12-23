package dev.xacnio.radiocove.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import uniffi.radiocove_mobile.Station

/** What the editor opens with. */
data class EditorRequest(val station: Station?, val deleting: Boolean = false)

/** Which layers are open; one place so back and the screens agree. */
object Ui {
    var playerOpen by mutableStateOf(false)
    var addChoice by mutableStateOf(false)
    var editor by mutableStateOf<EditorRequest?>(null)
    var databaseConfirm by mutableStateOf(false)
    var database by mutableStateOf(false)
    var equalizer by mutableStateOf(false)
    var launchScrolled = false
    var link by mutableStateOf<String?>(null)
    var quickImage by mutableStateOf<Station?>(null)
    var reordering by mutableStateOf(false)
    /** Settings tab to open next (backup restore from the empty library). */
    var settingsTab by mutableStateOf(-1)
    var pickBackupOnOpen by mutableStateOf(false)
}
