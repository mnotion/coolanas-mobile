package com.coolanas.app

import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow

@Immutable
data class CoolanasGlassSettings(
    val enabled: Boolean = true,
    val blurDp: Float = 8f,
    val refractionHeightDp: Float = 12f,
    val refractionAmountDp: Float = 22f,
    val surfaceOpacity: Float = 0.18f,
    val chromaticDispersion: Boolean = true,
    val pressResponse: Boolean = true
) {
    companion object {
        private const val PREFS = "coolanas_liquid_glass"

        fun load(context: Context): CoolanasGlassSettings {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return CoolanasGlassSettings(
                enabled = p.getBoolean("enabled", true),
                blurDp = p.getFloat("blur", 8f).coerceIn(0f, 24f),
                refractionHeightDp = p.getFloat("height", 12f).coerceIn(0f, 30f),
                refractionAmountDp = p.getFloat("amount", 22f).coerceIn(0f, 48f),
                surfaceOpacity = p.getFloat("opacity", 0.18f).coerceIn(0.04f, 0.5f),
                chromaticDispersion = p.getBoolean("dispersion", true),
                pressResponse = p.getBoolean("press", true)
            )
        }
    }

    fun save(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", enabled)
            .putFloat("blur", blurDp)
            .putFloat("height", refractionHeightDp)
            .putFloat("amount", refractionAmountDp)
            .putFloat("opacity", surfaceOpacity)
            .putBoolean("dispersion", chromaticDispersion)
            .putBoolean("press", pressResponse)
            .apply()
    }
}

val LocalCoolanasGlassBackdrop = staticCompositionLocalOf<Backdrop?> { null }
val LocalCoolanasGlassSettings = staticCompositionLocalOf { CoolanasGlassSettings() }

/** Captures one shared screen backdrop; glass controls reuse this layer. */
@Composable
fun CoolanasGlassHost(
    settings: CoolanasGlassSettings,
    modifier: Modifier = Modifier,
    backdropContent: @Composable BoxScope.() -> Unit,
    content: @Composable BoxScope.() -> Unit
) {
    val backdrop = rememberLayerBackdrop()
    Box(modifier) {
        Box(
            Modifier.fillMaxSize().layerBackdrop(backdrop),
            content = backdropContent
        )
        CompositionLocalProvider(
            LocalCoolanasGlassBackdrop provides backdrop,
            LocalCoolanasGlassSettings provides settings
        ) {
            Box(Modifier.fillMaxSize(), content = content)
        }
    }
}

/** Reusable refractive material: backdrop blur, SDF lens refraction, vibrancy and edge lighting. */
@Composable
fun Modifier.coolanasLiquidGlass(
    shape: Shape = RoundedCornerShape(18.dp),
    tint: Color? = null,
    opacityMultiplier: Float = 1f
): Modifier {
    val backdrop = LocalCoolanasGlassBackdrop.current
    val settings = LocalCoolanasGlassSettings.current
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val glassTint = tint ?: if (dark) Color(0xFFB9C9E2) else Color.White
    val opacity = (settings.surfaceOpacity * opacityMultiplier * (tint?.alpha ?: 1f)).coerceIn(0f, 0.7f)

    if (!settings.enabled || backdrop == null) {
        return this
            .clip(shape)
            .background(
                (if (dark) Color(0xFF30343B) else Color(0xFFE9EFF8)).copy(alpha = 0.88f),
                shape
            )
            .border(1.dp, (if (dark) Color.White else Color(0xFF75849A)).copy(alpha = 0.20f), shape)
    }

    return this.drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            blur(settings.blurDp.dp.toPx())
            lens(
                settings.refractionHeightDp.dp.toPx(),
                settings.refractionAmountDp.dp.toPx(),
                depthEffect = true,
                chromaticAberration = settings.chromaticDispersion
            )
        },
        highlight = { Highlight.Default.copy(alpha = 0.82f) },
        shadow = {
            Shadow(
                radius = 14.dp,
                color = Color.Black.copy(alpha = if (dark) 0.24f else 0.13f)
            )
        },
        onDrawSurface = {
            drawRect(glassTint.copy(alpha = opacity))
        },
        onDrawFront = {
            drawRect(
                color = Color.White.copy(alpha = 0.13f * opacityMultiplier),
                size = size,
                style = Stroke(width = 0.8.dp.toPx())
            )
        }
    )
}

