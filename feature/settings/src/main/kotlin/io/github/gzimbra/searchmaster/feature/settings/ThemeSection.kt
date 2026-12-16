package io.github.gzimbra.searchmaster.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gzimbra.searchmaster.designsystem.AuroraBackground
import io.github.gzimbra.searchmaster.designsystem.BackdropStyle
import io.github.gzimbra.searchmaster.designsystem.ColorMath
import io.github.gzimbra.searchmaster.designsystem.GradientText
import io.github.gzimbra.searchmaster.designsystem.MonoLabel
import io.github.gzimbra.searchmaster.designsystem.MotionStyle
import io.github.gzimbra.searchmaster.designsystem.NeonIcons
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import io.github.gzimbra.searchmaster.designsystem.ThemePreset
import io.github.gzimbra.searchmaster.designsystem.ThemeSpec
import io.github.gzimbra.searchmaster.designsystem.ThemeStore
import io.github.gzimbra.searchmaster.designsystem.glass
import io.github.gzimbra.searchmaster.designsystem.neonBorder
import io.github.gzimbra.searchmaster.designsystem.rememberBorderPhase

private val PreviewShape = RoundedCornerShape(18.dp)
private val ChipShape = RoundedCornerShape(percent = 50)
private const val PREVIEW_BORDER_MS = 3_000

/** Qual cor do tema o seletor está editando. */
private enum class ColorSlot(val label: String, val detail: String) {
    Accent("Destaque", "Botões, ícones, barra de progresso"),
    Secondary("Secundária", "Aurora e bordas"),
    Highlight("Brilho", "Ponta clara dos gradientes"),
    Background("Fundo", "Sempre escuro, para o texto ficar legível");

    fun read(s: ThemeSpec) = when (this) {
        Accent -> s.accent
        Secondary -> s.secondary
        Highlight -> s.highlight
        Background -> s.background
    }

    fun write(s: ThemeSpec, c: Int) = when (this) {
        Accent -> s.copy(accent = c)
        Secondary -> s.copy(secondary = c)
        Highlight -> s.copy(highlight = c)
        Background -> s.copy(background = c)
    }
}

/**
 * Personalização: cada cor, o estilo e a velocidade das animações, o fundo e o brilho mudam à
 * parte e se combinam livremente. Os temas prontos só preenchem as quatro cores. Vale na hora.
 */
@Composable
internal fun ThemeSection(store: ThemeStore) {
    val spec by store.spec.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<ColorSlot?>(null) }

    Section("PERSONALIZAR") {
        Column(Modifier.padding(vertical = 6.dp)) {
            ThemePreview()
            Label("TEMAS PRONTOS (SÓ CORES)")
            PresetRow(spec) { p -> store.update { it.withColors(p) } }
            Label("CORES")
            ColorSlot.entries.forEach { slot ->
                ColorRow(slot, slot.read(spec)) { editing = slot }
            }
            Label("ESTILO DE ANIMAÇÃO")
            ChoiceRow(MotionStyle.entries, spec.motion, { it.label }) { m -> store.update { it.copy(motion = m) } }
            Text(
                spec.motion.detail,
                style = MaterialTheme.typography.bodySmall,
                color = NeonPalette.TextMid,
                modifier = Modifier.padding(horizontal = 18.dp)
            )
            LabeledSlider(
                label = "Velocidade",
                value = spec.speed,
                range = ThemeSpec.MIN_SPEED..ThemeSpec.MAX_SPEED,
                display = "%.1f×".format(spec.speed),
                enabled = spec.motion != MotionStyle.Off
            ) { v -> store.update { it.copy(speed = v) } }
            Label("FUNDO")
            ChoiceRow(BackdropStyle.entries, spec.backdrop, {
                it.label
            }) { b -> store.update { it.copy(backdrop = b) } }
            LabeledSlider(
                label = "Brilho do neon",
                value = spec.glow,
                range = 0f..ThemeSpec.MAX_GLOW,
                display = "${(spec.glow * PERCENT).toInt()}%"
            ) { v -> store.update { it.copy(glow = v) } }
            SwitchRow("Bordas neon girando", spec.animatedBorders) { on ->
                store.update { it.copy(animatedBorders = on) }
            }
            ActionItem(NeonIcons.Delete, "Restaurar tema padrão", "Vermelho, suave, aurora", onClick = store::reset)
        }
    }

    editing?.let { slot ->
        ColorPickerDialog(
            title = slot.label,
            initial = slot.read(spec),
            maxValue = if (slot == ColorSlot.Background) ColorMath.MAX_BACKGROUND_VALUE else 1f,
            onDismiss = { editing = null },
            onPick = { c ->
                store.update { slot.write(it, c) }
                editing = null
            }
        )
    }
}

