package com.rehearsecam.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.DirectionsRun
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rehearsecam.contracts.Profile
import com.rehearsecam.contracts.SessionState

/** What a status element means. Each tone has a soft tint and a strong colour. */
internal enum class Tone { BRAND, SUCCESS, WARNING, DANGER, NEUTRAL }

@Composable
internal fun Tone.color(): Color = when (this) {
    Tone.BRAND -> Tokens.fg
    Tone.WARNING -> Color(0xFFE2A336)
    Tone.SUCCESS -> Tokens.success
    Tone.DANGER -> Tokens.destructive
    Tone.NEUTRAL -> Tokens.mutedFg
}

/** The tally light: the app's one red, lit when the camera is live. */
@Composable
internal fun TallyDot(size: Dp = 8.dp, lit: Boolean = true) =
    Box(Modifier.size(size).clip(CircleShape).background(if (lit) Tokens.tally else Tokens.subtle))

/** The wordmark with its tally light. */
@Composable
internal fun LogoMark(size: Dp = 38.dp) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TallyDot(8.dp)
        Text("Solake", style = MaterialTheme.typography.titleLarge, color = Tokens.fg, modifier = Modifier.semantics { heading() })
    }
}

/** The header every screen starts with: wordmark and one trailing control. */
@Composable
internal fun AppHeader(trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.weight(1f)) { LogoMark() }
        trailing()
    }
}

/** "Session › Dance › Rehearsal". The last item is the current page. */
@Composable
internal fun Breadcrumb(items: List<String>) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEachIndexed { i, item ->
            if (i > 0) Icon(Icons.Outlined.ChevronRight, null, Modifier.size(16.dp), tint = Tokens.subtle)
            Text(item, style = MaterialTheme.typography.bodyMedium, color = if (i == items.lastIndex) Tokens.fg else Tokens.mutedFg)
        }
    }
}

/** A small section label in sentence case. */
@Composable
internal fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = Tokens.mutedFg) =
    Text(text, modifier, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)

/** A section label with an optional count on the right ("6 options"). */
@Composable
internal fun SectionHeader(title: String, trailing: String? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = Tokens.fg)
        trailing?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Tokens.mutedFg) }
    }
}

@Composable
internal fun Heading(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, color = Tokens.fg)

@Composable
internal fun Lede(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = Tokens.mutedFg)

@Composable
internal fun Caption(text: String, modifier: Modifier = Modifier, color: Color = Tokens.mutedFg) =
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = color)

/** A raised surface: one step up from the ground, a hairline edge, no sheen. */
@Composable
internal fun GlassCard(modifier: Modifier = Modifier, padding: Dp = 20.dp, spacing: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(Tokens.radius2xl)
    Column(modifier.fillMaxWidth().clip(shape).background(Tokens.card).border(1.dp, Tokens.border, shape).padding(padding),
        verticalArrangement = Arrangement.spacedBy(spacing), content = content)
}

/** An icon in a quiet square, in the text colour of its tone. */
@Composable
internal fun IconTile(icon: ImageVector, tone: Tone = Tone.NEUTRAL, size: Dp = 36.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(Tokens.radiusLg)).background(Tokens.muted), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(18.dp), tint = if (tone == Tone.NEUTRAL || tone == Tone.BRAND) Tokens.mutedFg else tone.color())
    }
}

