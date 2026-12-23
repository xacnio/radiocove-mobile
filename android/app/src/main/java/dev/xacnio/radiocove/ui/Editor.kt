package dev.xacnio.radiocove.ui

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import dev.xacnio.radiocove.BuildConfig
import dev.xacnio.radiocove.R
import dev.xacnio.radiocove.core.Radio
import dev.xacnio.radiocove.core.Toasts
import dev.xacnio.radiocove.core.t
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import uniffi.radiocove_mobile.Station
import uniffi.radiocove_mobile.StationInput

// ---------------------------------------------------------------------------------------------
// Web image search: Google Images in an off-screen web view, like the desktop's hidden window.

object ImageSearch {
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    /** Image sources (https or data URIs) for "[query] logo", or empty. Main thread. */
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun search(query: String): List<String> {
        val loaded = CompletableDeferred<Unit>()
        val view = WebView(Radio.context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = USER_AGENT
            settings.blockNetworkImage = false
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    loaded.complete(Unit)
                }
            }
            // Give it a desktop-sized layout so lazy images get loaded.
            measure(
                android.view.View.MeasureSpec.makeMeasureSpec(1280, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY),
            )
            layout(0, 0, 1280, 2400)
        }
        return try {
            view.loadUrl(uniffi.radiocove_mobile.imageSearchUrl(query))
            withTimeoutOrNull(15_000) { loaded.await() } ?: return emptyList()
            var best = emptyList<String>()
            for (attempt in 0u until 8u) {
                delay(700)
                val json = CompletableDeferred<String>()
                view.evaluateJavascript(uniffi.radiocove_mobile.imageSearchScript(attempt)) { json.complete(it ?: "") }
                val found = parse(withTimeoutOrNull(3_000) { json.await() } ?: "")
                if (found.size > best.size) best = found
                if (best.size >= 12) break
            }
            best
        } finally {
            view.stopLoading()
            view.destroy()
        }
    }

    /** evaluateJavascript returns the JSON string encoded once more as a JSON string. */
    private fun parse(result: String): List<String> = runCatching {
        val inner = JSONArray("[$result]").getString(0)
        val array = JSONArray(inner)
        List(array.length()) { array.getString(it) }.distinct()
    }.getOrDefault(emptyList())
}

/** "Quick Image (Auto)": the first web result becomes the station image. */
object QuickImageAuto {
    fun run(station: Station) {
        Radio.scope.launch {
            Toasts.info(t("ctx.quickImage", "Quick Image"), t("ctx.quickImageSearching", "The wizard is gathering images..."))
            val results = ImageSearch.search(station.name)
            if (results.isEmpty()) {
                Toasts.error(t("ctx.quickImage", "Quick Image"), t("ctx.quickImageNotFound", "We're short-sighted, couldn't find any."))
                return@launch
            }
            applyImage(station, results.first())
        }
    }

    suspend fun applyImage(station: Station, source: String): Boolean {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val favicon = uniffi.radiocove_mobile.downloadImage(source)
                uniffi.radiocove_mobile.setStationImage(station.id, favicon)
                favicon
            }
        }
        result.onSuccess { favicon ->
            Radio.stationSaved(station.copy(favicon = favicon))
            Toasts.success(t("ctx.quickImage", "Quick Image"), t("ctx.quickImageSuccess", "Image successfully changed!"))
        }.onFailure {
            Toasts.error(t("editStation.downloadError", "Download error: "), it.message.orEmpty())
        }
        return result.isSuccess
    }
}

/** A grid of web results for [query]; [onPick] gets the chosen source. */
@Composable
private fun ImageResults(query: String, onClose: () -> Unit, onPick: suspend (String) -> Unit) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var results by remember(query) { mutableStateOf<List<String>?>(null) }
    var downloading by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(query) { results = ImageSearch.search(query) }
    ModalCard(t("editStation.imageSearchModalTitle", "Find Image"), maxWidth = 480.dp, onClose = onClose) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Txt("\"$query\"", size = 12.sp, color = p.subtle)
            val list = results
            when {
                list == null -> Column(
                    Modifier.fillMaxWidth().height(220.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Spinner(24.dp)
                    Spacer(Modifier.height(10.dp))
                    Txt(t("ctx.quickImageSearching", "The wizard is gathering images..."), size = 12.sp, color = p.muted)
                }
                list.isEmpty() -> Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                    Txt(t("editStation.imageNotFound", "No images found."), size = 13.sp, color = p.muted)
                }
                else -> LazyVerticalGrid(
                    GridCells.Adaptive(96.dp),
                    Modifier.fillMaxWidth().heightIn(max = 420.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(list) { source ->
                        Box(
                            Modifier.aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(p.surface)
                                .border(1.dp, p.border, RoundedCornerShape(8.dp))
                                .tap(downloading == null) {
                                    downloading = source
                                    scope.launch { onPick(source); downloading = null }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            AsyncImage(
                                model = if (source.startsWith("data:")) decodeDataUri(source) else source,
                                contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.matchParentSize().alpha(if (downloading == null || downloading == source) 1f else 0.4f),
                            )
                            if (downloading == source) Spinner(22.dp)
                        }
                    }
                }
            }
        }
    }
}

