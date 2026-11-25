package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.DarkBackground
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.PrimaryIndigoDark
import com.example.ui.theme.SecondaryCyanDark
import com.example.ui.theme.SuccessGreen
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun SplashScreen(
    isOnboardingCompleted: Boolean?,
    onSplashComplete: (Boolean) -> Unit
) {
    val logoScale = remember { Animatable(0.72f) }
    val contentAlpha = remember { Animatable(0f) }
    var minimumTimeElapsed by remember { mutableStateOf(false) }

    val infiniteTransition = rememberInfiniteTransition(label = "splash_radar")
    val pulse1 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse1"
    )
    val pulse2 by infiniteTransition.animateFloat(
        initialValue = 0.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse2"
    )
    val orbitAngleDeg by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbitAngle"
    )

    LaunchedEffect(Unit) {
        logoScale.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessLow
            )
        )
    }

    LaunchedEffect(Unit) {
        contentAlpha.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing)
        )
        delay(450)
        minimumTimeElapsed = true
    }

    LaunchedEffect(minimumTimeElapsed, isOnboardingCompleted) {
        if (minimumTimeElapsed && isOnboardingCompleted != null) {
            onSplashComplete(isOnboardingCompleted)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF142442),
                        Color(0xFF0B1120),
                        DarkBackground
                    )
                )
            )
            .testTag("splash_screen")
    ) {
        // Animated Mesh Radar Rings & Orbiting Nodes
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height * 0.44f)
            val maxRadius = size.minDimension * 0.46f

            listOf(pulse1, pulse2 % 1f).forEach { progress ->
                val radius = maxRadius * (0.28f + 0.72f * progress)
                val alpha = (1f - progress).coerceIn(0f, 1f) * 0.38f
                drawCircle(
                    color = SecondaryCyanDark.copy(alpha = alpha),
                    radius = radius,
                    center = center,
                    style = Stroke(width = 2.dp.toPx())
                )
            }

            // Static orbital guides
            val innerOrbitRadius = maxRadius * 0.54f
            val outerOrbitRadius = maxRadius * 0.84f
            drawCircle(
                color = PrimaryIndigoDark.copy(alpha = 0.16f),
                radius = innerOrbitRadius,
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )
            drawCircle(
                color = SecondaryCyanDark.copy(alpha = 0.1f),
                radius = outerOrbitRadius,
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )

            // Orbiting mesh peer nodes
            val rad1 = Math.toRadians(orbitAngleDeg.toDouble())
            val rad2 = Math.toRadians((orbitAngleDeg + 180f).toDouble())
            val node1 = Offset(
                x = center.x + (innerOrbitRadius * cos(rad1)).toFloat(),
                y = center.y + (innerOrbitRadius * sin(rad1)).toFloat()
            )
            val node2 = Offset(
                x = center.x + (outerOrbitRadius * cos(rad2)).toFloat(),
                y = center.y + (outerOrbitRadius * sin(rad2)).toFloat()
            )
            drawCircle(
                color = SecondaryCyanDark.copy(alpha = 0.75f),
                radius = 4.dp.toPx(),
                center = node1
            )
            drawCircle(
                color = PrimaryIndigoDark.copy(alpha = 0.7f),
                radius = 3.5.dp.toPx(),
                center = node2
            )
        }

        // Center Brand Emblem
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(bottom = 48.dp)
                .alpha(contentAlpha.value),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .scale(logoScale.value)
                    .size(120.dp)
                    .clip(RoundedCornerShape(32.dp))
                    .border(
                        width = 1.5.dp,
                        brush = Brush.linearGradient(
                            colors = listOf(
                                SecondaryCyanDark.copy(alpha = 0.9f),
                                PrimaryIndigoDark.copy(alpha = 0.7f)
                            )
                        ),
                        shape = RoundedCornerShape(32.dp)
                    )
                    .background(Color(0xFF0B1120)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_p2p_icon_fg_1795620012953),
                    contentDescription = stringResource(R.string.app_name),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Spacer(modifier = Modifier.height(26.dp))

            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineLarge,
                color = Color.White,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(10.dp))

            Surface(
                color = Color(0xFF162238),
                shape = RoundedCornerShape(999.dp),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    SecondaryCyanDark.copy(alpha = 0.38f)
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(SuccessGreen)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.splash_tagline),
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        letterSpacing = 1.1.sp,
                        color = SecondaryCyanDark
                    )
                }
            }
        }

        // Bottom initializing caption
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 32.dp)
                .alpha(contentAlpha.value),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.splash_initializing),
                fontFamily = MonoFontFamily,
                fontSize = 10.sp,
                letterSpacing = 1.4.sp,
                color = Color.White.copy(alpha = 0.52f)
            )
        }
    }
}