/** A label and its value. */
@Composable
internal fun StatTile(icon: ImageVector, label: String, value: String, modifier: Modifier = Modifier, tone: Tone = Tone.BRAND) {
    val shape = RoundedCornerShape(Tokens.radiusXl)
    Column(modifier.clip(shape).background(Tokens.card).border(1.dp, Tokens.border, shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = Tokens.mutedFg, maxLines = 1)
        Text(value, style = MaterialTheme.typography.titleSmall, color = if (tone == Tone.DANGER || tone == Tone.WARNING) tone.color() else Tokens.fg,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Quiet meta text in a small surface step. */
@Composable
internal fun Badge(text: String, tone: Tone = Tone.BRAND, modifier: Modifier = Modifier) {
    Text(text, modifier.clip(RoundedCornerShape(Tokens.radiusSm)).background(Tokens.muted)
        .padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall,
        color = if (tone == Tone.DANGER || tone == Tone.WARNING || tone == Tone.SUCCESS) tone.color() else Tokens.mutedFg, maxLines = 1)
}

/** The one primary button: off-white with dark text. [danger] is for recording. */
@Composable
internal fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    danger: Boolean = false, icon: ImageVector? = null) {
    Button(onClick, modifier.fillMaxWidth().height(Tokens.controlHeight), enabled = enabled,
        shape = RoundedCornerShape(Tokens.radiusLg),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (danger) Tokens.tally else Tokens.primary,
            contentColor = if (danger) Color.White else Tokens.onPrimary,
            disabledContainerColor = Tokens.muted, disabledContentColor = Tokens.subtle),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp, pressedElevation = 0.dp)) {
        icon?.let { Icon(it, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** A secondary button: no fill, a hairline edge. */
@Composable
internal fun OutlineButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    icon: ImageVector? = null, compact: Boolean = false, color: Color = Tokens.fg) {
    OutlinedButton(onClick, modifier.height(if (compact) 40.dp else Tokens.controlHeight), enabled = enabled,
        shape = RoundedCornerShape(Tokens.radiusLg), border = BorderStroke(1.dp, Tokens.fg.copy(alpha = .16f)),
        contentPadding = PaddingValues(horizontal = if (compact) 12.dp else 16.dp),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.Transparent, contentColor = color,
            disabledContainerColor = Color.Transparent, disabledContentColor = Tokens.subtle)) {
        icon?.let { Icon(it, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun GhostButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    color: Color = Tokens.mutedFg, icon: ImageVector? = null, inline: Boolean = false) {
    TextButton(onClick, modifier, enabled = enabled, shape = RoundedCornerShape(Tokens.radiusLg),
        contentPadding = if (inline) PaddingValues(0.dp) else ButtonDefaults.TextButtonContentPadding,
        colors = ButtonDefaults.textButtonColors(contentColor = color, disabledContentColor = Tokens.subtle)) {
        icon?.let { Icon(it, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)) }
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}

/** Mutually exclusive options in a muted track; the chosen one is one surface step up. */
@Composable
internal fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit,
    modifier: Modifier = Modifier, height: Dp = 40.dp) {
    Row(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(Tokens.radiusLg)).background(Tokens.muted).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { option ->
            val on = option == selected
            val shape = RoundedCornerShape(Tokens.radiusSm + 2.dp)
            Box(Modifier.weight(1f).fillMaxHeight().clip(shape)
                .then(if (on) Modifier.background(Tokens.fg.copy(alpha = .12f)) else Modifier)
                .clickable(role = Role.RadioButton) { onSelect(option) }, contentAlignment = Alignment.Center) {
                Text(label(option), style = MaterialTheme.typography.labelMedium, color = if (on) Tokens.fg else Tokens.mutedFg)
            }
        }
    }
}

/** A selectable shot profile: icon, name and what it frames. */
@Composable
internal fun ChoiceCard(icon: ImageVector, title: String, detail: String, selected: Boolean, onClick: () -> Unit,
    modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(Tokens.radius2xl)
    Column(modifier.clip(shape)
        .background(if (selected) Tokens.muted else Tokens.card)
        .border(1.dp, if (selected) Tokens.fg.copy(alpha = .5f) else Tokens.border, shape)
        .clickable(role = Role.RadioButton, onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, Modifier.size(20.dp), tint = if (selected) Tokens.fg else Tokens.mutedFg)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = Tokens.fg)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = Tokens.mutedFg, minLines = 2, maxLines = 2)
        }
    }
}

/** A collapsible row. Groups of these read as one settings list. */
@Composable
internal fun Disclosure(title: String, expanded: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier,
    icon: ImageVector? = null, content: @Composable ColumnScope.() -> Unit) {
    GlassCard(modifier.animateContentSize(), padding = 0.dp, spacing = 0.dp) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = onToggle).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            icon?.let { Icon(it, null, Modifier.size(18.dp), tint = Tokens.mutedFg) }
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = Tokens.fg)
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(18.dp), tint = Tokens.subtle)
        }
        if (expanded) Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
