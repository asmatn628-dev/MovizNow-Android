package com.moviznow.app.ui.components.details

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviznow.app.data.model.ContentItem
import com.moviznow.app.data.model.UserProfile
import com.moviznow.app.ui.components.tvFocusTarget
import java.net.URLEncoder

@Composable
fun ContactSupportButtons(
    content: ContentItem?,
    userProfile: UserProfile?,
    modifier: Modifier = Modifier,
    upFocusRequester: FocusRequester? = null
) {
    val context = LocalContext.current
    val surfaceColor = androidx.compose.material3.MaterialTheme.colorScheme.surface
    val surfaceVariantColor = androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant
    val onSurfaceColor = androidx.compose.material3.MaterialTheme.colorScheme.onSurface
    val onSurfaceVariantColor = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant

    val cardBg = remember(surfaceVariantColor, surfaceColor) {
        Brush.verticalGradient(
            colors = listOf(
                surfaceVariantColor.copy(alpha = 0.65f),
                surfaceColor
            )
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(cardBg)
            .border(1.dp, Color(0xFF10B981).copy(alpha = 0.3f), RoundedCornerShape(24.dp))
            .padding(18.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth()
        ) {
            // Header Row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(Color(0xFF25D366).copy(alpha = 0.15f), RoundedCornerShape(14.dp))
                        .border(1.dp, Color(0xFF25D366).copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Headphones,
                        contentDescription = "Support",
                        tint = Color(0xFF25D366),
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Need Help or Support?",
                            color = onSurfaceColor,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .background(Color(0xFF25D366).copy(alpha = 0.15f), RoundedCornerShape(6.dp))
                                .border(0.5.dp, Color(0xFF25D366).copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "WhatsApp",
                                color = Color(0xFF16A34A),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Text(
                        text = if (content != null) "Need help or want to report an issue with this content?"
                        else "Reach out to our support or join our community.",
                        color = onSurfaceVariantColor,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            val configuration = androidx.compose.ui.platform.LocalConfiguration.current
            val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE ||
                configuration.screenWidthDp > configuration.screenHeightDp

            Spacer(modifier = Modifier.height(if (isLandscape) 10.dp else 14.dp))

            val adminGradient = remember {
                Brush.horizontalGradient(
                    colors = listOf(Color(0xFF25D366), Color(0xFF059669))
                )
            }
            val channelGradient = remember {
                Brush.horizontalGradient(
                    colors = listOf(Color(0xFF9333EA), Color(0xFFE11D48))
                )
            }

            if (isLandscape) {
                // Single 4-Button Row in Landscape Mode: Contact Admin, WhatsApp Channel, For Updates, For Clips
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 1. Contact Admin
                    Box(
                        modifier = Modifier
                            .weight(1.1f)
                            .height(40.dp)
                            .then(
                                if (upFocusRequester != null) {
                                    Modifier.focusProperties { up = upFocusRequester }
                                } else Modifier
                            )
                            .tvFocusTarget(label = "Contact Admin", shape = RoundedCornerShape(12.dp))
                            .clip(RoundedCornerShape(12.dp))
                            .background(adminGradient)
                            .clickable {
                                openWhatsAppSupport(context, content, userProfile)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.QuestionAnswer,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Contact Admin",
                                color = Color.White,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // 2. WhatsApp Channel
                    Box(
                        modifier = Modifier
                            .weight(1.15f)
                            .height(40.dp)
                            .then(
                                if (upFocusRequester != null) {
                                    Modifier.focusProperties { up = upFocusRequester }
                                } else Modifier
                            )
                            .tvFocusTarget(label = "WhatsApp Channel", shape = RoundedCornerShape(12.dp))
                            .clip(RoundedCornerShape(12.dp))
                            .background(channelGradient)
                            .clickable {
                                openUrl(context, "https://whatsapp.com/channel/0029Vb7PxRC9MF96ZZVGdx2n")
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "WhatsApp Channel",
                                color = Color.White,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // 3. Updates
                    Box(
                        modifier = Modifier
                            .weight(0.9f)
                            .height(40.dp)
                            .tvFocusTarget(label = "For Updates", shape = RoundedCornerShape(12.dp))
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF9333EA).copy(alpha = 0.12f))
                            .border(1.dp, Color(0xFF9333EA).copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                            .clickable {
                                openUrl(context, "https://whatsapp.com/channel/0029VbBU43bHFxOwOghfmD1I")
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = null,
                                tint = Color(0xFF9333EA),
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "For Updates",
                                color = Color(0xFF9333EA),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }

                    // 4. Clips
                    Box(
                        modifier = Modifier
                            .weight(0.85f)
                            .height(40.dp)
                            .tvFocusTarget(label = "For Clips", shape = RoundedCornerShape(12.dp))
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFFEC4899).copy(alpha = 0.12f))
                            .border(1.dp, Color(0xFFEC4899).copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                            .clickable {
                                openUrl(context, "https://chat.whatsapp.com/DJvn1Vssg8pCC6JTosnOQQ")
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Movie,
                                contentDescription = null,
                                tint = Color(0xFFEC4899),
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "For Clips",
                                color = Color(0xFFEC4899),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                }
            } else {
                // Primary 2 Buttons: Contact Admin & WhatsApp Channel
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Contact Admin
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .then(
                                if (upFocusRequester != null) {
                                    Modifier.focusProperties { up = upFocusRequester }
                                } else Modifier
                            )
                            .tvFocusTarget(label = "Contact Admin", shape = RoundedCornerShape(14.dp))
                            .clip(RoundedCornerShape(14.dp))
                            .background(adminGradient)
                            .clickable {
                                openWhatsAppSupport(context, content, userProfile)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.QuestionAnswer,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Contact Admin",
                                color = Color.White,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // WhatsApp Channel
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .then(
                                if (upFocusRequester != null) {
                                    Modifier.focusProperties { up = upFocusRequester }
                                } else Modifier
                            )
                            .tvFocusTarget(label = "WhatsApp Channel", shape = RoundedCornerShape(14.dp))
                            .clip(RoundedCornerShape(14.dp))
                            .background(channelGradient)
                            .clickable {
                                openUrl(context, "https://whatsapp.com/channel/0029Vb7PxRC9MF96ZZVGdx2n")
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "WhatsApp Channel",
                                color = Color.White,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Secondary 2 Buttons: Updates & Clips
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Updates
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .tvFocusTarget(label = "For Updates", shape = RoundedCornerShape(12.dp))
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF9333EA).copy(alpha = 0.12f))
                            .border(1.dp, Color(0xFF9333EA).copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                            .clickable {
                                openUrl(context, "https://whatsapp.com/channel/0029VbBU43bHFxOwOghfmD1I")
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = null,
                                tint = Color(0xFF9333EA),
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "For Updates",
                                color = Color(0xFF9333EA),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Clips
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .tvFocusTarget(label = "For Clips", shape = RoundedCornerShape(12.dp))
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFFEC4899).copy(alpha = 0.12f))
                            .border(1.dp, Color(0xFFEC4899).copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                            .clickable {
                                openUrl(context, "https://chat.whatsapp.com/DJvn1Vssg8pCC6JTosnOQQ")
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Movie,
                                contentDescription = null,
                                tint = Color(0xFFEC4899),
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "For Clips",
                                color = Color(0xFFEC4899),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun openWhatsAppSupport(context: Context, content: ContentItem?, user: UserProfile?) {
    val phone = "923416286423"
    val msg = buildString {
        append("Assalam O Alaikum! Admin,\n\n")
        append("Name: ${user?.displayName?.takeIf { it.isNotBlank() } ?: "User"}\n")
        append("Email: ${user?.email?.takeIf { it.isNotBlank() } ?: "N/A"}\n")
        append("Role: ${user?.role ?: "guest"}, Status: ${user?.status?.ifBlank { "pending" } ?: "guest"}\n\n")
        if (content != null) {
            append("Content Issue:\nID: MovizNow.com/${content.id}\nTitle: ${content.title}${if (content.year > 0) " (${content.year})" else ""}\n\n")
            append("Message:\nI need help with this content.")
        } else {
            append("Message:\nI need assistance.")
        }
    }

    try {
        val encoded = URLEncoder.encode(msg, "UTF-8")
        val uri = Uri.parse("https://wa.me/$phone?text=$encoded")
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        val uri = Uri.parse("https://api.whatsapp.com/send?phone=$phone")
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }
}

private fun openUrl(context: Context, url: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {}
}
