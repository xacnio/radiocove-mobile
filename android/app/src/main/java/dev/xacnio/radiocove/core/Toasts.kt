package dev.xacnio.radiocove.core

import androidx.compose.runtime.mutableStateListOf
import uniffi.radiocove_mobile.Song

enum class ToastKind { Success, Error, Info, Shazam }

data class Toast(
    val id: Long,
    val kind: ToastKind,
    val title: String,
    val message: String,
    val song: Song? = null,
)

/** The desktop's corner notifications, shown above the mini player. */
object Toasts {
    val items = mutableStateListOf<Toast>()
    private var next = 0L

    fun show(kind: ToastKind, title: String, message: String = "", song: Song? = null) {
        items.add(Toast(next++, kind, title, message, song))
        while (items.size > 3) items.removeAt(0)
    }

    fun success(title: String, message: String = "") = show(ToastKind.Success, title, message)
    fun error(title: String, message: String = "") = show(ToastKind.Error, title, message)
    fun info(title: String, message: String = "") = show(ToastKind.Info, title, message)

    fun dismiss(id: Long) {
        items.removeAll { it.id == id }
    }
}
