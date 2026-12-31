package com.moviznow.app.ui.components.payment

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.moviznow.app.data.context.AppSettings
import com.moviznow.app.data.model.OrderRecord
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.util.ChunkMetaUtils
import com.moviznow.app.ui.components.AnimatedModalDialog
import com.moviznow.app.ui.components.ModalAnimationStyle
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import androidx.compose.ui.graphics.luminance
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald600
import com.moviznow.app.ui.theme.Emerald700
import kotlinx.coroutines.delay

private fun formatPlayStateShort(state: String?): String {
    val clean = state?.trim()?.uppercase(java.util.Locale.US).orEmpty()
    if (clean.isBlank()) return "UNKNOWN"
    return clean.removePrefix("SUBSCRIPTION_STATE_").replace('_', ' ')
}

private fun buildPlaySubOrderRecord(userProfile: UserProfile?): OrderRecord? {
    val ps = userProfile?.playSub ?: return null
    if (ps.isEmpty()) return null

    val rawOid = (ps["oid"] ?: ps["orderId"])?.toString()?.trim().orEmpty()
    val loid = (ps["loid"] ?: ps["latestOrderId"])?.toString()?.trim().orEmpty()
    val pid = (ps["pid"] ?: ps["productId"])?.toString()?.trim().orEmpty()
    val bpid = (ps["bpid"] ?: ps["basePlanId"])?.toString()?.trim().orEmpty()
    val plid = (ps["plid"] ?: ps["planId"])?.toString()?.trim().orEmpty()
    val th = (ps["th"] ?: ps["tokenHash"])?.toString()?.trim().orEmpty()
    if (rawOid.isBlank() && loid.isBlank() && pid.isBlank() && th.isBlank()) return null

    val oid = rawOid.ifBlank {
        if (loid.isNotBlank()) "GP_${loid.filter { it.isDigit() }.takeLast(6).padStart(6, '0')}" else "GP_PLAY"
    }
    val st = (ps["st"] ?: ps["state"])?.toString()?.trim().orEmpty()
        .ifBlank { "SUBSCRIPTION_STATE_UNSPECIFIED" }
    val isTest = (ps["tst"] as? Boolean) == true || (ps["isTestPurchase"] as? Boolean) == true
    val rawUpdated = (ps["u"] ?: ps["updatedAt"])?.toString()?.trim().orEmpty()
    val rawExp = (ps["exp"] ?: ps["expiryTime"])?.toString()?.trim().orEmpty()
    val rawCreated = (ps["cr"] ?: ps["createdAt"])?.toString()?.trim().orEmpty()
        .ifBlank { rawUpdated }
        .ifBlank { rawExp }

    val hint = "$plid $bpid $pid".lowercase(java.util.Locale.US)
    val planRole = if (hint.contains("basic")) "basic" else "vip"
    val months = when {
        Regex("(^|[_-])2y\\b").containsMatchIn(hint) || hint.contains("2year") -> 24
        Regex("(^|[_-])1y").containsMatchIn(hint) || hint.contains("1year") -> 12
        Regex("(^|[_-])6m").containsMatchIn(hint) -> 6
        Regex("(^|[_-])3m").containsMatchIn(hint) -> 3
        Regex("(^|[_-])1m").containsMatchIn(hint) -> 1
        else -> {
            Regex("(\\d+)\\s*y").find(hint)?.groupValues?.getOrNull(1)?.toIntOrNull()?.times(12)
                ?: Regex("(\\d+)\\s*m").find(hint)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: 1
        }
    }.coerceAtLeast(1)

    val roleLabel = if (planRole == "basic") "Basic" else "VIP"
    val planName = "$roleLabel ($months Month${if (months > 1) "s" else ""}) • Google Play"

    val stateUpper = st.uppercase(java.util.Locale.US)
    val orderStatus = when (stateUpper) {
        "SUBSCRIPTION_STATE_PENDING" -> "pending"
        "SUBSCRIPTION_STATE_REVOKED", "SUBSCRIPTION_STATE_PENDING_PURCHASE_CANCELED" -> "declined"
        else -> "approved"
    }

    val senderBank = buildString {
        append("Google Play")
        if (bpid.isNotBlank()) append(" • $bpid")
        if (isTest) append(" (Test)")
    }

    return OrderRecord(
        id = oid,
        userId = userProfile.uid,
        userName = userProfile.displayName,
        userEmail = userProfile.email,
        userRole = userProfile.role,
        type = "membership",
        planRole = planRole,
        amount = 0,
        months = months,
        planName = planName,
        status = orderStatus,
        trxId = loid.ifBlank { th.take(16) },
        senderBank = senderBank,
        scrnsht = "no",
        items = emptyList(),
        createdAt = rawCreated,
        isPlayOrder = true,
        playSub = ps
    )
}