/** Glass click target for existing icon buttons, chips and compact actions. */
@Composable
fun Modifier.coolanasGlassClickable(
    shape: Shape = RoundedCornerShape(14.dp),
    enabled: Boolean = true,
    opacityMultiplier: Float = 1f,
    tint: Color? = null,
    onClick: () -> Unit
): Modifier {
    val settings = LocalCoolanasGlassSettings.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && settings.pressResponse) 0.965f else 1f,
        animationSpec = tween(durationMillis = 150),
        label = "coolanas-glass-press"
    )
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .coolanasLiquidGlass(shape = shape, tint = tint, opacityMultiplier = opacityMultiplier)
        .clip(shape)
        .clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            role = Role.Button,
            onClick = onClick
        )
}

@Composable
fun CoolanasGlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(16.dp),
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
    content: @Composable RowScope.() -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val settings = LocalCoolanasGlassSettings.current
    val scale by animateFloatAsState(
        if (pressed && settings.pressResponse) 0.97f else 1f,
        tween(150),
        label = "coolanas-glass-button-press"
    )
    Row(
        modifier = modifier
            .height(48.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .coolanasLiquidGlass(shape)
            .clip(shape)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

@Composable
fun CoolanasGlassOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(16.dp),
    contentPadding: PaddingValues = PaddingValues(horizontal = 15.dp, vertical = 9.dp),
    content: @Composable RowScope.() -> Unit
) {
    Row(
        modifier = modifier
            .height(48.dp)
            .coolanasLiquidGlass(shape, opacityMultiplier = 0.62f)
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), shape)
            .clip(shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

@Composable
fun CoolanasGlassTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    Row(
        modifier = modifier
            .height(40.dp)
            .coolanasLiquidGlass(RoundedCornerShape(13.dp), opacityMultiplier = 0.42f)
            .clip(RoundedCornerShape(13.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

@Composable
fun CoolanasGlassSettingsScreen(
    settings: CoolanasGlassSettings,
    onSettingsChange: (CoolanasGlassSettings) -> Unit,
    onBack: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CoolanasGlassButton(
                onClick = onBack,
                modifier = Modifier.size(44.dp),
                shape = CircleShape
            ) {
                Text("‹", fontSize = 27.sp, color = MaterialTheme.colorScheme.onSurface)
            }
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Liquid Glass", color = MaterialTheme.colorScheme.onBackground, fontSize = 23.sp)
                Text("Appearance and interaction", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
        }

        Column(
            Modifier.fillMaxWidth().coolanasLiquidGlass(RoundedCornerShape(22.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Live preview", color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CoolanasGlassButton(onClick = {}, modifier = Modifier.weight(1f)) {
                    Text("Glass button", color = MaterialTheme.colorScheme.onSurface, fontSize = 12.sp)
                }
                CoolanasGlassButton(onClick = {}, modifier = Modifier.size(48.dp), shape = CircleShape) {
                    Text("✦", color = MaterialTheme.colorScheme.onSurface)
                }
            }
            Text("The preview uses the same shared backdrop as the app screen.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Enable Liquid Glass", color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp)
                Text("Use refractive glass on buttons and controls.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            }
            Switch(checked = settings.enabled, onCheckedChange = { onSettingsChange(settings.copy(enabled = it)) })
        }
        GlassSettingSlider("Background blur", settings.blurDp, 0f..24f, "dp") {
            onSettingsChange(settings.copy(blurDp = it))
        }
        GlassSettingSlider("Refraction depth", settings.refractionHeightDp, 0f..30f, "dp") {
            onSettingsChange(settings.copy(refractionHeightDp = it))
        }
        GlassSettingSlider("Refraction strength", settings.refractionAmountDp, 0f..48f, "dp") {
            onSettingsChange(settings.copy(refractionAmountDp = it))
        }
        GlassSettingSlider("Glass opacity", settings.surfaceOpacity, 0.04f..0.5f, "%", display = { "${(it * 100).toInt()}%" }) {
            onSettingsChange(settings.copy(surfaceOpacity = it))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Chromatic dispersion", color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp)
                Text("Subtle colour separation at glass edges.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            }
            Switch(checked = settings.chromaticDispersion, onCheckedChange = { onSettingsChange(settings.copy(chromaticDispersion = it)) })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Liquid press response", color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp)
                Text("Compress glass surfaces while pressing.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            }
            Switch(checked = settings.pressResponse, onCheckedChange = { onSettingsChange(settings.copy(pressResponse = it)) })
        }
        CoolanasGlassTextButton(onClick = { onSettingsChange(CoolanasGlassSettings()) }, modifier = Modifier.align(Alignment.End)) {
            Text("Reset to defaults", color = MaterialTheme.colorScheme.onSurface, fontSize = 12.sp)
        }
    }
}

@Composable
private fun GlassSettingSlider(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    unit: String,
    display: (Float) -> String = { "${it.toInt()} $unit" },
    onValueChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text(display(value), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = range)
    }
}
