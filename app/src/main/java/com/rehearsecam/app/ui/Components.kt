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
import androidx.compose.ui.graphics.Brush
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
    Tone.BRAND, Tone.WARNING -> Tokens.brand
    Tone.SUCCESS -> Tokens.success
    Tone.DANGER -> Tokens.destructive
    Tone.NEUTRAL -> Tokens.mutedFg
}

/** The app mark: a brand tile with a viewfinder. */
@Composable
internal fun LogoMark(size: Dp = 38.dp) {
    // The mark keeps SABER's saffron in both themes, like the launcher icon.
    Box(Modifier.size(size).clip(RoundedCornerShape(Tokens.radiusLg)).background(SaberLight.brand), contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.CenterFocusStrong, null, Modifier.size(size * .58f), tint = Color.White)
    }
}

/** The header every screen starts with: mark, name, tagline and one trailing control. */
@Composable
internal fun AppHeader(trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        LogoMark()
        Column(Modifier.weight(1f)) {
            Text("RehearseCam", style = MaterialTheme.typography.titleMedium, color = Tokens.fg,
                modifier = Modifier.semantics { heading() })
            Text("Guided camera", style = MaterialTheme.typography.bodySmall, color = Tokens.mutedFg)
        }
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

/** SABER's tracked-capitals label. */
@Composable
internal fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = Tokens.mutedFg) =
    Text(text.uppercase(), modifier, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)

/** A section label with an optional count on the right ("6 options"). */
@Composable
internal fun SectionHeader(title: String, trailing: String? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Eyebrow(title, Modifier.weight(1f), color = Tokens.fg)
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

/** SABER glass-2: a raised card with a soft top-to-bottom sheen and a hairline border. */
@Composable
internal fun GlassCard(modifier: Modifier = Modifier, padding: Dp = 18.dp, spacing: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(Tokens.radius2xl)
    Column(modifier.fillMaxWidth().clip(shape)
        .background(Brush.verticalGradient(listOf(Tokens.cardTop, Tokens.card)))
        .border(1.dp, Tokens.border, shape).padding(padding),
        verticalArrangement = Arrangement.spacedBy(spacing), content = content)
}

/** A rounded tile holding an icon, tinted by tone. */
@Composable
internal fun IconTile(icon: ImageVector, tone: Tone = Tone.BRAND, size: Dp = 34.dp) {
    val c = tone.color()
    Box(Modifier.size(size).clip(RoundedCornerShape(Tokens.radiusLg)).background(c.copy(alpha = .12f)),
        contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(size * .52f), tint = c)
    }
}

/** A stat chip: tinted icon, tracked label, value. */
@Composable
internal fun StatTile(icon: ImageVector, label: String, value: String, modifier: Modifier = Modifier, tone: Tone = Tone.BRAND) {
    val shape = RoundedCornerShape(Tokens.radiusXl)
    Row(modifier.clip(shape).background(Tokens.card).border(1.dp, Tokens.border, shape).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        IconTile(icon, tone, 32.dp)
        Column(Modifier.weight(1f)) {
            Eyebrow(label, color = Tokens.mutedFg)
            Text(value, style = MaterialTheme.typography.titleSmall, color = Tokens.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A pill badge. */
@Composable
internal fun Badge(text: String, tone: Tone = Tone.BRAND, modifier: Modifier = Modifier) {
    val c = tone.color()
    Text(text, modifier.clip(CircleShape).background(c.copy(alpha = .10f)).border(1.dp, c.copy(alpha = .30f), CircleShape)
        .padding(horizontal = 10.dp, vertical = 3.dp), style = MaterialTheme.typography.labelMedium, color = c, maxLines = 1)
}

/** The one primary button. [danger] is for recording. */
@Composable
internal fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    danger: Boolean = false, icon: ImageVector? = null) {
    Button(onClick, modifier.fillMaxWidth().height(Tokens.controlHeight), enabled = enabled,
        shape = RoundedCornerShape(Tokens.radiusXl),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (danger) Tokens.destructive else Tokens.primary,
            contentColor = if (danger) Color.White else Tokens.onPrimary,
            disabledContainerColor = Tokens.muted, disabledContentColor = Tokens.subtle),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp, pressedElevation = 0.dp)) {
        Text(text, style = MaterialTheme.typography.labelLarge)
        icon?.let { Spacer(Modifier.width(8.dp)); Icon(it, null, Modifier.size(18.dp)) }
    }
}

/** SABER's outline button: card face, hairline border. */
@Composable
internal fun OutlineButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    icon: ImageVector? = null, compact: Boolean = false, color: Color = Tokens.fg) {
    OutlinedButton(onClick, modifier.height(if (compact) 40.dp else Tokens.controlHeight), enabled = enabled,
        shape = RoundedCornerShape(if (compact) Tokens.radiusLg else Tokens.radiusXl), border = BorderStroke(1.dp, Tokens.border),
        contentPadding = PaddingValues(horizontal = if (compact) 12.dp else 18.dp),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = Tokens.card, contentColor = color,
            disabledContainerColor = Tokens.card, disabledContentColor = Tokens.subtle)) {
        icon?.let { Icon(it, null, Modifier.size(if (compact) 16.dp else 18.dp)); Spacer(Modifier.width(8.dp)) }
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

/** Mutually exclusive options in a muted track; the chosen one is a raised card. */
@Composable
internal fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit,
    modifier: Modifier = Modifier, height: Dp = 42.dp) {
    Row(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(Tokens.radiusXl)).background(Tokens.muted).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        options.forEach { option ->
            val on = option == selected
            val shape = RoundedCornerShape(Tokens.radiusLg)
            Box(Modifier.weight(1f).fillMaxHeight().clip(shape)
                .then(if (on) Modifier.background(Tokens.card).border(1.dp, Tokens.border, shape) else Modifier)
                .clickable(role = Role.RadioButton) { onSelect(option) }, contentAlignment = Alignment.Center) {
                Text(label(option), style = MaterialTheme.typography.labelMedium, color = if (on) Tokens.fg else Tokens.mutedFg)
            }
        }
    }
}

