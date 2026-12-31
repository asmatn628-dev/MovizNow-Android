package com.moviznow.app.ui.components

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.ExtractionFailureReason
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.repository.FirestoreRepository
import com.moviznow.app.data.context.LanguageManager
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald700
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class FailedExtractionInfo(
    val content: ContentItem? = null,
    val linkId: String = "",
    val linkName: String = "",
    val linkUrl: String = "",
    val linkSize: String = "",
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeTitle: String = "",
    val formattedTitle: String = "",
    val failureReason: ExtractionFailureReason = ExtractionFailureReason.NONE,
    val errorMessage: String = ""
)

@Composable
fun ExtractionErrorDialog(
    visible: Boolean,
    failedInfo: FailedExtractionInfo?,
    fallbackContent: ContentItem? = null,
    userProfile: UserProfile?,
    supportNumber: String,
    languageManager: LanguageManager,
    firestoreRepo: FirestoreRepository?,
    onLoginPrompt: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isReporting by remember(visible, failedInfo?.linkUrl, failedInfo?.linkId) { mutableStateOf(false) }
    var reportedLocally by remember(visible, failedInfo?.linkUrl, failedInfo?.linkId) { mutableStateOf(false) }
    var reportFeedbackText by remember(visible, failedInfo?.linkUrl, failedInfo?.linkId) { mutableStateOf<String?>(null) }
    var reportFeedbackIsError by remember(visible, failedInfo?.linkUrl, failedInfo?.linkId) { mutableStateOf(false) }

    AnimatedModalDialog(
        visible = visible,
        onDismissRequest = onDismiss,
        style = ModalAnimationStyle.CONTAINER,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val configuration = LocalConfiguration.current
        val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ||
            configuration.screenWidthDp > configuration.screenHeightDp
        val screenHeightDp = configuration.screenHeightDp.coerceAtLeast(300)
        val btnHeight = if (isLandscape) (screenHeightDp * 0.105f).coerceIn(38f, 44f).dp else 46.dp
        val errorScrollState = rememberScrollState()
        val primaryBtnRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            delay(80)
            try { primaryBtnRequester.requestFocus() } catch (_: Exception) {}
        }

        val targetContent = failedInfo?.content ?: fallbackContent
        val effectiveInfo = failedInfo ?: FailedExtractionInfo(
            content = targetContent,
            linkId = "unknown",
            linkName = targetContent?.quality?.ifBlank { "Stream Link" } ?: "Stream Link",
            linkUrl = "",
            formattedTitle = targetContent?.title.orEmpty()
        )
        val isSeriesContent = targetContent?.type.equals("series", ignoreCase = true) ||
            (targetContent?.seasons?.isNotEmpty() == true) ||
            effectiveInfo.seasonNumber != null ||
            effectiveInfo.episodeNumber != null
        val isExactServersMissing = effectiveInfo.failureReason == ExtractionFailureReason.SERVERS_MISSING
        val isNetworkError = !isExactServersMissing && effectiveInfo.failureReason == ExtractionFailureReason.NETWORK_ERROR
        val isCloudflareError = !isExactServersMissing && effectiveInfo.failureReason == ExtractionFailureReason.CLOUDFLARE_BLOCKED
        val accentColor = if (isExactServersMissing) Color(0xFFEF4444) else Color(0xFFF59E0B)

        val cleanId = effectiveInfo.linkId.trim()
        val cleanUrl = effectiveInfo.linkUrl.trim()
        val targetContentId = targetContent?.id.orEmpty().trim()
        val pendingReportedLinks = remember(visible, userProfile?.reported_links, reportedLocally) {
            com.moviznow.app.data.util.SafeStorage.getInstance(context).getPendingReportedLinks().orEmpty()
        }
        val combinedReports = remember(userProfile?.reported_links, pendingReportedLinks) {
            (userProfile?.reported_links.orEmpty() + pendingReportedLinks)
        }
        val expectedClid = com.moviznow.app.data.util.ClickHistoryUtils.formatReportedLinkClid(
            contentId = targetContentId,
            linkName = effectiveInfo.linkName.ifBlank { "Link" },
            seasonNumber = effectiveInfo.seasonNumber,
            episodeNumber = effectiveInfo.episodeNumber
        )
        val alreadyReported = reportedLocally || combinedReports.any { r ->
            if (!r.status.equals("pending", ignoreCase = true)) return@any false
            val matchesClid = r.clid.isNotBlank() && r.clid.trim().equals(expectedClid, ignoreCase = true)
            val sameContent = r.contentId.isBlank() || targetContentId.isBlank() || r.contentId.trim() == targetContentId
            val matchesLegacy = sameContent && (
                (r.linkId.isNotBlank() && cleanId.isNotBlank() && cleanId != "unknown" && cleanId != "sample" && r.linkId.trim() == cleanId) ||
                    (cleanUrl.isNotBlank() && r.linkUrl.orEmpty().trim() == cleanUrl)
                )
            matchesClid || matchesLegacy
        }

        val adminPhone = remember(supportNumber) {
            var sn = supportNumber.ifBlank { "3416286423" }.replace(Regex("[^0-9+]"), "")
            sn = when {
                sn.startsWith("0") -> "92" + sn.substring(1)
                sn.startsWith("+") -> sn.removePrefix("+")
                !sn.startsWith("92") -> "92$sn"
                else -> sn
            }
            sn.ifBlank { "923416286423" }
        }

        val whatsappMessage = remember(effectiveInfo, targetContent, userProfile) {
            buildString {
                appendLine("Assalam O Alaikum Admin!")
                appendLine("Link Expired or Failed (Pixeldrain, FSL & FSL2 missing after extraction).")
                appendLine()
                append("Content: ${targetContent?.title?.ifBlank { effectiveInfo.formattedTitle } ?: "Unknown"}")
                if ((targetContent?.year ?: 0) > 0) append(" (${targetContent?.year})")
                if (targetContent != null) {
                    appendLine(" [${if (isSeriesContent) "Series" else "Movie"}]")
                } else {
                    appendLine()
                }
                if (effectiveInfo.seasonNumber != null || effectiveInfo.episodeNumber != null) {
                    append("Details: ")
                    if (effectiveInfo.seasonNumber != null) append("Season ${effectiveInfo.seasonNumber}")
                    if (effectiveInfo.episodeNumber != null) {
                        if (effectiveInfo.seasonNumber != null) append(" • ")
                        append("Episode ${effectiveInfo.episodeNumber}")
                        if (effectiveInfo.episodeTitle.isNotBlank()) append(" (${effectiveInfo.episodeTitle})")
                    }
                    appendLine()
                }
                append("Link Name: ${effectiveInfo.linkName.ifBlank { "Stream Link" }}")
                if (effectiveInfo.linkSize.isNotBlank()) append(" (${effectiveInfo.linkSize})")
                appendLine()
                if (!targetContent?.quality.isNullOrBlank()) {
                    appendLine("Quality: ${targetContent?.quality}")
                }
                if (!targetContent?.id.isNullOrBlank()) {
                    appendLine("Content Link: ${com.moviznow.app.util.MovizNowDomains.displayBaseUrl}/${targetContent?.id}")
                }
                if (userProfile != null && !userProfile.isGuest) {
                    val userContact = userProfile.phone.ifBlank { userProfile.email.ifBlank { userProfile.uid } }
                    appendLine("User: ${userProfile.displayName.ifBlank { "User" }} ($userContact)")
                }
            }.trim()
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(if (isLandscape) 10.dp else 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = if (isLandscape) 480.dp else 420.dp)
                    .heightIn(max = (screenHeightDp * 0.90f).dp)
                    .clip(RoundedCornerShape(if (isLandscape) 20.dp else 24.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(
                        1.dp,
                        accentColor.copy(alpha = 0.4f),
                        RoundedCornerShape(if (isLandscape) 20.dp else 24.dp)
                    )
                    .pointerInput(Unit) { detectTapGestures {} }
                    .padding(if (isLandscape) 16.dp else 20.dp)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(if (isLandscape) 10.dp else 12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(errorScrollState)
                        .remoteStepScroll(errorScrollState, focusRequester = primaryBtnRequester)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(accentColor.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    isExactServersMissing -> languageManager.t("Link Expired or Failed")
                                    isNetworkError -> languageManager.t("Connection Failed")
                                    else -> languageManager.t("Extraction Unavailable")
                                },
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold,
                                fontSize = if (isLandscape) 16.sp else 18.sp
                            )
                            Text(
                                text = when {
                                    isExactServersMissing -> languageManager.t("Pixeldrain, FSL & FSL2 servers unavailable")
                                    isNetworkError -> languageManager.t("Internet connection or timeout error")
                                    isCloudflareError -> languageManager.t("Source protection blocked request")
                                    else -> languageManager.t("Backend or source server error")
                                },
                                color = accentColor,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.5.sp
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(32.dp)
                                .tvFocusTarget(
                                    label = languageManager.t("Close"),
                                    category = "DIALOG",
                                    shape = CircleShape,
                                    scaleOnFocus = 1.1f
                                )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Text(
                        text = when {
                            isExactServersMissing -> languageManager.t("This link is expired or failed to extract Pixeldrain, FSL, or FSL2 servers. Please report it to the admin or message the admin directly.")
                            isNetworkError -> languageManager.t("Unable to extract stream links due to an internet connection issue or timeout. Please check your connection and try again.")
                            else -> languageManager.t("Unable to extract stream links because the extraction server or source host could not be reached. Please try again shortly.")
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = if (isLandscape) 12.5.sp else 13.5.sp,
                        lineHeight = if (isLandscape) 17.sp else 19.sp
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = "${languageManager.t("Content")}:",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = buildString {
                                    append(targetContent?.title?.ifBlank { effectiveInfo.formattedTitle } ?: "Unknown")
                                    if ((targetContent?.year ?: 0) > 0) append(" (${targetContent?.year})")
                                    if (targetContent != null) append(" • ${if (isSeriesContent) "Series" else "Movie"}")
                                },
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.End,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (effectiveInfo.seasonNumber != null || effectiveInfo.episodeNumber != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = "${languageManager.t("Details")}:",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = buildString {
                                        if (effectiveInfo.seasonNumber != null) append("Season ${effectiveInfo.seasonNumber}")
                                        if (effectiveInfo.episodeNumber != null) {
                                            if (effectiveInfo.seasonNumber != null) append(" • ")
                                            append("Episode ${effectiveInfo.episodeNumber}")
                                            if (effectiveInfo.episodeTitle.isNotBlank()) append(": ${effectiveInfo.episodeTitle}")
                                        }
                                    },
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.End,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = "${languageManager.t("Link Name")}:",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            val isLightSurface = MaterialTheme.colorScheme.surface.luminance() > 0.5f
                            val emeraldAccent = if (isLightSurface) Emerald700 else Emerald500
                            Text(
                                text = buildString {
                                    append(effectiveInfo.linkName.ifBlank { "Stream Link" })
                                    if (effectiveInfo.linkSize.isNotBlank()) append(" (${effectiveInfo.linkSize})")
                                },
                                color = emeraldAccent,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.End,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    val bannerText = if (isExactServersMissing) {
                        reportFeedbackText ?: if (alreadyReported) {
                            languageManager.t("Broken link reported to admin! You can also message the admin directly below.")
                        } else null
                    } else null
                    val bannerIsError = reportFeedbackIsError && !alreadyReported

                    if (!bannerText.isNullOrBlank()) {
                        val isLightSurface = MaterialTheme.colorScheme.surface.luminance() > 0.5f
                        val bannerColor = if (bannerIsError) Color(0xFFEF4444) else if (isLightSurface) Emerald700 else Emerald500
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(bannerColor.copy(alpha = 0.12f))
                                .border(1.dp, bannerColor.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (bannerIsError) Icons.Default.Warning else Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = bannerColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = bannerText,
                                color = bannerColor,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                lineHeight = 15.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    if (isExactServersMissing) {
                        // 1. Report Admin Button (shown only when Pixeldrain, FSL & FSL2 are confirmed missing)
                        Button(
                            onClick = {
                                if (userProfile == null || userProfile.isGuest || userProfile.uid.isBlank()) {
                                    onDismiss()
                                    onLoginPrompt()
                                    return@Button
                                }
                                if (alreadyReported) {
                                    Toast.makeText(
                                        context,
                                        "You have already reported this link. We are working on it!",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    return@Button
                                }
                                val reportTargetContent = targetContent ?: ContentItem(
                                    id = "",
                                    title = effectiveInfo.formattedTitle.ifBlank { effectiveInfo.linkName.ifBlank { "Content" } },
                                    type = if (isSeriesContent) "series" else "movie"
                                )
                                scope.launch {
                                    isReporting = true
                                    val (ok, msg) = firestoreRepo?.reportBrokenLink(
                                        content = reportTargetContent,
                                        linkId = cleanId.ifBlank { cleanUrl.ifBlank { "unknown" } },
                                        linkName = effectiveInfo.linkName.ifBlank { "Stream Link" },
                                        linkUrl = cleanUrl,
                                        seasonNumber = effectiveInfo.seasonNumber,
                                        episodeNumber = effectiveInfo.episodeNumber
                                    ) ?: (false to "Unable to submit report right now")
                                    isReporting = false
                                    if (ok) {
                                        reportedLocally = true
                                        reportFeedbackIsError = false
                                        reportFeedbackText = msg
                                    } else {
                                        reportFeedbackIsError = true
                                        reportFeedbackText = msg
                                    }
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            },
                            enabled = !isReporting && !alreadyReported,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (alreadyReported) Color(0xFFF59E0B) else Color(0xFFEF4444),
                                contentColor = Color.White,
                                disabledContainerColor = Color(0xFFF59E0B).copy(alpha = 0.25f),
                                disabledContentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = btnHeight)
                                .focusRequester(primaryBtnRequester)
                                .tvFocusTarget(
                                    label = if (alreadyReported) "Already Reported" else "Report Admin",
                                    category = "DIALOG",
                                    actionHint = "OK • Report",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.03f
                                )
                        ) {
                            if (isReporting) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(languageManager.t("Sending Report..."), fontWeight = FontWeight.Bold)
                            } else {
                                Icon(
                                    imageVector = if (alreadyReported) Icons.Default.CheckCircle else Icons.Default.ReportProblem,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (alreadyReported) {
                                        languageManager.t("Already Reported to Admin")
                                    } else {
                                        languageManager.t("Report Admin")
                                    },
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // 2. Message Admin Directly (WhatsApp with SMS fallback)
                        Button(
                            onClick = {
                                val launchedWa = com.moviznow.app.util.ExternalAppLauncher.openWhatsApp(
                                    context = context,
                                    phone = adminPhone,
                                    message = whatsappMessage
                                )
                                if (!launchedWa) {
                                    runCatching {
                                        val smsIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$adminPhone")).apply {
                                            putExtra("sms_body", whatsappMessage)
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(smsIntent)
                                    }.onFailure {
                                        Toast.makeText(context, "Unable to open messaging app", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF25D366),
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = btnHeight)
                                .tvFocusTarget(
                                    label = "Message Admin Directly",
                                    category = "DIALOG",
                                    actionHint = "OK • WhatsApp",
                                    shape = RoundedCornerShape(12.dp),
                                    scaleOnFocus = 1.03f
                                )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Message,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = languageManager.t("Message Admin Directly"),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // 3. Close Button
                    TextButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = if (isLandscape) 36.dp else 40.dp)
                            .let { if (!isExactServersMissing) it.focusRequester(primaryBtnRequester) else it }
                            .tvFocusTarget(
                                label = languageManager.t("Close"),
                                category = "DIALOG",
                                actionHint = "OK • Close",
                                shape = RoundedCornerShape(12.dp),
                                scaleOnFocus = 1.03f
                            )
                    ) {
                        Text(
                            text = languageManager.t("Close"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}