private const val PERCENT = 100

/** Amostra viva do tema: fundo, gradiente de marca e borda girando, com as escolhas atuais. */
@Composable
private fun ThemePreview() {
    val phase by rememberBorderPhase(PREVIEW_BORDER_MS, "theme-preview")
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .fillMaxWidth()
            .height(120.dp)
            .clip(PreviewShape)
            .neonBorder(PreviewShape, width = 2.dp, phase = { phase })
    ) {
        AuroraBackground(Modifier.fillMaxSize())
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            GradientText(
                "SEARCH MASTER",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black, letterSpacing = 4.sp)
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(NeonPalette.Red, NeonPalette.Crimson, NeonPalette.Highlight).forEach {
                    Box(Modifier.size(14.dp).background(it, CircleShape))
                }
            }
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text,
        style = MonoLabel,
        color = NeonPalette.TextLow,
        modifier = Modifier.padding(start = 18.dp, top = 14.dp, bottom = 6.dp)
    )
}

@Composable
private fun PresetRow(spec: ThemeSpec, onPick: (ThemePreset) -> Unit) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(horizontal = 14.dp)
    ) {
        items(ThemePreset.All, key = { it.name }) { p ->
            val selected = spec.accent == p.accent && spec.secondary == p.secondary &&
                spec.highlight == p.highlight && spec.background == p.background
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(p.background))
                    .border(
                        if (selected) 2.dp else 1.dp,
                        if (selected) Color(p.accent) else NeonPalette.GlassStroke,
                        RoundedCornerShape(14.dp)
                    )
                    .clickable { onPick(p) }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(p.accent, p.secondary, p.highlight).forEach {
                        Box(Modifier.size(16.dp).background(Color(it), CircleShape))
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(p.name, style = MaterialTheme.typography.labelMedium, color = NeonPalette.TextHigh)
            }
        }
    }
}

@Composable
private fun ColorRow(slot: ColorSlot, argb: Int, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp)
    ) {
        Box(
            Modifier
                .size(30.dp)
                .background(Color(argb), CircleShape)
                .border(1.dp, NeonPalette.GlassStroke, CircleShape)
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(slot.label, style = MaterialTheme.typography.bodyLarge, color = NeonPalette.TextHigh)
            Text(slot.detail, style = MaterialTheme.typography.bodySmall, color = NeonPalette.TextMid)
        }
        Text(ColorMath.hex(argb), style = MonoLabel, color = NeonPalette.TextMid)
    }
}

@Composable
private fun <T> ChoiceRow(options: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp)
    ) {
        options.forEach { option ->
            val on = option == selected
            Text(
                label(option),
                style = MaterialTheme.typography.labelLarge,
                color = if (on) NeonPalette.Void else NeonPalette.TextHigh,
                modifier = Modifier
                    .clip(ChipShape)
                    .then(if (on) Modifier.background(NeonPalette.Red, ChipShape) else Modifier.glass(ChipShape))
                    .clickable(role = Role.RadioButton) { onPick(option) }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    display: String,
    enabled: Boolean = true,
    onChange: (Float) -> Unit
) {
    Column(Modifier.padding(horizontal = 18.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                color = NeonPalette.TextHigh,
                modifier = Modifier.weight(1f)
            )
            Text(display, style = MonoLabel, color = NeonPalette.TextMid)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range, enabled = enabled, colors = neonSlider())
    }
}

@Composable
internal fun neonSlider() = SliderDefaults.colors(
    thumbColor = NeonPalette.Red,
    activeTrackColor = NeonPalette.Red,
    inactiveTrackColor = NeonPalette.PanelHigh
)

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 18.dp, vertical = 8.dp)
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = NeonPalette.TextHigh,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedTrackColor = NeonPalette.Red, checkedThumbColor = NeonPalette.White)
        )
    }
}
