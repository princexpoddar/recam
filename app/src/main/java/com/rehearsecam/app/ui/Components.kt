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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rehearsecam.contracts.SessionState

/** The bar every screen starts with: the wordmark and one trailing control. */
@Composable
internal fun TopBar(trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("RehearseCam", style = MaterialTheme.typography.titleMedium, color = Tokens.ink,
            modifier = Modifier.semantics { heading() })
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

@Composable
internal fun Heading(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, color = Tokens.ink)

@Composable
internal fun Lede(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = Tokens.ink2)

@Composable
internal fun Label(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.labelMedium, color = Tokens.ink2)

@Composable
internal fun Caption(text: String, modifier: Modifier = Modifier, color: Color = Tokens.ink3) =
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = color)

/** The one primary button style. [danger] is for recording. */
@Composable
internal fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    danger: Boolean = false) {
    Button(onClick, modifier.fillMaxWidth().height(Tokens.controlHeight), enabled = enabled,
        shape = RoundedCornerShape(Tokens.radiusControl),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (danger) Tokens.record else Tokens.ink,
            contentColor = if (danger) Tokens.ink else Tokens.onInk,
            disabledContainerColor = Tokens.paper3, disabledContentColor = Tokens.ink3)) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    compact: Boolean = false) {
    OutlinedButton(onClick, modifier.height(if (compact) 40.dp else Tokens.controlHeight), enabled = enabled,
        shape = RoundedCornerShape(Tokens.radiusControl), border = BorderStroke(1.dp, Tokens.rule),
        contentPadding = PaddingValues(horizontal = if (compact) 14.dp else 18.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Tokens.ink, disabledContentColor = Tokens.ink3)) {
        Text(text, style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    color: Color = Tokens.ink2, inline: Boolean = false) {
    TextButton(onClick, modifier, enabled = enabled, shape = RoundedCornerShape(Tokens.radiusControl),
        contentPadding = if (inline) PaddingValues(0.dp) else ButtonDefaults.TextButtonContentPadding,
        colors = ButtonDefaults.textButtonColors(contentColor = color, disabledContentColor = Tokens.ink3)) {
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}

/** A raised group of related content. Never nested inside another panel. */
@Composable
internal fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(Tokens.radiusCard)).background(Tokens.paper2)
        .border(1.dp, Tokens.rule, RoundedCornerShape(Tokens.radiusCard)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

/** A labelled group without a surface. */
@Composable
internal fun Section(label: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Label(label)
        content()
    }
}

/** Mutually exclusive options in one track. */
@Composable
internal fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit,
    modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(Tokens.radiusControl)).background(Tokens.paper2)
        .border(1.dp, Tokens.rule, RoundedCornerShape(Tokens.radiusControl)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { option ->
            val on = option == selected
            Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(8.dp))
                .background(if (on) Tokens.paper3 else Color.Transparent)
                .clickable(role = Role.RadioButton) { onSelect(option) }, contentAlignment = Alignment.Center) {
                Text(label(option), style = MaterialTheme.typography.labelMedium, color = if (on) Tokens.ink else Tokens.ink2)
            }
        }
    }
}

/** A selectable card with a title and one line of explanation. */
@Composable
internal fun ChoiceCard(title: String, detail: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(Tokens.radiusCard)
    Column(modifier.clip(shape).background(if (selected) Tokens.paper3 else Tokens.paper2)
        .border(if (selected) 1.5.dp else 1.dp, if (selected) Tokens.ink else Tokens.rule, shape)
        .clickable(role = Role.RadioButton, onClick = onClick).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = Tokens.ink)
            if (selected) Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = Tokens.ink)
        }
        Text(detail, style = MaterialTheme.typography.bodySmall, color = Tokens.ink2, minLines = 2, maxLines = 2)
    }
}

/** A check result: passed (green tick), needs attention (amber), or still measuring (null). */
@Composable
internal fun CheckRow(text: String, ok: Boolean?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(22.dp).clip(CircleShape).background(
            when (ok) { true -> Tokens.good.copy(alpha = .16f); false -> Tokens.accent.copy(alpha = .16f); null -> Tokens.paper3 }),
            contentAlignment = Alignment.Center) {
            when (ok) {
                true -> Icon(Icons.Filled.Check, null, Modifier.size(14.dp), tint = Tokens.good)
                false -> Icon(Icons.Filled.Warning, null, Modifier.size(13.dp), tint = Tokens.accent)
                null -> {}
            }
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = if (ok == false) Tokens.ink else Tokens.ink2)
    }
}

/** A collapsible group header. */
@Composable
internal fun Disclosure(title: String, expanded: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().animateContentSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Tokens.radiusControl)).clickable(onClick = onToggle)
            .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = Tokens.ink)
            Icon(if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null, tint = Tokens.ink2)
        }
        if (expanded) content()
    }
}

@Composable
internal fun Divider() = HorizontalDivider(thickness = 1.dp, color = Tokens.rule)

/** A score from 0 to 1 drawn as a bar. */
@Composable
internal fun ScoreRow(label: String, value: Float) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Tokens.ink2)
            Text("${(value * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = Tokens.ink)
        }
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Tokens.paper3)) {
            Box(Modifier.fillMaxWidth(value.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape)
                .background(if (value >= .8f) Tokens.good else if (value >= .5f) Tokens.ink2 else Tokens.accent))
        }
    }
}

/** A short status line, tinted by what it means. */
@Composable
internal fun Notice(text: String, modifier: Modifier = Modifier, warning: Boolean = false) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(Tokens.radiusControl))
        .background(if (warning) Tokens.accent.copy(alpha = .12f) else Tokens.paper2).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = if (warning) Tokens.accent else Tokens.ink2)
    }
}

/** The session's steps, as a thin segmented track with the current step named. */
internal val steps = listOf(
    SessionState.PREFLIGHT to "Checks", SessionState.SETUP to "Setup", SessionState.REHEARSAL to "Rehearsal",
    SessionState.ARMED to "Ready", SessionState.CAPTURE to "Recording", SessionState.REVIEW to "Review")

@Composable
internal fun StepTrack(stage: SessionState) {
    val index = steps.indexOfFirst { it.first == stage }.coerceAtLeast(0)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            steps.forEachIndexed { i, _ ->
                Box(Modifier.weight(1f).height(3.dp).clip(CircleShape).background(
                    when { i < index -> Tokens.ink2; i == index -> if (stage == SessionState.CAPTURE) Tokens.record else Tokens.ink
                        else -> Tokens.paper3 }))
            }
        }
        Text("Step ${index + 1} of ${steps.size}: ${steps[index].second}", style = MaterialTheme.typography.labelMedium,
            color = Tokens.ink2)
    }
}

/** Milliseconds as m:ss. */
internal fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}

/** A code like LIMB_OUT as "Limb out". */
internal fun humanize(code: String) = code.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