@Composable
fun PreviousOrders(
    orders: List<OrderRecord>,
    userProfile: UserProfile?,
    settings: AppSettings,
    onCancelOrder: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val sortedOrders = remember(orders, userProfile?.playSub) {
        val playOrder = buildPlaySubOrderRecord(userProfile)
        val ps = userProfile?.playSub
        val loid = (ps?.get("loid") ?: ps?.get("latestOrderId"))?.toString()?.trim().orEmpty()
        val dedupedManual = if (playOrder == null) {
            orders
        } else {
            orders.filterNot { o ->
                o.id == playOrder.id || (loid.isNotBlank() && (o.id == "GP_$loid" || o.id == loid))
            }
        }
        val combined = if (playOrder != null) listOf(playOrder) + dedupedManual else dedupedManual
        combined.sortedByDescending { ChunkMetaUtils.parseVersionTime(it.createdAt) }
    }
    if (sortedOrders.isEmpty()) return

    val catalogTitleMap = remember {
        (context.applicationContext as? com.moviznow.app.MovizNowApp)
            ?.catalogRepository
            ?.contentItems
            ?.value
            ?.associate { it.id to it.title }
            ?: emptyMap()
    }
    var expandedOrderId by remember { mutableStateOf<String?>(null) }
    var orderToCancel by remember { mutableStateOf<String?>(null) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Inventory2,
                contentDescription = null,
                tint = Emerald500,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = "Previous Orders",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        sortedOrders.forEach { order ->
            val isExpanded = expandedOrderId == order.id

            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusTarget(
                                label = if (order.isPlayOrder) {
                                    "Order #${order.id} - Google Play"
                                } else {
                                    "Order #${order.id} - Rs. ${order.amount}"
                                },
                                category = "ORDER",
                                actionHint = "OK • Toggle Details",
                                shape = RoundedCornerShape(16.dp),
                                scaleOnFocus = 1.01f
                            )
                            .clickable {
                                expandedOrderId = if (isExpanded) null else order.id
                            }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val isDarkOrder = MaterialTheme.colorScheme.background.luminance() < 0.5f
                        val emeraldLabelOrder = if (isDarkOrder) Emerald500 else Emerald700
                        val emeraldIconOrder = if (isDarkOrder) Emerald500 else Emerald600

                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = "#${order.id}",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (order.isPlayOrder) {
                                val isTest = (order.playSub?.get("tst") as? Boolean) == true ||
                                    (order.playSub?.get("isTestPurchase") as? Boolean) == true
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = Emerald500.copy(alpha = 0.15f)
                                    ) {
                                        Text(
                                            text = "Google Play",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = emeraldLabelOrder,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                    if (isTest) {
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = Color(0xFFF59E0B).copy(alpha = 0.18f)
                                        ) {
                                            Text(
                                                text = "TEST",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = if (isDarkOrder) Color(0xFFF59E0B) else Color(0xFFB45309),
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            } else {
                                Text(
                                    text = "Rs. %,d".format(order.amount),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = emeraldLabelOrder
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (order.status == "pending") {
                                // WhatsApp Admin ping button (manual orders only)
                                if (!order.isPlayOrder && settings.isAdminContactEnabled) {
                                    IconButton(
                                        onClick = {
                                            val phone = (settings.supportNumber.ifBlank { "03416286423" }).replace("+", "").replace("-", "")
                                            val itemsDesc = if (order.type == "content") {
                                                order.items.joinToString(", ") { itm ->
                                                    itm.title.ifBlank { catalogTitleMap[itm.contentId] ?: itm.contentId }
                                                }
                                            } else {
                                                "${order.planName}${if (order.months > 0) " (${order.months} Month(s))" else ""}"
                                            }
                                            val msg = "Assalam O Alaikum! Admin,\n\nName: ${userProfile?.displayName ?: "User"}\nEmail: ${userProfile?.email ?: "N/A"}\nOrder ID: #${order.id}\nItems/Plan: $itemsDesc\nTotal Amount: Rs ${order.amount}\n\nPlease verify and approve my order."
                                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                                data = Uri.parse("https://wa.me/$phone?text=${Uri.encode(msg)}")
                                            }
                                            context.startActivity(intent)
                                        },
                                        modifier = Modifier
                                            .size(32.dp)
                                            .tvFocusTarget(
                                                label = "Contact Admin on WhatsApp",
                                                category = "BUTTON",
                                                actionHint = "OK • WhatsApp",
                                                shape = CircleShape
                                            )
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Send,
                                            contentDescription = "Contact Admin on WhatsApp",
                                            tint = Color(0xFF25D366),
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }

                                // Cancel button (manual orders only)
                                if (!order.isPlayOrder) {
                                    IconButton(
                                        onClick = { orderToCancel = order.id },
                                        modifier = Modifier
                                            .size(32.dp)
                                            .tvFocusTarget(
                                                label = "Cancel Order #${order.id}",
                                                category = "BUTTON",
                                                actionHint = "OK • Cancel",
                                                shape = CircleShape
                                            )
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Cancel Order",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }

                                Surface(
                                    shape = CircleShape,
                                    color = Color(0xFFF59E0B).copy(alpha = 0.15f)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Schedule,
                                            contentDescription = null,
                                            tint = Color(0xFFF59E0B),
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            text = "Pending",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFFF59E0B)
                                        )
                                    }
                                }
                            } else if (order.status == "approved") {
                                Surface(
                                    shape = CircleShape,
                                    color = Emerald500.copy(alpha = 0.15f)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            tint = emeraldIconOrder,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            text = "Approved",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = emeraldLabelOrder
                                        )
                                    }
                                }
                            } else if (order.status == "declined") {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.15f)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Cancel,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            text = "Declined",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            } else {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                                ) {
                                    Text(
                                        text = "Cancelled",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            Icon(
                                imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    // Expanded Details
                    AnimatedVisibility(visible = isExpanded) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
                                    shape = RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp)
                                )
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (order.isPlayOrder && order.playSub != null) {
                                val ps = order.playSub
                                val stateRaw = (ps["st"] ?: ps["state"])?.toString()
                                val autoRenew = (ps["ar"] as? Boolean) ?: (ps["autoRenew"] as? Boolean) ?: false
                                val expRaw = (ps["exp"] ?: ps["expiryTime"])?.toString()?.trim().orEmpty()
                                val loidRaw = (ps["loid"] ?: ps["latestOrderId"])?.toString()?.trim().orEmpty()

                                Text(
                                    text = "Type: Google Play Subscription",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Plan: ${order.planName}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Play State: ${formatPlayStateShort(stateRaw)}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Auto-Renew: ${if (autoRenew) "Enabled" else "Off"}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (expRaw.isNotBlank()) {
                                    Text(
                                        text = "Expiry: ${ChunkMetaUtils.formatLocalDateTime(expRaw)}",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (loidRaw.isNotBlank()) {
                                    Text(
                                        text = "Play Order ID: $loidRaw",
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            } else {
                                Text(
                                    text = "Type: ${if (order.type == "membership") "Membership Top Up" else "Content Purchase"}",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                if (order.type == "membership") {
                                    Text(
                                        text = "Plan: ${order.planName}",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }

                                if (order.type == "content" && order.items.isNotEmpty()) {
                                    Text(
                                        text = "Items:",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    order.items.forEach { item ->
                                        val resolvedTitle = item.title.ifBlank { catalogTitleMap[item.contentId] ?: item.contentId }
                                        val seasonSuffix = when {
                                            item.seasonNumber != null -> " (Season ${item.seasonNumber})"
                                            !item.seasonId.isNullOrBlank() -> " (${item.seasonId.replace("_", " ").uppercase()})"
                                            else -> ""
                                        }
                                        Text(
                                            text = "• $resolvedTitle$seasonSuffix",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(start = 8.dp)
                                        )
                                    }
                                }

                                if (order.senderBank.isNotBlank()) {
                                    Text(
                                        text = "Bank: ${order.senderBank}",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                if (order.trxId.isNotBlank()) {
                                    Text(
                                        text = "Trx ID: ${order.trxId}",
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                if (order.scrnsht == "yes" || !order.paymentScreenshotUrl.isNullOrBlank()) {
                                    val isDarkSc = MaterialTheme.colorScheme.background.luminance() < 0.5f
                                    Text(
                                        text = "Screenshot: Attached",
                                        fontSize = 11.sp,
                                        color = if (isDarkSc) Emerald500 else Emerald700
                                    )
                                }
                            }

                            if (order.createdAt.isNotBlank()) {
                                Text(
                                    text = "Date: ${ChunkMetaUtils.formatLocalDateTime(order.createdAt)}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Cancel Confirmation Dialog
    AnimatedModalDialog(
        visible = orderToCancel != null,
        onDismissRequest = { orderToCancel = null },
        style = ModalAnimationStyle.CONTAINER,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val configuration = LocalConfiguration.current
        val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ||
            configuration.screenWidthDp > configuration.screenHeightDp
        val screenHeightDp = configuration.screenHeightDp.coerceAtLeast(300)
        val btnHeight = if (isLandscape) (screenHeightDp * 0.105f).coerceIn(36f, 42f).dp else 44.dp
        val cancelScrollState = rememberScrollState()
        val keepBtnRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            delay(80)
            try { keepBtnRequester.requestFocus() } catch (_: Exception) {}
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(if (isLandscape) 12.dp else 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(if (isLandscape) 20.dp else 24.dp),
                color = MaterialTheme.colorScheme.surface,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                tonalElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = if (isLandscape) 460.dp else 400.dp)
                    .heightIn(max = (screenHeightDp * 0.88f).dp)
                    .clickable(enabled = false) {}
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(cancelScrollState)
                        .remoteStepScroll(cancelScrollState, focusRequester = keepBtnRequester)
                        .padding(if (isLandscape) 16.dp else 22.dp),
                    verticalArrangement = Arrangement.spacedBy(if (isLandscape) 10.dp else 14.dp)
                ) {
                    Text(
                        text = "Cancel Order",
                        style = if (isLandscape) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Are you sure you want to cancel this pending order?",
                        fontSize = if (isLandscape) 13.sp else 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = { orderToCancel = null },
                            modifier = Modifier
                                .heightIn(min = btnHeight)
                                .focusRequester(keepBtnRequester)
                                .tvFocusTarget(
                                    label = "Keep Order",
                                    category = "BUTTON",
                                    actionHint = "OK • Keep",
                                    shape = RoundedCornerShape(10.dp)
                                )
                        ) {
                            Text("Keep Order")
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        TextButton(
                            onClick = {
                                val id = orderToCancel
                                orderToCancel = null
                                if (id != null) onCancelOrder(id)
                            },
                            modifier = Modifier
                                .heightIn(min = btnHeight)
                                .tvFocusTarget(
                                    label = "Confirm Cancel Order",
                                    category = "BUTTON",
                                    actionHint = "OK • Cancel Order",
                                    shape = RoundedCornerShape(10.dp)
                                )
                        ) {
                            Text("Cancel Order", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