/** Google Images shown as a page; a long-pressed image becomes [onPick]'s source. */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
private fun WebImagePicker(query: String, onClose: () -> Unit, onPick: suspend (String) -> Unit) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val height = (LocalConfiguration.current.screenHeightDp * 0.66f).dp
    var chosen by remember { mutableStateOf<String?>(null) }
    var downloading by remember { mutableStateOf(false) }
    ModalCard(t("editStation.imageSearchModalTitle", "Find Image"), maxWidth = 560.dp, onClose = onClose) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Txt(t("mobile.imagePickHint", "Long-press an image to use it. Open it first for a sharper copy."), size = 12.sp, color = p.muted, maxLines = 3)
            Box(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(8.dp)).background(p.surface)) {
                AndroidView(
                    factory = { context ->
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            webViewClient = WebViewClient()
                            var touch = android.graphics.PointF()
                            setOnTouchListener { _, event ->
                                if (event.action == android.view.MotionEvent.ACTION_DOWN) touch = android.graphics.PointF(event.x, event.y)
                                false
                            }
                            setOnLongClickListener {
                                val hit = hitTestResult
                                val direct = hit.extra?.takeIf {
                                    (hit.type == WebView.HitTestResult.IMAGE_TYPE || hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) && usable(it)
                                }
                                if (direct != null) {
                                    chosen = direct
                                } else {
                                    val density = resources.displayMetrics.density
                                    evaluateJavascript(imageAt(touch.x / density, touch.y / density)) { result ->
                                        val source = runCatching { JSONArray("[$result]").getString(0) }.getOrNull()
                                        if (source != null && usable(source)) chosen = source
                                    }
                                }
                                true
                            }
                            loadUrl(uniffi.radiocove_mobile.imageSearchUrl(query))
                        }
                    },
                    onRelease = { it.stopLoading(); it.destroy() },
                    modifier = Modifier.matchParentSize(),
                )
                val source = chosen
                if (source != null) {
                    Row(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(p.secondary)
                            .border(1.dp, p.border).padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AsyncImage(
                            model = if (source.startsWith("data:")) decodeDataUri(source) else source,
                            contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).background(p.surface),
                        )
                        Spacer(Modifier.weight(1f))
                        ActionPill(t("common.cancel", "Cancel"), p.muted) { chosen = null }
                        Spacer(Modifier.width(8.dp))
                        ActionPill(t("mobile.useImage", "Use Image"), p.accent, solid = true, enabled = !downloading) {
                            downloading = true
                            scope.launch { onPick(source); downloading = false; chosen = null }
                        }
                    }
                }
            }
        }
    }
}

private fun usable(source: String) = source.startsWith("https://") || source.startsWith("data:image")

/** The image under a page point (CSS pixels): the element itself, or the one image inside it. */
private fun imageAt(x: Float, y: Float) =
    "(function(){var e=document.elementFromPoint($x,$y);while(e&&e.tagName!=='IMG'){var i=e.querySelector&&e.querySelector('img');if(i){e=i;break;}e=e.parentElement;}return e?(e.currentSrc||e.src||''):'';})()"

@Composable
private fun ImageSearchDialog(query: String, onClose: () -> Unit, onPick: suspend (String) -> Unit) {
    if (BuildConfig.PLAY) WebImagePicker(query, onClose, onPick) else ImageResults(query, onClose, onPick)
}

private fun decodeDataUri(uri: String): ByteArray? = runCatching {
    android.util.Base64.decode(uri.substringAfter(","), android.util.Base64.DEFAULT)
}.getOrNull()

