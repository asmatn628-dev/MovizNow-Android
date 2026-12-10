package com.moviznow.app.ui.components.payment

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.moviznow.app.data.context.AppSettings
import com.moviznow.app.data.model.OrderItemRecord
import com.moviznow.app.data.model.OrderRecord
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.Emerald500
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Compresses an image Uri to a lightweight JPEG Base64 data URI (<= ~800px, quality 55, fallback 40 if > 140 KB).
 */
private suspend fun compressImageUriToDataUri(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
    try {
        val resolver = context.contentResolver
        // First pass: decode bounds only
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val origW = boundsOpts.outWidth
        val origH = boundsOpts.outHeight
        if (origW <= 0 || origH <= 0) return@withContext null

        val maxDim = 800
        var sampleSize = 1
        while (origW / (sampleSize * 2) >= maxDim && origH / (sampleSize * 2) >= maxDim) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val decoded = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return@withContext null

        val maxSide = max(decoded.width, decoded.height)
        val scaledBitmap = if (maxSide > maxDim) {
            val scale = maxDim.toFloat() / maxSide.toFloat()
            val targetW = (decoded.width * scale).roundToInt().coerceAtLeast(1)
            val targetH = (decoded.height * scale).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
                if (it != decoded) decoded.recycle()
            }
        } else {
            decoded
        }

        val baos = ByteArrayOutputStream()
        scaledBitmap.compress(Bitmap.CompressFormat.JPEG, 55, baos)
        var bytes = baos.toByteArray()

        if (bytes.size > 140 * 1024) {
            baos.reset()
            scaledBitmap.compress(Bitmap.CompressFormat.JPEG, 40, baos)
            bytes = baos.toByteArray()
        }
        scaledBitmap.recycle()

        "data:image/jpeg;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
    } catch (_: Exception) {
        null
    }
}