/** A selectable shot profile. */
@Composable
internal fun ChoiceCard(icon: ImageVector, title: String, detail: String, selected: Boolean, onClick: () -> Unit,
    modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(Tokens.radius2xl)
    Column(modifier.clip(shape)
        .background(if (selected) Tokens.brand.copy(alpha = if (Tokens.dark) .10f else .06f) else Tokens.card)
        .border(if (selected) 1.5.dp else 1.dp, if (selected) Tokens.brand else Tokens.border, shape)
        .clickable(role = Role.RadioButton, onClick = onClick).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            IconTile(icon, if (selected) Tone.BRAND else Tone.NEUTRAL)
            Spacer(Modifier.weight(1f))
            if (selected) Box(Modifier.size(20.dp).clip(CircleShape).background(Tokens.brand), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Check, null, Modifier.size(13.dp), tint = Tokens.onBrand)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = Tokens.fg)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = Tokens.mutedFg, minLines = 2, maxLines = 2)
        }
    }
}

/** A collapsible group, like SABER's "Advanced" sidebar section. */
@Composable
internal fun Disclosure(title: String, expanded: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier,
    icon: ImageVector? = null, content: @Composable ColumnScope.() -> Unit) {
    GlassCard(modifier.animateContentSize(), padding = 0.dp, spacing = 0.dp) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            icon?.let { Icon(it, null, Modifier.size(20.dp), tint = Tokens.mutedFg) }
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = Tokens.fg)
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = Tokens.mutedFg)
        }
        if (expanded) Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
internal fun Divider() = HorizontalDivider(thickness = 1.dp, color = Tokens.border)

/** A score from 0 to 1 as a labelled bar. */
@Composable
internal fun ScoreRow(label: String, value: Float) {
    val tone = if (value >= .8f) Tone.SUCCESS else if (value >= .5f) Tone.BRAND else Tone.DANGER
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Tokens.fg)
            Text("${(value * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = tone.color())
        }
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Tokens.muted)) {
            Box(Modifier.fillMaxWidth(value.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(tone.color()))
        }
    }
}

/** A one-line status message, tinted by tone. */
@Composable
internal fun Notice(text: String, modifier: Modifier = Modifier, tone: Tone = Tone.NEUTRAL, icon: ImageVector? = null) {
    val c = tone.color()
    val shape = RoundedCornerShape(Tokens.radiusXl)
    Row(modifier.fillMaxWidth().clip(shape)
        .background(if (tone == Tone.NEUTRAL) Tokens.muted else c.copy(alpha = .08f))
        .border(1.dp, if (tone == Tone.NEUTRAL) Tokens.border else c.copy(alpha = .25f), shape)
        .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        (icon ?: if (tone == Tone.NEUTRAL) Icons.Outlined.Info else Icons.Outlined.ErrorOutline).let {
            Icon(it, null, Modifier.size(18.dp), tint = if (tone == Tone.NEUTRAL) Tokens.mutedFg else c)
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = if (tone == Tone.NEUTRAL) Tokens.fg else c)
    }
}

@Composable
internal fun BrandSwitch(checked: Boolean, onChange: (Boolean) -> Unit) = Switch(checked, onChange,
    colors = SwitchDefaults.colors(checkedTrackColor = Tokens.brand, checkedThumbColor = Color.White,
        checkedBorderColor = Tokens.brand, uncheckedTrackColor = Tokens.muted, uncheckedBorderColor = Tokens.border,
        uncheckedThumbColor = Tokens.subtle))

/** The session's steps. */
internal val steps = listOf(
    SessionState.PREFLIGHT to "Checks", SessionState.SETUP to "Setup", SessionState.REHEARSAL to "Rehearsal",
    SessionState.ARMED to "Ready", SessionState.CAPTURE to "Recording", SessionState.REVIEW to "Review")

internal fun stepName(stage: SessionState) = steps.firstOrNull { it.first == stage }?.second ?: "Home"

/** The current step as a card: name, position badge and a segmented track. */
@Composable
internal fun StepCard(title: String, stage: SessionState) {
    val index = steps.indexOfFirst { it.first == stage }.coerceAtLeast(0)
    val recording = stage == SessionState.CAPTURE
    GlassCard(spacing = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Eyebrow(title)
                Heading(steps[index].second)
            }
            Badge("Step ${index + 1} of ${steps.size}", if (recording) Tone.DANGER else Tone.BRAND)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            steps.forEachIndexed { i, _ ->
                Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(when {
                    i < index -> Tokens.brand.copy(alpha = .45f)
                    i == index -> if (recording) Tokens.destructive else Tokens.brand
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