@Composable
fun QuickImageDialog() {
    val station = Ui.quickImage
    Overlay(station != null, { Ui.quickImage = null }) {
        if (station != null) {
            ImageSearchDialog(station.name, { Ui.quickImage = null }) { source ->
                if (QuickImageAuto.applyImage(station, source)) Ui.quickImage = null
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Station editor (add / edit / delete)

@Composable
fun EditorDialog() {
    val request = Ui.editor
    Overlay(request != null, { Ui.editor = null }) {
        if (request != null) {
            if (request.deleting && request.station != null) DeleteCard(request.station)
            else androidx.compose.runtime.key(request) { EditorCard(request.station) }
        }
    }
}

@Composable
private fun DeleteCard(station: Station) {
    val scope = rememberCoroutineScope()
    ConfirmCard(
        t("app.deleteRadioTitle", "Delete Radio"),
        t("app.deleteRadioMsg", "Are you sure you want to delete this radio?") + "\n\n" + station.name,
        t("common.delete", "Delete"),
        onCancel = { Ui.editor = null },
    ) {
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { uniffi.radiocove_mobile.deleteStation(station.id) } }
            result.onSuccess {
                Ui.editor = null
                Radio.stationDeleted(station.id)
                Toasts.success(t("app.success", "Success"), t("app.radioDeleted", "Radio successfully deleted."))
            }.onFailure { Toasts.error(t("app.error", "Error"), t("app.failedToDelete", "Could not be deleted: ") + it.message) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditorCard(station: Station?) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(station?.name.orEmpty()) }
    var url by remember { mutableStateOf(station?.url.orEmpty()) }
    var favicon by remember { mutableStateOf(station?.favicon.orEmpty()) }
    var country by remember { mutableStateOf(station?.country.orEmpty()) }
    var state by remember { mutableStateOf(station?.state.orEmpty()) }
    var languages by remember { mutableStateOf(split(station?.language)) }
    var tags by remember { mutableStateOf(split(station?.tags)) }
    var favorite by remember { mutableStateOf(station?.favorite ?: false) }
    var testing by remember { mutableStateOf(false) }
    var tested by remember { mutableStateOf<Boolean?>(null) }
    var saving by remember { mutableStateOf(false) }
    var avatarMenu by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf<String?>(null) }
    val valid = uniffi.radiocove_mobile.stationInputValid(name, url)

    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                    uniffi.radiocove_mobile.saveImage(bytes)
                }
            }
            result.onSuccess { favicon = it }
                .onFailure { Toasts.error(t("app.error", "Error"), t("editStation.imageUploadError", "Image could not be uploaded: ") + it.message) }
        }
    }

    fun save() {
        if (!valid) {
            Toasts.error(t("app.error", "Error"), t("editStation.invalidFields", "Enter a radio name and a valid HTTP or HTTPS stream URL."))
            return
        }
        saving = true
        val input = StationInput(
            name.trim(), url.trim(), favicon.trim(), country.trim(), state.trim(),
            languages.joinToString(","), tags.joinToString(","), favorite,
        )
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (station == null) uniffi.radiocove_mobile.addStation(input)
                    else uniffi.radiocove_mobile.editStation(station.id, input)
                }
            }
            saving = false
            result.onSuccess {
                Ui.editor = null
                Radio.stationSaved(it)
                Toasts.success(t("app.success", "Success"), it.name)
            }.onFailure { Toasts.error(t("app.error", "Error"), t("editStation.errorAlert", "Error: ") + it.message) }
        }
    }

    ModalCard(
        if (station == null) t("editStation.newTitle", "Add New Radio") else t("editStation.editTitle", "Edit Radio"),
        maxWidth = 520.dp, onClose = { Ui.editor = null },
    ) {
        Column(
            Modifier.heightIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Avatar with its menu, like the desktop's image picker.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box {
                    Box(Modifier.tap { avatarMenu = true }) {
                        Artwork(favicon.ifBlank { null }, 72.dp, shape = RoundedCornerShape(12.dp))
                        Box(
                            Modifier.align(Alignment.BottomEnd).padding(2.dp).size(22.dp).clip(CircleShape).background(p.accent),
                            contentAlignment = Alignment.Center,
                        ) { Ico(R.drawable.ic_camera, 12.dp, p.primary) }
                    }
                    Menu(avatarMenu, { avatarMenu = false }) {
                        MenuItem(t("editStation.searchInternet", "Search Web"), R.drawable.ic_search) {
                            avatarMenu = false
                            if (name.isBlank()) Toasts.error(t("app.error", "Error"), t("editStation.searchEmptyAlert", "Please enter a radio name first."))
                            else searching = name.trim()
                        }
                        MenuItem(t("editStation.uploadNewImage", "Upload File"), R.drawable.ic_upload) {
                            avatarMenu = false
                            photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                        if (favicon.isNotBlank()) {
                            HorizontalDivider(color = p.border)
                            MenuItem(t("editStation.removeImage", "Delete Image"), R.drawable.ic_trash_2, color = p.danger) {
                                avatarMenu = false; favicon = ""
                            }
                        }
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Txt(t("editStation.imageLabel", "Image (Favicon)"), size = 11.sp, weight = FontWeight.SemiBold, color = p.muted)
                    Spacer(Modifier.height(4.dp))
                    Field(favicon, t("editStation.imageUrlPlaceholder", "URL or file path..."), KeyboardType.Uri) { favicon = it }
                }
            }
            Labeled(t("editStation.nameLabel", "Radio Name (Required)")) { Field(name, "Radio", KeyboardType.Text) { name = it } }
            Labeled(t("editStation.urlLabel", "Stream URL (Required)")) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { Field(url, "https://", KeyboardType.Uri) { url = it; tested = null } }
                    Spacer(Modifier.width(8.dp))
                    ActionPill(
                        if (testing) t("editStation.testingUrl", "Testing...") else t("editStation.testUrl", "Test"),
                        when (tested) { true -> Green; false -> p.danger; null -> p.accent },
                        enabled = !testing && url.isNotBlank(),
                    ) {
                        testing = true
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { runCatching { uniffi.radiocove_mobile.testStream(url.trim()) }.getOrDefault(false) }
                            testing = false; tested = ok
                            if (ok) Toasts.success(t("editStation.testSuccess", "Connection successful."))
                            else Toasts.error(t("editStation.testFail", "Failed to connect to stream."))
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) { Labeled(t("editStation.countryLabel", "Country")) { Field(country, "", KeyboardType.Text) { country = it } } }
                Box(Modifier.weight(1f)) { Labeled(t("editStation.stateLabel", "State")) { Field(state, "", KeyboardType.Text) { state = it } } }
            }
            Labeled(t("editStation.languageLabel", "Language")) {
                ChipInput(languages, t("editStation.languagePlaceholder", "Type and press Enter")) { languages = it }
            }
            Labeled(t("editStation.tagsLabel", "Tags")) {
                ChipInput(tags, t("editStation.tagsPlaceholder", "Type and press Enter")) { tags = it }
            }
            Row(Modifier.tap { favorite = !favorite }, verticalAlignment = Alignment.CenterVertically) {
                CheckBox(favorite) { favorite = it }
                Spacer(Modifier.width(10.dp))
                Txt(t("editStation.addToFavorites", "Add to Favorites"), size = 13.sp)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                if (station != null) {
                    ActionPill(t("common.delete", "Delete"), p.danger, icon = R.drawable.ic_trash_2) {
                        Ui.editor = EditorRequest(station, deleting = true)
                    }
                    Spacer(Modifier.weight(1f))
                }
                ActionPill(t("common.cancel", "Cancel"), p.muted) { Ui.editor = null }
                ActionPill(t("editStation.save", "Save"), p.accent, icon = R.drawable.ic_save, solid = true, enabled = valid && !saving) { save() }
            }
        }
    }

    val query = searching
    Overlay(query != null, { searching = null }) {
        if (query != null) {
            ImageSearchDialog(query, { searching = null }) { source ->
                val result = withContext(Dispatchers.IO) { runCatching { uniffi.radiocove_mobile.downloadImage(source) } }
                result.onSuccess { favicon = it; searching = null }
                    .onFailure { Toasts.error(t("editStation.downloadError", "Download error: "), it.message.orEmpty()) }
            }
        }
    }
}

