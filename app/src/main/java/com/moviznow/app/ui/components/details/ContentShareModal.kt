package com.moviznow.app.ui.components.details

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.moviznow.app.ui.components.AnimatedModalDialog
import com.moviznow.app.ui.components.ModalAnimationStyle
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.SeasonItem
import com.moviznow.app.data.model.StreamLink
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.util.ContentFormatters
import com.moviznow.app.data.util.ContentShareHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ContentShareModal: Generates rich shareable messages with extracted direct streaming/download
 * links and optional WhatsApp formatting, faithfully implementing the algorithm from ContentShareModal.tsx.
 */
@Composable
fun ContentShareModal(
    visible: Boolean = true,
    content: ContentItem,
    userProfile: UserProfile?,
    headerText: String = "MovizNow",
    supportNumber: String = "03416286423",
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isExtracting by remember { mutableStateOf(false) }
    var extractionProgressText by remember { mutableStateOf("") }
    var shareResultText by remember { mutableStateOf("") }
    var selectedMode by remember { mutableStateOf<String?>(null) } // "standard" or "whatsapp"
    var showSeasonSelector by remember { mutableStateOf(false) }

    val allSeasons = remember(content.seasons) { content.seasons }
    val selectedSeasonNumbers = remember(content.seasons) {
        mutableStateListOf<Int>().apply {
            addAll(allSeasons.map { it.seasonNumber })
        }
    }

    val rawUserPhone = remember(userProfile) {
        val p = userProfile?.phone?.trim().orEmpty()
        p.ifBlank { supportNumber }
    }

    fun getFormattedWhatsAppNumber(): String {
        var sn = rawUserPhone.trim()
        if (sn.startsWith("+92")) sn = "0" + sn.substring(3)
        else if (sn.startsWith("+")) sn = sn.substring(1)
        else if (sn.startsWith("92")) sn = "0" + sn.substring(2)
        else if (!sn.startsWith("0")) sn = "0" + sn
        return sn
    }

    suspend fun processLink(link: StreamLink): StreamLink {
        if (link.url.isBlank()) return link
        val direct = ContentShareHelper.extractDirectLinkFast(link.url)
        val tiny = ContentShareHelper.generateTinyUrl(direct)
        return link.copy(url = tiny)
    }

    suspend fun generateShareText(mode: String, seasonsToInclude: List<Int>): String = withContext(Dispatchers.IO) {
        val isWhatsApp = mode == "whatsapp"
        val sb = StringBuilder()

        val displaySecondTitle = if (content.secondTitle.isNotBlank() &&
            !content.secondTitle.equals(content.title, ignoreCase = true) &&
            ContentFormatters.isRomanized(content.secondTitle)
        ) {
            " – ${content.secondTitle}"
        } else ""

        if (isWhatsApp) {
            // WhatsApp style
            val origin = if (content.country.isNotBlank()) ContentShareHelper.getCountryDemonym(content.country) else ""
            val genresStr = content.genres.joinToString(", ")
            val typeStr = if (content.type.equals("movie", ignoreCase = true)) {
                "Movie"
            } else {
                val sorted = seasonsToInclude.sorted()
                when {
                    sorted.size == 1 -> "Season ${sorted[0]}"
                    sorted.size == 2 -> "Season ${sorted[0]},${sorted[1]}"
                    sorted.isNotEmpty() -> "Season ${sorted.first()}-${sorted.last()}"
                    else -> "Series"
                }
            }
            val parts = listOf(origin, genresStr, typeStr).filter { it.isNotBlank() }
            sb.append("*${content.title}$displaySecondTitle ${if (content.year > 0) content.year.toString() else ""}*\n")
            if (parts.isNotEmpty()) {
                sb.append(parts.joinToString(" ")).append("\n")
            }
        } else {
            // Standard style
            val yearPart = if (content.year > 0) " (${content.year})" else ""
            sb.append("🎬 *${content.title}$displaySecondTitle$yearPart*\n\n")

            if (content.genres.isNotEmpty()) {
                sb.append("🎭 Genres: ${content.genres.joinToString(", ")}\n")
            }
            if (content.languages.isNotEmpty()) {
                sb.append("🗣️ Languages: ${content.languages.joinToString(", ")}\n")
            }
            if (content.quality.isNotBlank()) {
                sb.append("🖨️ Print Quality: ${content.quality}\n")
            }
            if (content.runtime.isNotBlank()) {
                sb.append("⏱️ Runtime: ${ContentFormatters.formatRuntime(content.runtime)}\n")
            }
            if (content.releaseDate.isNotBlank()) {
                sb.append("📅 Release: ${ContentFormatters.formatDateToMonDDYYYY(content.releaseDate)}\n")
            }
            if (content.subtitles) {
                sb.append("📝 Subtitles: Available\n")
            }

            if (content.sampleUrl.isNotBlank()) {
                val sampleProcessed = ContentShareHelper.extractDirectLinkFast(content.sampleUrl)
                val sampleTiny = ContentShareHelper.generateTinyUrl(sampleProcessed)
                sb.append("📽️ Sample: $sampleTiny\n")
            }
            sb.append("\n")
        }

        if (content.type.equals("movie", ignoreCase = true)) {
            val validLinks = content.movieLinks.filter { !it.isSample && it.id != "sample" && it.url.isNotBlank() }
            val processedLinks = validLinks.map { link ->
                processLink(link)
            }.sortedWith { a, b ->
                val pA = ContentShareHelper.getLinkPriority(a.name, a.url)
                val pB = ContentShareHelper.getLinkPriority(b.name, b.url)
                if (pA != pB) pA.compareTo(pB)
                else ContentShareHelper.getSizeInMB(a.size, a.unit).compareTo(ContentShareHelper.getSizeInMB(b.size, b.unit))
            }

            if (processedLinks.isNotEmpty()) {
                if (isWhatsApp) {
                    sb.append("\n📥 *Download Links:*\n")
                    processedLinks.forEach { l ->
                        val sizePart = if (l.size.isNotBlank()) " (${l.size}${l.unit})" else ""
                        sb.append("▪️ ${l.name}$sizePart\n${l.url}\n")
                    }
                } else {
                    val zipLinks = processedLinks.filter { it.name.contains("zip", true) }
                    val mkvLinks = processedLinks.filter { it.name.contains("mkv", true) }
                    val otherLinks = processedLinks.filter { !it.name.contains("zip", true) && !it.name.contains("mkv", true) }

                    sb.append("📥 *Download Links:*\n")
                    if (zipLinks.isNotEmpty()) {
                        sb.append("\n📦 *ZIP Files:*\n")
                        zipLinks.forEach { l ->
                            val sizePart = if (l.size.isNotBlank()) " (${l.size}${l.unit})" else ""
                            sb.append("▪️ ${l.name}$sizePart\n${l.url}\n")
                        }
                    }
                    if (mkvLinks.isNotEmpty()) {
                        sb.append("\n🎞️ *MKV Files:*\n")
                        mkvLinks.forEach { l ->
                            val sizePart = if (l.size.isNotBlank()) " (${l.size}${l.unit})" else ""
                            sb.append("▪️ ${l.name}$sizePart\n${l.url}\n")
                        }
                    }
                    if (otherLinks.isNotEmpty()) {
                        if (zipLinks.isNotEmpty() || mkvLinks.isNotEmpty()) sb.append("\n📄 *Other Files:*\n")
                        otherLinks.forEach { l ->
                            val sizePart = if (l.size.isNotBlank()) " (${l.size}${l.unit})" else ""
                            sb.append("▪️ ${l.name}$sizePart\n${l.url}\n")
                        }
                    }
                }
            }
        } else {
            // Series
            val activeSeasons = content.seasons.filter { seasonsToInclude.contains(it.seasonNumber) }
            for (season in activeSeasons) {
                val yearStr = if (season.year != null && season.year > 0) " (${season.year})"
                else if (content.year > 0) " (${content.year})" else ""
                sb.append("\n📺 *Season ${season.seasonNumber}$yearStr*\n")

                val zipProcessed = (season.seasonZipLinks).filter { it.url.isNotBlank() }.map { processLink(it) }
                val mkvProcessed = (season.seasonMkvLinks).filter { it.url.isNotBlank() }.map { processLink(it) }

                if (zipProcessed.isNotEmpty()) {
                    sb.append("📦 *Full Season ZIP:*\n")
                    zipProcessed.forEach { l ->
                        val sizePart = if (l.size.isNotBlank()) " (${l.size}${l.unit})" else ""
                        sb.append("  ▪️ ${l.name}$sizePart\n  ${l.url}\n")
                    }
                }
                if (mkvProcessed.isNotEmpty()) {
                    sb.append("\n🎞️ *Full Season MKV:*\n")
                    mkvProcessed.forEach { l ->
                        val sizePart = if (l.size.isNotBlank()) " (${l.size}${l.unit})" else ""
                        sb.append("  ▪️ ${l.name}$sizePart\n  ${l.url}\n")
                    }
                }

                val availableEps = season.episodes.filter { !it.isUpcoming && it.links.any { l -> l.url.isNotBlank() } }
                if (availableEps.isNotEmpty()) {
                    sb.append("\n🎬 *Episodes:*\n")
                    for (ep in availableEps) {
                        val durStr = if (ep.duration.isNotBlank()) " (${ep.duration})" else ""
                        val airDateStr = if (ep.airDate.isNotBlank()) " [${ContentFormatters.formatDateToMonDDYYYY(ep.airDate)}]" else ""
                        sb.append("E${ep.episodeNumber}: ${ep.title}$durStr$airDateStr\n")

                        val processedEpLinks = ep.links.filter { it.url.isNotBlank() }.map { processLink(it) }
                        processedEpLinks.forEach { l ->
                            val sizePart = if (l.size.isNotBlank()) " (${l.size}${l.unit})" else ""
                            sb.append("- ${l.name}$sizePart\n${l.url}\n")
                        }
                    }
                }

                val upcomingEps = season.episodes.filter { it.isUpcoming || it.links.none { l -> l.url.isNotBlank() } }
                if (upcomingEps.isNotEmpty()) {
                    sb.append("\n🗓️ *Upcoming Schedule:*\n")
                    for (ep in upcomingEps) {
                        val durStr = if (ep.duration.isNotBlank()) " (${ep.duration})" else ""
                        val airDateStr = if (ep.airDate.isNotBlank()) ContentFormatters.formatDateToMonDDYYYY(ep.airDate) else "Coming Soon"
                        sb.append("▫️ ⏳ E${ep.episodeNumber}: ${ep.title}$durStr — $airDateStr\n")
                    }
                }
            }
        }

        sb.append("\n🍿 Enjoy watching on $headerText!\n")
        sb.append("🔗 Watch here: MovizNow.com/${content.id}\n")
        sb.append("📞 WhatsApp: ${getFormattedWhatsAppNumber()}")

        sb.toString().trim()
    }

    fun startExtractionAndShare(mode: String, seasons: List<Int>) {
        scope.launch {
            isExtracting = true
            extractionProgressText = "Extracting high-speed direct download links..."
            try {
                val text = generateShareText(mode, seasons)
                shareResultText = text
            } catch (e: Exception) {
                Toast.makeText(context, "Error generating links: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                isExtracting = false
            }
        }
    }

    fun onModeSelected(mode: String) {
        selectedMode = mode
        if (content.type.equals("series", ignoreCase = true) && allSeasons.size > 1) {
            showSeasonSelector = true
        } else {
            startExtractionAndShare(mode, allSeasons.map { it.seasonNumber })
        }
    }

    AnimatedModalDialog(
        visible = visible,
        onDismissRequest = onDismiss,
        style = ModalAnimationStyle.CONTAINER,
        backdropColor = Color.Black.copy(alpha = 0.85f),
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) { animateAndDismiss ->
        val configuration = LocalConfiguration.current
        val screenWidthDp = configuration.screenWidthDp
        val screenHeightDp = configuration.screenHeightDp
        val isLandscape = screenWidthDp > screenHeightDp
        val modalMaxWidth = if (isLandscape) (screenWidthDp * 0.84f).coerceIn(520f, 660f).dp else 480.dp
        val modalMaxHeight = (screenHeightDp * 0.90f).dp
        val actionBtnHeight = if (isLandscape) (screenHeightDp * 0.105f).coerceIn(36f, 42f).dp else 44.dp
        val outerScrollState = rememberScrollState()
        val seasonsListState = rememberLazyListState()
        val previewListState = rememberLazyListState()
        val closeFocusRequester = remember { FocusRequester() }

        LaunchedEffect(visible) {
            if (visible) {
                kotlinx.coroutines.delay(90L)
                runCatching { closeFocusRequester.requestFocus() }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = 16.dp, vertical = if (isLandscape) 8.dp else 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.95f)
                    .widthIn(max = modalMaxWidth)
                    .heightIn(max = modalMaxHeight)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF18181B))
                    .border(1.dp, Color(0xFF10B981).copy(alpha = 0.35f), RoundedCornerShape(24.dp))
                    .clickable(enabled = false) {}
                    .padding(if (isLandscape) 16.dp else 20.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(outerScrollState)
                        .remoteStepScroll(scrollState = outerScrollState, stepDp = 160.dp)
                ) {
                    // Title Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (shareResultText.isNotBlank() || showSeasonSelector) {
                                IconButton(
                                    onClick = {
                                        if (shareResultText.isNotBlank()) shareResultText = ""
                                        else showSeasonSelector = false
                                    },
                                    modifier = Modifier
                                        .size(32.dp)
                                        .tvFocusTarget(
                                            label = "Back",
                                            category = "BUTTON",
                                            shape = CircleShape,
                                            scaleOnFocus = 1.12f
                                        )
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "Back",
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(
                                text = when {
                                    shareResultText.isNotBlank() -> "Share Ready with Links"
                                    showSeasonSelector -> "Select Seasons"
                                    else -> "Share Content with Links"
                                },
                                color = Color.White,
                                fontSize = if (isLandscape) 15.sp else 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        IconButton(
                            onClick = animateAndDismiss,
                            modifier = Modifier
                                .size(32.dp)
                                .focusRequester(closeFocusRequester)
                                .tvFocusTarget(
                                    label = "Close Share Modal",
                                    category = "BUTTON",
                                    shape = CircleShape,
                                    scaleOnFocus = 1.12f
                                )
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.08f))
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                tint = Color(0xFFA1A1AA),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(if (isLandscape) 10.dp else 14.dp))

                    if (isExtracting) {
                        // Extraction Progress Spinner
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = if (isLandscape) 24.dp else 40.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            CircularProgressIndicator(
                                color = Color(0xFF10B981),
                                modifier = Modifier.size(36.dp),
                                strokeWidth = 3.dp
                            )
                            Text(
                                text = extractionProgressText,
                                color = Color(0xFFD4D4D8),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    } else if (showSeasonSelector) {
                        // Season Selection UI
                        Text(
                            text = "Select which seasons of \"${content.title}\" to include:",
                            color = Color(0xFFA1A1AA),
                            fontSize = 12.5.sp,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )

                        LazyColumn(
                            state = seasonsListState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (isLandscape) 130.dp else 200.dp)
                                .remoteStepScroll(listState = seasonsListState, stepDp = 120.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                val allSelected = selectedSeasonNumbers.size == allSeasons.size
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .tvFocusTarget(
                                            label = "All Seasons",
                                            category = "CHECKBOX",
                                            shape = RoundedCornerShape(10.dp),
                                            scaleOnFocus = 1.02f
                                        )
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.White.copy(alpha = 0.05f))
                                        .clickable {
                                            if (allSelected) selectedSeasonNumbers.clear()
                                            else {
                                                selectedSeasonNumbers.clear()
                                                selectedSeasonNumbers.addAll(allSeasons.map { it.seasonNumber })
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = allSelected,
                                        onCheckedChange = null,
                                        colors = CheckboxDefaults.colors(checkedColor = Color(0xFF10B981))
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("All Seasons", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            items(allSeasons) { season ->
                                val isChecked = selectedSeasonNumbers.contains(season.seasonNumber)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .tvFocusTarget(
                                            label = "Season ${season.seasonNumber}",
                                            category = "CHECKBOX",
                                            shape = RoundedCornerShape(10.dp),
                                            scaleOnFocus = 1.02f
                                        )
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.White.copy(alpha = 0.04f))
                                        .clickable {
                                            if (isChecked) selectedSeasonNumbers.remove(season.seasonNumber)
                                            else selectedSeasonNumbers.add(season.seasonNumber)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = null,
                                        colors = CheckboxDefaults.colors(checkedColor = Color(0xFF10B981))
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Season ${season.seasonNumber}", color = Color.White, fontSize = 13.sp)
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Button(
                            onClick = {
                                showSeasonSelector = false
                                startExtractionAndShare(selectedMode ?: "standard", selectedSeasonNumbers.toList())
                            },
                            enabled = selectedSeasonNumbers.isNotEmpty(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(actionBtnHeight)
                                .tvFocusTarget(
                                    label = "Extract & Share",
                                    category = "BUTTON",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.03f
                                ),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF10B981),
                                contentColor = Color.Black
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Extract & Share (${selectedSeasonNumbers.size} Seasons)", fontWeight = FontWeight.Bold)
                        }
                    } else if (shareResultText.isNotBlank()) {
                        // Extracted share message preview with Copy & Share Intent
                        Text(
                            text = "Direct streaming and download links have been processed successfully.",
                            color = Color(0xFF10B981),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (isLandscape) 140.dp else 220.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.04f))
                                .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(12.dp))
                                .padding(10.dp)
                        ) {
                            LazyColumn(
                                state = previewListState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .remoteStepScroll(listState = previewListState, stepDp = 120.dp, isReadingPage = true)
                            ) {
                                item {
                                    Text(
                                        text = shareResultText,
                                        color = Color(0xFFD4D4D8),
                                        fontSize = 11.5.sp,
                                        lineHeight = 16.sp
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(if (isLandscape) 10.dp else 14.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Copy button
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(actionBtnHeight)
                                    .tvFocusTarget(
                                        label = "Copy Text",
                                        category = "BUTTON",
                                        shape = RoundedCornerShape(12.dp),
                                        scaleOnFocus = 1.03f
                                    )
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
                                    .clickable {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(ClipData.newPlainText("MovizNow Share", shareResultText))
                                        Toast.makeText(context, "Copied to clipboard!", Toast.LENGTH_SHORT).show()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Copy Text", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            // Share button
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(actionBtnHeight)
                                    .tvFocusTarget(
                                        label = "Share Now",
                                        category = "BUTTON",
                                        shape = RoundedCornerShape(12.dp),
                                        scaleOnFocus = 1.03f
                                    )
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF10B981))
                                    .clickable {
                                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_SUBJECT, content.title)
                                            putExtra(Intent.EXTRA_TEXT, shareResultText)
                                        }
                                        context.startActivity(Intent.createChooser(sendIntent, "Share with"))
                                        animateAndDismiss()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Share,
                                        contentDescription = null,
                                        tint = Color.Black,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Share Now", color = Color.Black, fontSize = 12.5.sp, fontWeight = FontWeight.Black)
                                }
                            }
                        }
                    } else {
                        // Initial Choice: Standard Share with Links or WhatsApp Formatted Share
                        Text(
                            text = "Choose how you'd like to share \"${content.title}\":",
                            color = Color(0xFFA1A1AA),
                            fontSize = 13.sp,
                            modifier = Modifier.padding(bottom = if (isLandscape) 10.dp else 12.dp)
                        )

                        val directOption: @Composable (Modifier) -> Unit = { cardMod ->
                            Box(
                                modifier = cardMod
                                    .tvFocusTarget(
                                        label = "Share with Direct Links",
                                        category = "OPTION",
                                        shape = RoundedCornerShape(14.dp),
                                        scaleOnFocus = 1.025f
                                    )
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White.copy(alpha = 0.05f))
                                    .border(1.dp, Color(0xFF10B981).copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                                    .clickable { onModeSelected("standard") }
                                    .padding(if (isLandscape) 12.dp else 14.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Share,
                                        contentDescription = null,
                                        tint = Color(0xFF10B981),
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            text = "Share with Direct Links",
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.5.sp
                                        )
                                        Text(
                                            text = "Includes title, specs, runtime, poster link & extracted downloads.",
                                            color = Color(0xFFA1A1AA),
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }

                        val whatsappOption: @Composable (Modifier) -> Unit = { cardMod ->
                            Box(
                                modifier = cardMod
                                    .tvFocusTarget(
                                        label = "WhatsApp Formatted Share",
                                        category = "OPTION",
                                        shape = RoundedCornerShape(14.dp),
                                        scaleOnFocus = 1.025f
                                    )
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFF25D366).copy(alpha = 0.12f))
                                    .border(1.dp, Color(0xFF25D366).copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                                    .clickable { onModeSelected("whatsapp") }
                                    .padding(if (isLandscape) 12.dp else 14.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Share,
                                        contentDescription = null,
                                        tint = Color(0xFF25D366),
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            text = "WhatsApp Formatted Share",
                                            color = Color(0xFF25D366),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.5.sp
                                        )
                                        Text(
                                            text = "Formatted with bold markers, emojis, episode list & WhatsApp contact.",
                                            color = Color(0xFFA1A1AA),
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }

                        if (isLandscape) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                directOption(Modifier.weight(1f))
                                whatsappOption(Modifier.weight(1f))
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                directOption(Modifier.fillMaxWidth())
                                whatsappOption(Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }
        }
    }
}
