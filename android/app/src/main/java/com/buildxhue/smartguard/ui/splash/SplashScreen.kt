package com.buildxhue.smartguard.ui.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.buildxhue.smartguard.R
import com.buildxhue.smartguard.ui.MainViewModel
import com.buildxhue.smartguard.ui.navigation.Routes
import com.buildxhue.smartguard.ui.theme.Sg
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Animated shield (outline draws in, then the X), then routes onward. */
@Composable
fun SplashScreen(vm: MainViewModel, onNext: (String) -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val draw = remember { Animatable(0f) }
    val cross = remember { Animatable(0f) }
    val text = remember { Animatable(0f) }
    val primary = MaterialTheme.colorScheme.primary
    val onBg = MaterialTheme.colorScheme.onBackground
    LaunchedEffect(Unit) {
        draw.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
        launch { text.animateTo(1f, tween(500)) }
        cross.animateTo(1f, tween(450))
    }
    LaunchedEffect(settings, draw.value >= 1f) {
        val s = settings ?: return@LaunchedEffect
        if (draw.value < 1f) return@LaunchedEffect
        delay(700)
        onNext(when {
            !s.onboardingDone -> Routes.ONBOARDING
            vm.cloudAvailable && !s.localOnly && vm.user.value == null -> Routes.AUTH
            else -> Routes.HOME
        })
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Canvas(Modifier.size(120.dp)) {
            val w = size.width; val h = size.height
            val shield = Path().apply {
                moveTo(w * .5f, h * .06f); lineTo(w * .9f, h * .2f); lineTo(w * .9f, h * .5f)
                cubicTo(w * .9f, h * .73f, w * .73f, h * .88f, w * .5f, h * .96f)
                cubicTo(w * .27f, h * .88f, w * .1f, h * .73f, w * .1f, h * .5f); lineTo(w * .1f, h * .2f); close()
            }
            val m = PathMeasure().apply { setPath(shield, false) }
            val seg = Path()
            m.getSegment(0f, m.length * draw.value, seg, true)
            drawPath(seg, primary, style = Stroke(w * .055f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            val c = cross.value
            if (c > 0f) {
                val a = Offset(w * .36f, h * .36f); val b = Offset(w * .64f, h * .64f)
                drawLine(onBg, a, Offset(a.x + (b.x - a.x) * c, a.y + (b.y - a.y) * c), w * .06f, StrokeCap.Round)
                val a2 = Offset(w * .64f, h * .36f); val b2 = Offset(w * .36f, h * .64f)
                drawLine(onBg, a2, Offset(a2.x + (b2.x - a2.x) * c, a2.y + (b2.y - a2.y) * c), w * .06f, StrokeCap.Round)
            }
        }
        Spacer(Modifier.height(24.dp))
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.alpha(text.value))
        Text(stringResource(R.string.by_buildx), style = MaterialTheme.typography.bodyMedium, color = Sg.colors.textMuted, modifier = Modifier.alpha(text.value))
    }
}