private fun split(text: String?): List<String> =
    text.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

@Composable
private fun Labeled(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Txt(label, size = 11.sp, weight = FontWeight.SemiBold, color = LocalPalette.current.muted)
        content()
    }
}

@Composable
fun Field(
    value: String,
    placeholder: String,
    type: KeyboardType = KeyboardType.Text,
    modifier: Modifier = Modifier,
    onDone: (() -> Unit)? = null,
    onChange: (String) -> Unit,
) {
    val p = LocalPalette.current
    Box(
        modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(8.dp)).background(p.surface)
            .border(1.dp, p.border, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) Txt(placeholder, size = 13.sp, color = p.subtle)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(fontFamily = Manrope, fontSize = 13.sp, color = p.text),
            cursorBrush = SolidColor(p.accent),
            keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next),
            keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Chips with an input that adds on Enter or comma (desktop's language/tag inputs). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipInput(values: List<String>, placeholder: String, onChange: (List<String>) -> Unit) {
    val p = LocalPalette.current
    var text by remember { mutableStateOf("") }
    fun commit() {
        val add = split(text).filter { it !in values }
        if (add.isNotEmpty()) onChange(values + add)
        text = ""
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (values.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (value in values) {
                    Row(
                        Modifier.clip(RoundedCornerShape(6.dp)).background(p.accent.copy(alpha = 0.15f))
                            .tap { onChange(values - value) }.padding(start = 8.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Txt(value, size = 11.sp, weight = FontWeight.Medium, color = p.accent)
                        Spacer(Modifier.width(4.dp))
                        Ico(R.drawable.ic_x, 10.dp, p.accent)
                    }
                }
            }
        }
        Field(text, placeholder, onDone = { commit() }) {
            if (it.endsWith(",")) { text = it; commit() } else text = it
        }
    }
}
