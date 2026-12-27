package com.opus.music.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.opus.music.ui.SplashAnimation
import com.opus.music.ui.rememberReduceMotion

/**
 * First-run welcome: the splash animation plays at the top of the
 * screen (layout per the approved render_welcome.py, 1080×1920
 * fractions), then the wordmark, tagline and bottom line fade in
 * staged with a small rise, and "Get started" hands over to the
 * existing server setup flow.
 *
 * Wording is the user's approved copy, verbatim.
 */
private fun ssW(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

@Composable
fun WelcomeScreen(onGetStarted: () -> Unit) {
    val reduce = rememberReduceMotion()
    val clock = remember { Animatable(0f) } // seconds 0..2.2
    LaunchedEffect(Unit) {
        if (reduce) {
            clock.snapTo(2.2f)
        } else {
            clock.animateTo(2.2f, tween(2200, easing = LinearEasing))
        }
    }
    val sec = clock.value
    val animProgress = (sec / 2.0f).coerceIn(0f, 1f)
    // Staged text fades (demo times compressed ×0.62), each with a rise.
    val wordA = ssW((sec - 0.65f) / 0.19f)
    val tagA = ssW((sec - 1.27f) / 0.19f)
    val botA = ssW((sec - 1.46f) / 0.18f)
    val btnA = ssW((sec - 1.70f) / 0.25f)

    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color(0xFF100A31))
    ) {
        val w = maxWidth
        val h = maxHeight
        val density = LocalDensity.current
        val rise = w * (14f / 1080f)

        SplashAnimation(
            animProgress,
            Modifier
                .offset(x = w * 0.065f, y = h * 0.078f)
                .size(w * 0.87f)
        )

        Text(
            "OUTRO",
            color = Color(0xFFE9C058),
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            fontSize = with(density) { (w * 0.0889f).toSp() },
            letterSpacing = with(density) { (w * 0.0204f).toSp() },
            modifier = Modifier
                .offset(y = h * 0.605f + rise * (1f - wordA))
                .fillMaxWidth()
                .graphicsLayer { alpha = wordA }
        )
        Text(
            "Your music. Your server. Your player.",
            color = Color(0xFFF6F3FF),
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            fontSize = with(density) { (w * 0.0417f).toSp() },
            modifier = Modifier
                .offset(y = h * 0.698f + rise * (1f - tagA))
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .graphicsLayer { alpha = tagA }
        )
        if (btnA > 0.02f) {
            Button(
                onClick = onGetStarted,
                enabled = btnA > 0.9f,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFE9C058),
                    contentColor = Color(0xFF100A31)
                ),
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = h * 0.775f + rise * (1f - btnA))
                    .fillMaxWidth(0.72f)
                    .graphicsLayer { alpha = btnA }
            ) {
                Text(
                    "Get started",
                    fontWeight = FontWeight.Bold,
                    fontSize = with(density) { (w * 0.042f).toSp() },
                    modifier = Modifier.padding(vertical = 6.dp)
                )
            }
        }
        Text(
            "Free and open source. Your library stays yours.",
            color = Color(0xFFB4AAD0),
            textAlign = TextAlign.Center,
            fontSize = with(density) { (w * 0.0315f).toSp() },
            modifier = Modifier
                .offset(y = h * 0.900f + rise * (1f - botA))
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .graphicsLayer { alpha = botA }
        )
    }
}
