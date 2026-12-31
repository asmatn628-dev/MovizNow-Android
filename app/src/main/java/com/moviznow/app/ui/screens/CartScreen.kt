package com.moviznow.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviznow.app.BuildConfig
import com.moviznow.app.data.context.AppSettings
import com.moviznow.app.data.model.OrderItemRecord
import com.moviznow.app.data.model.OrderRecord
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.ui.components.payment.PaymentVerificationForm
import com.moviznow.app.ui.components.payment.PreviousOrders
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import androidx.compose.ui.graphics.luminance
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald600
import com.moviznow.app.ui.theme.Emerald700

@Composable
fun CartScreen(
    userProfile: UserProfile?,
    settings: AppSettings,
    cartItems: List<OrderItemRecord> = emptyList(),
    onRemoveItem: (OrderItemRecord) -> Unit = {},
    onClearCart: () -> Unit = {},
    onBackClick: () -> Unit = {},
    onBrowseContent: () -> Unit = {},
    onSubmitOrder: (OrderRecord, (Boolean, String?) -> Unit) -> Unit = { _, _ -> },
    onCancelOrder: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val emeraldBtnBg = if (isDark) Emerald500 else Emerald600
    val emeraldBtnFg = if (isDark) Color.Black else Color.White
    val emeraldLabel = if (isDark) Emerald500 else Emerald700
    val emeraldIcon = if (isDark) Emerald500 else Emerald600
    var completedOrder by remember { mutableStateOf<OrderRecord?>(null) }

    val pendingContentOrders = remember(userProfile?.orders) {
        userProfile?.orders.orEmpty().filter {
            it.status.equals("pending", ignoreCase = true) && it.type.equals("content", ignoreCase = true)
        }
    }
    val hasReachedPendingContentLimit = pendingContentOrders.size >= 3

    // Immediately dismiss the "Order Submitted" banner if the order is cancelled or no longer pending
    LaunchedEffect(userProfile?.orders, completedOrder?.id) {
        val currentCompletedId = completedOrder?.id ?: return@LaunchedEffect
        val matched = userProfile?.orders.orEmpty().firstOrNull { it.id == currentCompletedId }
        if (matched != null && !matched.status.equals("pending", ignoreCase = true)) {
            completedOrder = null
        }
    }

    val totalPrice = remember(cartItems) {
        if (cartItems.isNotEmpty()) cartItems.sumOf { it.price } else 0
    }

    Scaffold(
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        IconButton(
                            onClick = onBackClick,
                            modifier = Modifier.tvFocusTarget(label = "Back", shape = CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Brush.linearGradient(listOf(Emerald500, Color(0xFF0D9488)))),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.ShoppingCart,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        Text(
                            text = "Your Cart",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
        modifier = modifier.fillMaxSize()
    ) { innerPadding ->
        val listState = rememberLazyListState()
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
                .remoteStepScroll(listState = listState, stepDp = 180.dp, isReadingPage = false),
            contentPadding = PaddingValues(top = 16.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Top Banner
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    Color(0xFF059669),
                                    Color(0xFF0D9488),
                                    Color(0xFF0E7490)
                                )
                            )
                        )
                        .padding(20.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(
                                shape = CircleShape,
                                color = Color.White.copy(alpha = 0.18f)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ShoppingBag,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "CHECKOUT ITEMS",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Black,
                                        color = Color.White
                                    )
                                }
                            }

                            Text(
                                text = "Complete Your Order",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Black,
                                color = Color.White
                            )

                            Text(
                                text = "Review your selected movies and series seasons before confirming your payment.",
                                fontSize = 12.sp,
                                color = Color.White.copy(alpha = 0.9f)
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color.White.copy(alpha = 0.15f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.25f))
                        ) {
                            Text(
                                text = "${cartItems.size} ${if (cartItems.size == 1) "Item" else "Items"}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            // 2. Order Submitted Card (Pending Manual Admin Approval)
            if (completedOrder != null) {
                item {
                    LaunchedEffect(completedOrder?.id) {
                        listState.animateScrollToItem(0)
                    }
                    Card(
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFF59E0B).copy(alpha = 0.12f)),
                        border = androidx.compose.foundation.BorderStroke(2.dp, Color(0xFFF59E0B).copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFF59E0B)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Schedule,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(32.dp)
                                )
                            }

                            Surface(shape = CircleShape, color = Color(0xFFF59E0B).copy(alpha = 0.2f)) {
                                Text(
                                    text = "⏳ PENDING ADMIN APPROVAL",
                                    fontWeight = FontWeight.Black,
                                    fontSize = 10.sp,
                                    color = Color(0xFFD97706),
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                )
                            }

                            Text(
                                text = "Order #${completedOrder!!.id} Submitted!",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            Text(
                                text = "Your payment proof has been sent to the Admin. You will get access as soon as your order is verified.",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )

                            Button(
                                onClick = onBrowseContent,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = emeraldBtnBg,
                                    contentColor = emeraldBtnFg
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvFocusTarget(
                                        label = "Start Watching Now",
                                        category = "BUTTON",
                                        actionHint = "OK • Watch",
                                        shape = RoundedCornerShape(14.dp),
                                        scaleOnFocus = 1.02f
                                    )
                            ) {
                                Text("Start Watching Now 🍿", fontWeight = FontWeight.Black)
                            }
                        }
                    }
                }
            }

            // 3. Cart Items List Card
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (cartItems.isNotEmpty()) {
                            cartItems.forEach { item ->
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(40.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(Emerald500.copy(alpha = 0.15f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = if (item.type == "season") Icons.Default.Tv else Icons.Default.Movie,
                                                    contentDescription = null,
                                                    tint = emeraldIcon,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }

                                            Column {
                                                Text(
                                                    text = item.title,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 13.sp,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    text = if (item.type == "season") "Season ${item.seasonNumber ?: 1} (PKR ${item.price})" else "Movie (PKR ${item.price})",
                                                    fontSize = 11.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }

                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(
                                                text = "Rs. %,d".format(item.price),
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 13.sp,
                                                color = emeraldLabel
                                            )
                                            IconButton(
                                                onClick = { onRemoveItem(item) },
                                                modifier = Modifier
                                                    .size(32.dp)
                                                    .tvFocusTarget(
                                                        label = "Remove ${item.title}",
                                                        category = "BUTTON",
                                                        actionHint = "OK • Remove",
                                                        shape = CircleShape
                                                    )
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.DeleteOutline,
                                                    contentDescription = "Remove",
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Total Amount",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Rs. %,d".format(totalPrice),
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Black,
                                    color = emeraldLabel
                                )
                            }
                        } else {
                            // Empty Cart State
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ShoppingBag,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }

                                Text(
                                    text = "Your cart is empty",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )

                                Text(
                                    text = "Add Movies and Series from home page or pay per title on WhatsApp.",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 24.dp)
                                )

                                Spacer(modifier = Modifier.height(6.dp))

                                Button(
                                    onClick = onBrowseContent,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = emeraldBtnBg,
                                        contentColor = emeraldBtnFg
                                    ),
                                    modifier = Modifier.tvFocusTarget(
                                        label = "Browse Content",
                                        category = "BUTTON",
                                        actionHint = "OK • Browse",
                                        shape = RoundedCornerShape(12.dp),
                                        scaleOnFocus = 1.02f
                                    )
                                ) {
                                    Text("Browse Content", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            // 4. Pending Content Order Limit Banner (max 3 pending content orders)
            if (hasReachedPendingContentLimit) {
                item {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFF59E0B).copy(alpha = 0.12f)),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = null,
                                tint = Color(0xFFF59E0B),
                                modifier = Modifier.size(24.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Pending Content Order Limit Reached (${pendingContentOrders.size}/3)",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = Color(0xFFF59E0B)
                                )
                                Text(
                                    text = "You can place up to 3 pending content orders at a time. Wait for approval/decline or cancel one in Previous Orders below to place a new order.",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // 5. Payment Verification Form (hidden on strict Play Store builds for Payments policy compliance)
            if (cartItems.isNotEmpty() && !hasReachedPendingContentLimit) {
                item {
                    if (BuildConfig.IS_PLAY_BUILD) {
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Emerald500.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Verified,
                                    contentDescription = null,
                                    tint = Emerald500,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "Google Play Version",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Individual manual orders are unavailable in the Google Play build. Subscribe to a VIP or Basic pass from the Membership tab to access the full catalog.",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        PaymentVerificationForm(
                            orderType = "content",
                            amount = totalPrice,
                            userProfile = userProfile,
                            settings = settings,
                            planName = "Content Pack",
                            items = cartItems,
                            onOrderCompleted = { order ->
                                completedOrder = order
                                onClearCart()
                            },
                            onSubmitOrder = onSubmitOrder
                        )
                    }
                }
            }

            // 6. Previous Orders Accordion
            item {
                PreviousOrders(
                    orders = userProfile?.orders.orEmpty(),
                    userProfile = userProfile,
                    settings = settings,
                    onCancelOrder = { cancelledOrderId ->
                        if (completedOrder?.id == cancelledOrderId) {
                            completedOrder = null
                        }
                        onCancelOrder(cancelledOrderId)
                    }
                )
            }
        }
    }
}
