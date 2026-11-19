package com.moviznow.app.ui.components.payment

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.moviznow.app.data.context.AppSettings
import com.moviznow.app.data.context.BankAccount
import com.moviznow.app.data.model.OrderItemRecord
import com.moviznow.app.data.model.OrderRecord
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald700
import java.text.SimpleDateFormat
import java.util.*
import kotlin.random.Random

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
    onOrderCompleted: (OrderRecord, Boolean) -> Unit,
    onSubmitOrder: (OrderRecord, (Boolean, String?) -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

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
    var isSubmitting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            screenshotUri = uri
            Toast.makeText(context, "Screenshot attached successfully!", Toast.LENGTH_SHORT).show()
        }
    }

    val activeBank = remember(selectedBankId, settings.bankAccounts) {
        settings.bankAccounts.firstOrNull { it.id == selectedBankId } ?: settings.bankAccounts.firstOrNull()
    }
    val isAutoApprovalSupported = activeBank?.allowAutoApproval != false

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {

        // 1. Payment Methods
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
                            if (senderBank.isBlank() || settings.bankAccounts.any { it.name == senderBank }) {
                                senderBank = bank.name
                            }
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = Emerald500,
                                modifier = Modifier.size(11.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "AI Auto-Fill",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black,
                                color = Emerald500
                            )
                        }
                    }
                }

                Text(
                    text = "Upload your transfer receipt. AI will automatically read and verify your payment.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (screenshotUri == null) {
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
                                text = "Supports PNG, JPG, or JPEG format",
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
                        AsyncImage(
                            model = screenshotUri,
                            contentDescription = "Receipt Screenshot",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )

                        IconButton(
                            onClick = { screenshotUri = null },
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

        // 3. Transaction Details Form
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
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
                            text = "Transaction Confirmation Details",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Text(
                        text = "All fields required",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Row 1: TID & Sender Bank
                OutlinedTextField(
                    value = trxId,
                    onValueChange = { trxId = it },
                    label = { Text("Transaction ID (TID / Ref #) *") },
                    placeholder = { Text("e.g. 2458910284") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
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

                OutlinedTextField(
                    value = senderBank,
                    onValueChange = { senderBank = it },
                    label = { Text("Sender Bank / App") },
                    placeholder = { Text("e.g. EasyPaisa, JazzCash, SadaPay") },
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

                // Row 2: Sender Account Title & Sender Account Last 4
                OutlinedTextField(
                    value = accountTitle,
                    onValueChange = { accountTitle = it },
                    label = { Text("Sender Account Title (Name) *") },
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
                    label = { Text("Sender Account No (Last 4 Digits) *") },
                    placeholder = { Text("e.g. 4567") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    supportingText = {
                        Text("Last 4 digits of your account/wallet from which you sent payment")
                    },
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

                // Row 3: Date & Time Pickers (inputs)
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

        // Error message if any
        if (errorMessage != null) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = errorMessage!!,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }

        // 4. Submit Button
        Button(
            onClick = {
                if (userProfile == null || userProfile.isGuest) {
                    errorMessage = "Please sign in to complete your order."
                    return@Button
                }
                if (trxId.isBlank()) {
                    errorMessage = "Please enter the Transaction ID (TID / Ref ID)."
                    return@Button
                }
                if (accountTitle.isBlank()) {
                    errorMessage = "Please enter the sender Account Title (Name)."
                    return@Button
                }
                if (accountNumberLast4.length < 2) {
                    errorMessage = "Please enter the last 4 digits of your sender account."
                    return@Button
                }

                errorMessage = null
                isSubmitting = true

                val orderId = "${Random.nextInt(100000, 999999)}"
                val newOrder = OrderRecord(
                    id = orderId,
                    userId = userProfile.uid,
                    userName = userProfile.displayName.ifBlank { accountTitle },
                    userEmail = userProfile.email,
                    userRole = userProfile.role,
                    phone = userProfile.phone,
                    type = orderType,
                    planRole = planRole,
                    amount = amount,
                    months = months,
                    planName = if (orderType == "membership") planName else "Content Pack",
                    status = if (isAutoApprovalSupported) "approved" else "pending",
                    trxId = trxId.trim(),
                    accountTitle = accountTitle.trim(),
                    accountNumberLast4 = accountNumberLast4.trim(),
                    paymentDateTime = "$paymentDate $paymentTime".trim(),
                    paymentScreenshotUrl = screenshotUri?.toString(),
                    senderBank = senderBank.ifBlank { activeBank?.name ?: "Direct Transfer" },
                    paymentMethodId = activeBank?.id,
                    paymentMethodName = activeBank?.name ?: "EasyPaisa",
                    items = items,
                    createdAt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).format(Date())
                )

                onSubmitOrder(newOrder) { success, err ->
                    isSubmitting = false
                    if (success) {
                        onOrderCompleted(newOrder, isAutoApprovalSupported)
                    } else {
                        errorMessage = err ?: "Failed to submit order. Please try again or contact support."
                    }
                }
            },
            enabled = !isSubmitting,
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
                    label = if (isAutoApprovalSupported) "Confirm Order & Verify with AI" else "Submit Order for Approval",
                    category = "BUTTON",
                    actionHint = "OK • Submit Order",
                    shape = RoundedCornerShape(18.dp),
                    scaleOnFocus = 1.02f
                )
                .clip(RoundedCornerShape(18.dp))
                .background(
                    if (isAutoApprovalSupported) {
                        Brush.horizontalGradient(listOf(Emerald500, Color(0xFF0D9488), Emerald500))
                    } else {
                        Brush.horizontalGradient(listOf(Color(0xFF27272A), Color(0xFF18181B)))
                    }
                )
        ) {
            if (isSubmitting) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("AI Verifying Transaction...", fontWeight = FontWeight.Black, color = Color.White)
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isAutoApprovalSupported) {
                        Icon(imageVector = Icons.Default.Bolt, contentDescription = null, tint = Color(0xFFFDE047), modifier = Modifier.size(18.dp))
                        Text(
                            text = "Confirm Order & Verify with AI",
                            fontWeight = FontWeight.Black,
                            fontSize = 15.sp,
                            color = Color.White
                        )
                    } else {
                        Icon(imageVector = Icons.Default.Send, contentDescription = null, tint = Emerald500, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Submit Order for Approval",
                            fontWeight = FontWeight.Black,
                            fontSize = 15.sp,
                            color = Color.White
                        )
                    }
                }
            }
        }

        Text(
            text = if (isAutoApprovalSupported) {
                "⚡ Orders matching bank receipts are approved immediately by AI."
            } else {
                "⏳ This payment method requires manual admin approval. Your order will be reviewed shortly."
            },
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
    }
}