private fun decodeDataUriBitmap(dataUri: String?): Bitmap? {
    if (dataUri.isNullOrBlank() || !dataUri.startsWith("data:image")) return null
    return try {
        val commaIdx = dataUri.indexOf(',')
        if (commaIdx <= 0) return null
        val base64Part = dataUri.substring(commaIdx + 1)
        val decodedBytes = Base64.decode(base64Part, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(decodedBytes, 0, decodedBytes.size)
    } catch (_: Exception) {
        null
    }
}

@Composable
fun PaymentVerificationForm(
    orderType: String, // "membership" or "content"
    amount: Int,
    userProfile: UserProfile?,
    settings: AppSettings,
    planName: String = "",
    planRole: String = "vip",
    months: Int = 1,
    items: List<OrderItemRecord> = emptyList(),
    onOrderCompleted: (OrderRecord) -> Unit,
    onSubmitOrder: (OrderRecord, (Boolean, String?) -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Current Date and Time
    val now = remember { Calendar.getInstance() }
    val initialDate = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(now.time) }
    val initialTime = remember { SimpleDateFormat("HH:mm", Locale.US).format(now.time) }

    // Form Fields
    var trxId by remember { mutableStateOf("") }
    var accountTitle by remember { mutableStateOf(userProfile?.displayName.orEmpty()) }
    var accountNumberLast4 by remember { mutableStateOf("") }
    var paymentDate by remember { mutableStateOf(initialDate) }
    var paymentTime by remember { mutableStateOf(initialTime) }
    var senderBank by remember { mutableStateOf("") }
    var selectedBankId by remember { mutableStateOf(settings.bankAccounts.firstOrNull()?.id) }

    // Screenshot state
    var screenshotUri by remember { mutableStateOf<Uri?>(null) }
    var compressedScreenshotData by remember { mutableStateOf<String?>(null) }
    var isCompressingScreenshot by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            screenshotUri = uri
            isCompressingScreenshot = true
            errorMessage = null
            scope.launch {
                val compressed = compressImageUriToDataUri(context, uri)
                isCompressingScreenshot = false
                if (compressed != null) {
                    compressedScreenshotData = compressed
                    Toast.makeText(context, "Screenshot compressed & attached!", Toast.LENGTH_SHORT).show()
                } else {
                    screenshotUri = null
                    compressedScreenshotData = null
                    errorMessage = "Could not process selected screenshot. Please choose a valid PNG or JPG image."
                }
            }
        }
    }

    val activeBank = remember(selectedBankId, settings.bankAccounts) {
        settings.bankAccounts.firstOrNull { it.id == selectedBankId } ?: settings.bankAccounts.firstOrNull()
    }

    val previewBitmap = remember(compressedScreenshotData) {
        decodeDataUriBitmap(compressedScreenshotData)
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {

        // 1. Official Receiver Accounts
        if (settings.isPaymentEnabled) {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                imageVector = Icons.Default.CreditCard,
                                contentDescription = null,
                                tint = Emerald500,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Send Payment To",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        Surface(
                            shape = CircleShape,
                            color = Emerald500.copy(alpha = 0.15f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Emerald500.copy(alpha = 0.3f))
                        ) {
                            Text(
                                text = "Rs. %,d".format(amount),
                                fontWeight = FontWeight.Black,
                                fontSize = 12.sp,
                                color = Emerald500,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Text(
                        text = "Transfer the exact amount to any of our official accounts below:",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    PaymentMethods(
                        settings = settings,
                        selectedBankId = selectedBankId,
                        onSelectBank = { bank ->
                            selectedBankId = bank.id
                        }
                    )
                }
            }
        }

        // 2. Payment Screenshot Upload
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            imageVector = Icons.Default.Image,
                            contentDescription = null,
                            tint = Emerald500,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Payment Screenshot",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Surface(
                        shape = CircleShape,
                        color = Emerald500.copy(alpha = 0.15f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Emerald500.copy(alpha = 0.3f))
                    ) {
                        Text(
                            text = "Screenshot or TID Required",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            color = Emerald500,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                Text(
                    text = "Upload your payment receipt screenshot (automatically compressed and removed after order approval or decline).",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (isCompressingScreenshot) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(color = Emerald500, modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                            Text("Compressing screenshot...", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else if (compressedScreenshotData == null && screenshotUri == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusTarget(
                                label = "Upload Payment Screenshot",
                                category = "BUTTON",
                                actionHint = "OK • Upload",
                                shape = RoundedCornerShape(16.dp),
                                scaleOnFocus = 1.02f
                            )
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            .border(
                                width = 1.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clickable {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(Emerald500.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CloudUpload,
                                    contentDescription = null,
                                    tint = Emerald500,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            Text(
                                text = "Tap to Upload Screenshot",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Attaching screenshot makes all other fields optional",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black)
                    ) {
                        if (previewBitmap != null) {
                            Image(
                                bitmap = previewBitmap.asImageBitmap(),
                                contentDescription = "Receipt Screenshot",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else if (screenshotUri != null) {
                            AsyncImage(
                                model = screenshotUri,
                                contentDescription = "Receipt Screenshot",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Emerald500.copy(alpha = 0.9f),
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(8.dp)
                        ) {
                            Text(
                                text = "Ready",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }

                        IconButton(
                            onClick = {
                                screenshotUri = null
                                compressedScreenshotData = null
                            },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                                .size(32.dp)
                                .tvFocusTarget(
                                    label = "Remove Screenshot",
                                    category = "BUTTON",
                                    actionHint = "OK • Remove",
                                    shape = CircleShape
                                )
                                .background(Color.Black.copy(alpha = 0.7f), CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Remove screenshot",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        // 3. Payment Details Form
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                val hasScreenshotAttached = !compressedScreenshotData.isNullOrBlank()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            imageVector = Icons.Default.Tag,
                            contentDescription = null,
                            tint = Emerald500,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Payment Details",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Text(
                        text = if (hasScreenshotAttached) "Optional (Screenshot attached)" else "* Required if no screenshot",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Emerald500
                    )
                }

                // Sender Bank (Required only when no screenshot is attached)
                OutlinedTextField(
                    value = senderBank,
                    onValueChange = {
                        senderBank = it
                        errorMessage = null
                    },
                    label = { Text(if (hasScreenshotAttached) "Sender Bank / App (Optional)" else "Sender Bank / App * (Required)") },
                    placeholder = { Text("e.g. EasyPaisa, JazzCash, SadaPay, HBL") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvFocusTarget(
                            label = "Sender Bank / App",
                            category = "INPUT",
                            actionHint = "OK • Edit",
                            shape = RoundedCornerShape(14.dp),
                            scaleOnFocus = 1.01f
                        )
                )

                // Transaction ID (Required only when no screenshot is attached)
                OutlinedTextField(
                    value = trxId,
                    onValueChange = {
                        trxId = it
                        errorMessage = null
                    },
                    label = { Text(if (hasScreenshotAttached) "Transaction ID (Optional)" else "Transaction ID (TID / Ref #) *") },
                    placeholder = { Text(if (hasScreenshotAttached) "e.g. 2458910284 (Optional)" else "e.g. 2458910284 (Required if no screenshot)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    supportingText = {
                        Text(
                            if (hasScreenshotAttached) "Screenshot attached — no other fields are required."
                            else "Provide Sender Bank & Transaction ID, or upload a Payment Screenshot above."
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvFocusTarget(
                            label = "Transaction ID",
                            category = "INPUT",
                            actionHint = "OK • Edit",
                            shape = RoundedCornerShape(14.dp),
                            scaleOnFocus = 1.01f
                        )
                )

                // Optional Helper Fields: Sender Account Title & Last 4 Digits
                OutlinedTextField(
                    value = accountTitle,
                    onValueChange = { accountTitle = it },
                    label = { Text("Sender Account Title (Optional)") },
                    placeholder = { Text("e.g. Muhammad Ali") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvFocusTarget(
                            label = "Sender Account Title",
                            category = "INPUT",
                            actionHint = "OK • Edit",
                            shape = RoundedCornerShape(14.dp),
                            scaleOnFocus = 1.01f
                        )
                )

                OutlinedTextField(
                    value = accountNumberLast4,
                    onValueChange = {
                        accountNumberLast4 = it.filter { ch -> ch.isDigit() }.take(4)
                    },
                    label = { Text("Sender Account Last 4 Digits (Optional)") },
                    placeholder = { Text("e.g. 4567") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvFocusTarget(
                            label = "Sender Account Last 4 Digits",
                            category = "INPUT",
                            actionHint = "OK • Edit",
                            shape = RoundedCornerShape(14.dp),
                            scaleOnFocus = 1.01f
                        )
                )

                // Date & Time
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = paymentDate,
                        onValueChange = { paymentDate = it },
                        label = { Text("Payment Date") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .tvFocusTarget(
                                label = "Payment Date",
                                category = "INPUT",
                                actionHint = "OK • Edit",
                                shape = RoundedCornerShape(14.dp),
                                scaleOnFocus = 1.01f
                            )
                    )

                    OutlinedTextField(
                        value = paymentTime,
                        onValueChange = { paymentTime = it },
                        label = { Text("Payment Time") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .tvFocusTarget(
                                label = "Payment Time",
                                category = "INPUT",
                                actionHint = "OK • Edit",
                                shape = RoundedCornerShape(14.dp),
                                scaleOnFocus = 1.01f
                            )
                    )
                }
            }
        }

        // Validation / Submission Error Banner
        if (errorMessage != null) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .size(18.dp)
                            .padding(top = 2.dp)
                    )
                    Text(
                        text = errorMessage!!,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }

        // 4. Confirm Order Button
        Button(
            onClick = {
                if (userProfile == null || userProfile.isGuest) {
                    errorMessage = "Please sign in to complete your order."
                    return@Button
                }
                if (isCompressingScreenshot) {
                    errorMessage = "Please wait while your screenshot finishes compressing."
                    return@Button
                }

                val cleanSenderBank = senderBank.trim()
                val cleanTrxId = trxId.trim()
                val hasScreenshot = !compressedScreenshotData.isNullOrBlank()

                val missingList = mutableListOf<String>()
                if (!hasScreenshot) {
                    if (cleanSenderBank.isBlank()) {
                        missingList.add("• Sender Bank / App is required when no screenshot is uploaded.")
                    }
                    if (cleanTrxId.isBlank()) {
                        missingList.add("• Payment Screenshot OR Transaction ID (TID) — at least one is mandatory.")
                    }
                }

                if (missingList.isNotEmpty()) {
                    errorMessage = "Please complete all mandatory details before confirming:\n" + missingList.joinToString("\n")
                    return@Button
                }

                // Enforce pending order limits before submitting:
                // - Membership: max 1 pending order at a time
                // - Content: max 3 pending orders at a time
                val normalizedType = if (orderType.equals("content", ignoreCase = true)) "content" else "membership"
                if (normalizedType == "membership") {
                    val pendingMembershipCount = userProfile.orders.count {
                        it.status.equals("pending", ignoreCase = true) && it.type.equals("membership", ignoreCase = true)
                    }
                    if (pendingMembershipCount >= 1) {
                        errorMessage = "You already have a pending membership order. Only 1 pending membership order can be placed at a time until it is approved, declined, or cancelled."
                        return@Button
                    }
                } else {
                    val pendingContentCount = userProfile.orders.count {
                        it.status.equals("pending", ignoreCase = true) && it.type.equals("content", ignoreCase = true)
                    }
                    if (pendingContentCount >= 3) {
                        errorMessage = "You already have 3 pending content orders. You can place up to 3 pending content orders at a time until an existing order is approved, declined, or cancelled."
                        return@Button
                    }
                }

                errorMessage = null
                isSubmitting = true

                val orderId = "${Random.nextInt(100000, 999999)}"
                val newOrder = OrderRecord(
                    id = orderId,
                    userId = userProfile.uid,
                    userName = userProfile.displayName.ifBlank { accountTitle.trim() },
                    userEmail = userProfile.email,
                    userRole = userProfile.role,
                    phone = userProfile.phone,
                    type = normalizedType,
                    planRole = planRole,
                    amount = amount,
                    months = months,
                    planName = if (normalizedType == "membership") planName else "Content Pack",
                    status = "pending",
                    trxId = cleanTrxId,
                    accountTitle = accountTitle.trim(),
                    accountNumberLast4 = accountNumberLast4.trim(),
                    paymentDateTime = "$paymentDate $paymentTime".trim(),
                    paymentScreenshotUrl = compressedScreenshotData,
                    senderBank = cleanSenderBank,
                    paymentMethodId = activeBank?.id,
                    paymentMethodName = activeBank?.name.orEmpty(),
                    items = items,
                    createdAt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).format(Date())
                )

                onSubmitOrder(newOrder) { success, err ->
                    isSubmitting = false
                    if (success) {
                        onOrderCompleted(newOrder)
                    } else {
                        errorMessage = err ?: "Failed to submit order. Please try again."
                    }
                }
            },
            enabled = !isSubmitting && !isCompressingScreenshot,
            shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.Transparent,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant
            ),
            contentPadding = PaddingValues(),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .tvFocusTarget(
                    label = "Confirm Order",
                    category = "BUTTON",
                    actionHint = "OK • Confirm Order",
                    shape = RoundedCornerShape(18.dp),
                    scaleOnFocus = 1.02f
                )
                .clip(RoundedCornerShape(18.dp))
                .background(Brush.horizontalGradient(listOf(Emerald500, Color(0xFF0D9488), Emerald500)))
        ) {
            if (isSubmitting) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Submitting Order...", fontWeight = FontWeight.Black, color = Color.White)
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(imageVector = Icons.Default.Send, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Text(
                        text = "Confirm Order",
                        fontWeight = FontWeight.Black,
                        fontSize = 15.sp,
                        color = Color.White
                    )
                }
            }
        }

        Text(
            text = "⏳ Your order will be reviewed manually by Admin. Payment screenshots are automatically deleted once your order is approved or declined.",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
    }
}
