package com.moviznow.app.ui.screens

import android.content.Intent
import android.net.Uri
import com.moviznow.app.BuildConfig
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviznow.app.data.context.AppSettings
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.data.util.RoleUtils
import com.moviznow.app.ui.components.details.ContactSupportButtons
import com.moviznow.app.ui.components.ContentCard
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import androidx.compose.ui.graphics.luminance
import com.moviznow.app.ui.theme.Emerald500
import com.moviznow.app.ui.theme.Emerald600
import com.moviznow.app.ui.theme.Emerald700

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FreeMoviesScreen(
    freeMovies: List<ContentItem> = emptyList(),
    onContentClick: (String) -> Unit = {},
    onBackClick: () -> Unit = {},
    settings: AppSettings? = null,
    userProfile: UserProfile? = null,
    listState: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val emeraldLabel = if (isDark) Emerald500 else Emerald700
    val emeraldIcon = if (isDark) Emerald500 else Emerald600
    val appName = settings?.headerText?.ifBlank { "MovizNow" } ?: "MovizNow"
    val whatsappGreen = Color(0xFF25D366)

    val handleWhatsappOrderClick: () -> Unit = {
        var rawPhone = settings?.supportNumber ?: "03416286423"
        if (rawPhone.startsWith("0")) {
            rawPhone = "92" + rawPhone.substring(1)
        } else if (!rawPhone.startsWith("92")) {
            rawPhone = "92$rawPhone"
        }
        val cleanPhone = rawPhone.replace("+", "").replace("-", "").trim()
        val msg = "Assalam O Alaikum! I want to get a movie for PKR 50."
        com.moviznow.app.util.ExternalAppLauncher.openWhatsApp(context, cleanPhone, msg)
    }

    val sortedFreeMovies = remember(freeMovies, userProfile) {
        RoleUtils.sortAccessibleFirst(freeMovies.distinctBy { it.id }, userProfile)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(Emerald500, Color(0xFF14B8A6))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayCircle,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = "Free Movies & PKR 50 HD",
                            fontWeight = FontWeight.Black,
                            fontSize = 18.sp
                        )
                    }
                },
                navigationIcon = {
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
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
                ),
                windowInsets = WindowInsets(0, 0, 0, 0)
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background,
        modifier = modifier
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .remoteStepScroll(listState = listState, stepDp = 180.dp, isReadingPage = false),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Hero Banner
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = Brush.horizontalGradient(
                            listOf(Emerald500.copy(alpha = 0.5f), Color(0xFF14B8A6).copy(alpha = 0.3f))
                        )
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Emerald500.copy(alpha = 0.15f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Emerald500.copy(alpha = 0.3f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = emeraldIcon, modifier = Modifier.size(14.dp))
                                Text(
                                    text = "FREE MOVIES IN PAKISTAN?",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black,
                                    color = emeraldLabel,
                                    letterSpacing = 1.sp
                                )
                            }
                        }

                        Text(
                            text = "Why Free Piracy Costs You More",
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Black,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurface,
                            lineHeight = 32.sp
                        )

                        Text(
                            text = "Forget slow torrents, infinite pop-up ads, malware, and buffering. Get any HD movie instantly on your WhatsApp for just PKR 50.",
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 20.sp
                        )

                        Button(
                            onClick = handleWhatsappOrderClick,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = whatsappGreen,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .tvFocusTarget(label = "Order Movie", shape = RoundedCornerShape(16.dp))
                        ) {
                            Icon(Icons.Default.Chat, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Order Any Movie for PKR 50", fontWeight = FontWeight.Black, fontSize = 14.sp)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            GuaranteeLabel("Instant Delivery")
                            GuaranteeLabel("100% Virus-Free")
                            GuaranteeLabel("Full 1080p HD")
                        }
                    }
                }
            }

            // 4-Step Timeline
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "How It Works in 4 Steps",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    StepTile("01", "Pick Any Movie", "Browse our massive library of Bollywood, Hollywood & Lollywood titles.")
                    StepTile("02", "Tap WhatsApp", "Click the order button to open instant chat with our support team.")
                    StepTile(
                        "03",
                        if (BuildConfig.IS_PLAY_BUILD) "Activate Pass" else "Pay PKR 50",
                        if (BuildConfig.IS_PLAY_BUILD) {
                            "Subscribe securely via Google Play to unlock instant access."
                        } else {
                            "Easily pay via EasyPaisa or JazzCash in 30 seconds."
                        }
                    )
                    StepTile("04", "Watch in Full HD", "Get your high-speed Google Drive link directly on WhatsApp!")
                }
            }

            // Comparison Matrix
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Free Piracy Sites vs $appName",
                            fontWeight = FontWeight.Black,
                            fontSize = 16.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        ComparisonRow(
                            feature = "Video Quality",
                            piracy = "360p / 480p Camrips",
                            movizNow = "Pristine 1080p HD"
                        )
                        ComparisonRow(
                            feature = "Ads & Viruses",
                            piracy = "Endless Popups & Malware",
                            movizNow = "Zero Ads & 100% Clean"
                        )
                        ComparisonRow(
                            feature = "Download Speed",
                            piracy = "Hours of Buffering",
                            movizNow = "Instant High-Speed Link"
                        )
                        ComparisonRow(
                            feature = "Support",
                            piracy = "None / Scams",
                            movizNow = "24/7 Human WhatsApp Help"
                        )
                    }
                }
            }

            // Free & Trending Movies Section
            if (sortedFreeMovies.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Free & Featured Movies",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(vertical = 4.dp)
                        ) {
                            items(sortedFreeMovies, key = { it.id }) { movie ->
                                ContentCard(
                                    content = movie,
                                    userProfile = userProfile,
                                    onClick = { onContentClick(movie.id) }
                                )
                            }
                        }
                    }
                }
            }

            // Bottom Support
            item {
                ContactSupportButtons(
                    content = null,
                    userProfile = userProfile,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun GuaranteeLabel(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Emerald500, modifier = Modifier.size(14.dp))
        Text(text = text, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StepTile(
    num: String,
    title: String,
    desc: String
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Emerald500.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                val isDarkTile = MaterialTheme.colorScheme.background.luminance() < 0.5f
                Text(
                    text = num,
                    fontWeight = FontWeight.Black,
                    fontSize = 16.sp,
                    color = if (isDarkTile) Emerald500 else Emerald700
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                Text(text = desc, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ComparisonRow(
    feature: String,
    piracy: String,
    movizNow: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(text = feature, fontWeight = FontWeight.Black, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Cancel, contentDescription = null, tint = Color(0xFFEF4444), modifier = Modifier.size(14.dp))
                Text(text = piracy, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.weight(1f)
            ) {
                val isDarkRow = MaterialTheme.colorScheme.background.luminance() < 0.5f
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = if (isDarkRow) Emerald500 else Emerald600, modifier = Modifier.size(14.dp))
                Text(text = movizNow, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (isDarkRow) Emerald500 else Emerald700)
            }
        }
    }
}