internal fun Divider() = HorizontalDivider(thickness = 1.dp, color = Tokens.border)

/** A score from 0 to 1 as a labelled bar. Only a weak score gets colour. */
@Composable
internal fun ScoreRow(label: String, value: Float) {
    val low = value < .5f
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Tokens.fg)
            Text("${(value * 100).toInt()}%", style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = if (low) Tokens.destructive else Tokens.mutedFg)
        }
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Tokens.muted)) {
            Box(Modifier.fillMaxWidth(value.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape)
                .background(if (low) Tokens.destructive else Tokens.fg.copy(alpha = .7f)))
        }
    }
}

/** A one-line status message. Neutral messages are plain text; warnings carry their colour. */
@Composable
internal fun Notice(text: String, modifier: Modifier = Modifier, tone: Tone = Tone.NEUTRAL, icon: ImageVector? = null) {
    val c = tone.color()
    Row(modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        (icon ?: if (tone == Tone.NEUTRAL) Icons.Outlined.Info else Icons.Outlined.ErrorOutline).let {
            Icon(it, null, Modifier.padding(top = 1.dp).size(18.dp), tint = if (tone == Tone.NEUTRAL) Tokens.subtle else c)
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = if (tone == Tone.NEUTRAL) Tokens.mutedFg else c)
    }
}

@Composable
internal fun BrandSwitch(checked: Boolean, onChange: (Boolean) -> Unit) = Switch(checked, onChange,
    colors = SwitchDefaults.colors(checkedTrackColor = Tokens.fg, checkedThumbColor = Tokens.background,
        checkedBorderColor = Tokens.fg, uncheckedTrackColor = Tokens.muted, uncheckedBorderColor = Tokens.fg.copy(alpha = .16f),
        uncheckedThumbColor = Tokens.subtle))

/** The session's steps. */
internal val steps = listOf(
    SessionState.PREFLIGHT to "Checks", SessionState.SETUP to "Setup", SessionState.REHEARSAL to "Rehearsal",
    SessionState.ARMED to "Ready", SessionState.CAPTURE to "Recording", SessionState.REVIEW to "Review")

internal fun stepName(stage: SessionState) = steps.firstOrNull { it.first == stage }?.second ?: "Home"

/** The current step: its name and a thin track of all steps. */
@Composable
internal fun StepCard(title: String, stage: SessionState) {
    val index = steps.indexOfFirst { it.first == stage }.coerceAtLeast(0)
    val recording = stage == SessionState.CAPTURE
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(steps[index].second, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium, color = Tokens.fg)
            Text("${index + 1} of ${steps.size}", style = MaterialTheme.typography.bodySmall, color = Tokens.mutedFg)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            steps.forEachIndexed { i, _ ->
                Box(Modifier.weight(1f).height(2.dp).clip(CircleShape).background(when {
                    i == index && recording -> Tokens.tally
                    i <= index -> Tokens.fg.copy(alpha = if (i == index) 1f else .4f)
                    else -> Tokens.muted
                }))
            }
        }
    }
}

/** The icon for each shot profile. */
internal fun profileIcon(profile: Profile): ImageVector = when (profile) {
    Profile.DANCE -> Icons.AutoMirrored.Outlined.DirectionsRun
    Profile.SIGN -> Icons.Outlined.SignLanguage
    Profile.TALK -> Icons.Outlined.RecordVoiceOver
    Profile.TRAVEL -> Icons.Outlined.Landscape
    Profile.COOKING -> Icons.Outlined.Restaurant
    Profile.PRODUCT -> Icons.Outlined.Inventory2
}

internal val arrowIcon = Icons.AutoMirrored.Outlined.ArrowForward

/** Milliseconds as m:ss. */
internal fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}

/** A code like LIMB_OUT as "Limb out". */
internal fun humanize(code: String) = code.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
