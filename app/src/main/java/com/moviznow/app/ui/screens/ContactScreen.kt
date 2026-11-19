package com.moviznow.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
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
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.ui.components.details.ContactSupportButtons
import com.moviznow.app.ui.components.remoteStepScroll
import com.moviznow.app.ui.components.tvFocusTarget
import com.moviznow.app.ui.theme.Emerald500

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactScreen(
    onBackClick: () -> Unit,
    userProfile: UserProfile? = null,
    settings: AppSettings? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val appName = settings?.headerText?.ifBlank { "MovizNow" } ?: "MovizNow"
    val listState = rememberLazyListState()

    val whatsappGreen = Color(0xFF25D366)
    val whatsappChannelPurple = Color(0xFF9333EA)

    val handleWhatsappSupportClick = {
        var rawPhone = settings?.supportNumber ?: "03416286423"
        if (rawPhone.startsWith("0")) {
            rawPhone = "92" + rawPhone.substring(1)
        } else if (!rawPhone.startsWith("92")) {
            rawPhone = "92$rawPhone"
        }
        val cleanPhone = rawPhone.replace("+", "").replace("-", "").trim()
        val msg = "Assalam O Alaikum! I need some help."
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$cleanPhone?text=${Uri.encode(msg)}"))
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    val handleWhatsappChannelClick = {
        val channelUrl = settings?.whatsappChannelLink?.ifBlank {
            "https://whatsapp.com/channel/0029Vb7PxRC9MF96ZZVGdx2n"
        } ?: "https://whatsapp.com/channel/0029Vb7PxRC9MF96ZZVGdx2n"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(channelUrl))
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            e.printStackTrace()
        }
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
                                .background(whatsappGreen.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Chat,
                                contentDescription = null,
                                tint = whatsappGreen,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = "Contact Us",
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
            // Hero Header
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = Brush.horizontalGradient(
                            listOf(whatsappGreen.copy(alpha = 0.5f), Color(0xFF10B981).copy(alpha = 0.3f))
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
                            color = whatsappGreen.copy(alpha = 0.15f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, whatsappGreen.copy(alpha = 0.4f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(whatsappGreen)
                                )
                                Text(
                                    text = "24/7 INSTANT SUPPORT",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black,
                                    color = whatsappGreen,
                                    letterSpacing = 1.sp
                                )
                            }
                        }

                        Text(
                            text = "Contact Us",
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Black,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        Text(
                            text = "Get in touch with the $appName team.",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Normal,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // WhatsApp Support Card
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = Brush.verticalGradient(
                            listOf(whatsappGreen.copy(alpha = 0.5f), Color.Transparent)
                        )
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(whatsappGreen.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Chat,
                                contentDescription = null,
                                tint = whatsappGreen,
                                modifier = Modifier.size(28.dp)
                            )
                        }

                        Surface(
                            shape = CircleShape,
                            color = whatsappGreen.copy(alpha = 0.12f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, whatsappGreen.copy(alpha = 0.3f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(whatsappGreen))
                                Text(
                                    text = "Online • Instant Support",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Black,
                                    color = whatsappGreen
                                )
                            }
                        }

                        Text(
                            text = "WhatsApp Support",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        Text(
                            text = "Have a question or need to request a specific movie? Reach out directly on WhatsApp for fast support.",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 18.sp
                        )

                        Button(
                            onClick = handleWhatsappSupportClick,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = whatsappGreen,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .tvFocusTarget(label = "Chat on WhatsApp", shape = RoundedCornerShape(16.dp))
                        ) {
                            Icon(Icons.Default.Chat, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Chat on WhatsApp", fontWeight = FontWeight.Black, fontSize = 14.sp)
                        }
                    }
                }
            }

            // WhatsApp Official Channel Card
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = Brush.verticalGradient(
                            listOf(whatsappChannelPurple.copy(alpha = 0.5f), Color.Transparent)
                        )
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(whatsappChannelPurple.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Send,
                                contentDescription = null,
                                tint = whatsappChannelPurple,
                                modifier = Modifier.size(26.dp)
                            )
                        }

                        Surface(
                            shape = CircleShape,
                            color = whatsappChannelPurple.copy(alpha = 0.12f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, whatsappChannelPurple.copy(alpha = 0.3f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = whatsappChannelPurple, modifier = Modifier.size(12.dp))
                                Text(
                                    text = "Official Channel",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Black,
                                    color = whatsappChannelPurple
                                )
                            }
                        }

                        Text(
                            text = "WhatsApp Channel",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        Text(
                            text = "Join our official WhatsApp channel for the latest movie drops, series updates, and exclusive offers.",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 18.sp
                        )

                        Button(
                            onClick = handleWhatsappChannelClick,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = whatsappChannelPurple,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .tvFocusTarget(label = "Join Official Channel", shape = RoundedCornerShape(16.dp))
                        ) {
                            Icon(Icons.Default.Send, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Join Official Channel", fontWeight = FontWeight.Black, fontSize = 14.sp)
                        }

                        // Sub buttons
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://whatsapp.com/channel/0029VbBU43bHFxOwOghfmD1I"))
                                    try { context.startActivity(intent) } catch (e: Exception) {}
                                },
                                shape = RoundedCornerShape(12.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, whatsappChannelPurple.copy(alpha = 0.4f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .tvFocusTarget(label = "For Updates", shape = RoundedCornerShape(12.dp))
                            ) {
                                Icon(Icons.Default.Send, contentDescription = null, tint = whatsappChannelPurple, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("For Updates", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = whatsappChannelPurple)
                            }

                            OutlinedButton(
                                onClick = {
                                    val clipsUrl = settings?.whatsappClipsLink?.ifBlank { "https://chat.whatsapp.com/DJvn1Vssg8pCC6JTosnOQQ" }
                                        ?: "https://chat.whatsapp.com/DJvn1Vssg8pCC6JTosnOQQ"
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(clipsUrl))
                                    try { context.startActivity(intent) } catch (e: Exception) {}
                                },
                                shape = RoundedCornerShape(12.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFEC4899).copy(alpha = 0.4f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .tvFocusTarget(label = "For Clips", shape = RoundedCornerShape(12.dp))
                            ) {
                                Icon(Icons.Default.Movie, contentDescription = null, tint = Color(0xFFEC4899), modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("For Clips", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFFEC4899))
                            }
                        }
                    }
                }
            }

            // Response Promise Bar
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        PromiseItem(
                            icon = Icons.Default.Schedule,
                            iconTint = Emerald500,
                            title = "< 3 Minutes",
                            subtitle = "Average response time"
                        )
                        PromiseItem(
                            icon = Icons.Default.SupportAgent,
                            iconTint = whatsappChannelPurple,
                            title = "Real Support Staff",
                            subtitle = "Friendly human help"
                        )
                        PromiseItem(
                            icon = Icons.Default.Security,
                            iconTint = Color(0xFF14B8A6),
                            title = "100% Privacy",
                            subtitle = "Data never shared"
                        )
                    }
                }
            }

            // Quick FAQ
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Help, contentDescription = null, tint = Color(0xFFF59E0B), modifier = Modifier.size(20.dp))
                            Text(
                                text = "Frequently Asked Questions",
                                fontWeight = FontWeight.Black,
                                fontSize = 16.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        FaqTile(
                            question = "How fast will I receive my movie?",
                            answer = "Movies are sent directly to your WhatsApp as soon as payment or request is confirmed — usually within a few minutes."
                        )
                        FaqTile(
                            question = "Is it safe & virus-free?",
                            answer = "Yes! All files are tested and verified in high-definition HD quality with zero popups, viruses, or broken links."
                        )
                    }
                }
            }

            // Bottom support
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
private fun PromiseItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
        Text(text = title, fontWeight = FontWeight.Black, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
        Text(text = subtitle, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FaqTile(
    question: String,
    answer: String
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Default.Bolt, contentDescription = null, tint = Emerald500, modifier = Modifier.size(16.dp))
                Text(text = question, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Emerald500)
            }
            Text(
                text = answer,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 17.sp
            )
        }
    }
}
