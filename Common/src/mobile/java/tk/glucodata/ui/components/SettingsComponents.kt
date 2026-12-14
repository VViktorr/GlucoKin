package tk.glucodata.ui.components

import tk.glucodata.ui.listSpacing
import tk.glucodata.ui.designsystem.controlStiffness
import tk.glucodata.ui.designsystem.Area
import tk.glucodata.ui.designsystem.LocalArea
import tk.glucodata.ui.designsystem.effectControls
import tk.glucodata.ui.designsystem.LocalSkin
import tk.glucodata.ui.designsystem.radius
import tk.glucodata.ui.designsystem.spacing

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import tk.glucodata.ui.components.AppIcon as Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import tk.glucodata.R
import tk.glucodata.ui.symbols.Symbols

/**
 * A settings row that opens its own content underneath, inside the same card:
 * header, divider, then the content. Extracted from the glucose range screen,
 * which is where this shape was already established.
 */
@Composable
fun ExpandableSettingsCard(
    title: String,
    summary: String,
    icon: ImageVector,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    position: CardPosition,
    iconTint: Color? = null,
    modifier: Modifier = Modifier,
    customizationEnabled: Boolean = true,
    onCustomizationChange: ((Boolean) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val tint = iconTint ?: MaterialTheme.colorScheme.primary
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(stiffness = controlStiffness()),
        label = "expandableSettingsChevron"
    )

    val highlighted = onCustomizationChange != null && expanded
    val colors = MaterialTheme.colorScheme
    Surface(
        border = settingsCardBorder(),
        shadowElevation = settingsCardShadow(),
        modifier = modifier.fillMaxWidth(),
        shape = cardShape(position, settingsRadius()),
        color = if (highlighted) colors.surfaceContainerLow else colors.surfaceContainerHigh
    ) {
        Column {
            AdaptiveTrailingRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (highlighted) Modifier.background(
                        colors.primary.copy(alpha = 0.10f).compositeOver(colors.surfaceContainerHigh)
                    ) else Modifier)
                    .clickable(enabled = customizationEnabled) { onExpandedChange(!expanded) }
                    .heightIn(min = listSpacing(72.dp, 56.dp))
                    .padding(horizontal = LocalSkin.current.spacing, vertical = listSpacing(16.dp, 6.dp)),
                trailingContent = {
                    if (onCustomizationChange != null) {
                        NavSwitchControls(
                            checked = customizationEnabled,
                            onCheckedChange = onCustomizationChange,
                            label = title,
                            arrowModifier = Modifier.graphicsLayer { rotationZ = chevronRotation / 2f },
                            arrowEnabled = customizationEnabled,
                            expanded = expanded
                        )
                    } else {
                        Icon(
                            imageVector = Symbols.ExpandMoreFilled,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                alpha = if (customizationEnabled) 1f else .38f),
                            modifier = Modifier.graphicsLayer { rotationZ = chevronRotation }
                        )
                    }
                }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconTile(icon = icon, tint = tint, motionTrigger = expanded)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = title, style = MaterialTheme.typography.titleMedium)
                        if (summary.isNotBlank()) Text(
                            modifier = Modifier.padding(top = 2.dp),
                            text = summary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = if (onCustomizationChange == null) 1 else Int.MAX_VALUE,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = LocalSkin.current.spacing,
                            vertical = if (onCustomizationChange != null) listSpacing(16.dp, 10.dp) else listSpacing(12.dp, 4.dp)),
                        verticalArrangement = Arrangement.spacedBy(listSpacing(16.dp, 6.dp))
                    ) {
                        content()
                    }
                }
            }
        }
    }
}

/**
 * The switch-headed sibling of [ExpandableSettingsCard]: turning it on is what
 * reveals the content, because the content only exists to serve that choice.
 * Same card, same divider, so a page can mix the two without looking mixed.
 */
@Composable
fun DisclosingSwitchCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    position: CardPosition,
    iconTint: Color? = null,
    enabled: Boolean = true,
    searchAnchor: String? = null,
    content: @Composable () -> Unit,
) {
    val tint = iconTint ?: MaterialTheme.colorScheme.primary
    Surface(
        border = settingsCardBorder(),
        shadowElevation = settingsCardShadow(),
        modifier = Modifier.fillMaxWidth().settingsSearchAnchor(searchAnchor, cardShape(position, settingsRadius())),
        shape = cardShape(position, settingsRadius()),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column {
            AdaptiveTrailingRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = enabled) { onCheckedChange(!checked) }
                    .heightIn(min = listSpacing(72.dp, 56.dp))
                    .padding(horizontal = LocalSkin.current.spacing, vertical = listSpacing(16.dp, 6.dp)),
                trailingContent = {
                    StyledSwitch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
                }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconTile(icon = icon, tint = tint, motionTrigger = checked)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            modifier = Modifier.padding(top = 2.dp),
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = checked,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )
                    Column(
                        modifier = Modifier.padding(horizontal = LocalSkin.current.spacing, vertical = listSpacing(12.dp, 4.dp)),
                        verticalArrangement = Arrangement.spacedBy(listSpacing(16.dp, 6.dp))
                    ) {
                        content()
                    }
                }
            }
        }
    }
}

@Composable
fun SectionLabel(text: String, isError: Boolean = false, topPadding: Dp = 24.dp, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(top = listSpacing(topPadding, topPadding * 0.5f), bottom = listSpacing(8.dp, 4.dp))
    )
}

enum class CardPosition {
    SINGLE, // All corners rounded
    TOP,    // Top corners rounded
    MIDDLE, // No corners rounded
    BOTTOM  // Bottom corners rounded
}

fun cardShape(position: CardPosition, radius: Dp = 12.dp): RoundedCornerShape {
    return when (position) {
        CardPosition.SINGLE -> RoundedCornerShape(radius)
        CardPosition.TOP -> RoundedCornerShape(topStart = radius, topEnd = radius, bottomStart = 4.dp, bottomEnd = 4.dp)
        CardPosition.MIDDLE -> RoundedCornerShape(4.dp)
        CardPosition.BOTTOM -> RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = radius, bottomEnd = radius)
    }
}

/**
 * [cardShape] for a row whose position changes at runtime, because the group it
 * belongs to grows or shrinks. Without this the row snaps between a rounded and
 * a square edge in a single frame while the neighbour beside it is still sliding
 * open, which reads as a glitch rather than as one group re-forming.
 */
@Composable
fun animatedCardShape(position: CardPosition, radius: Dp = 12.dp): RoundedCornerShape {
    val spec = spring<Dp>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = controlStiffness(Spring.StiffnessMediumLow)
    )
    val topTarget = when (position) {
        CardPosition.SINGLE, CardPosition.TOP -> radius
        CardPosition.MIDDLE, CardPosition.BOTTOM -> 4.dp
    }
    val bottomTarget = when (position) {
        CardPosition.SINGLE, CardPosition.BOTTOM -> radius
        CardPosition.TOP, CardPosition.MIDDLE -> 4.dp
    }
    val top by animateDpAsState(topTarget, spec, label = "cardTopRadius")
    val bottom by animateDpAsState(bottomTarget, spec, label = "cardBottomRadius")
    return RoundedCornerShape(
        topStart = top,
        topEnd = top,
        bottomStart = bottom,
        bottomEnd = bottom
    )
}

@Composable
fun SettingsItem(
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    icon: ImageVector? = null,
    iconTint: Color? = null, // Added tint
    trailingContent: (@Composable () -> Unit)? = null,
    position: CardPosition = CardPosition.SINGLE,
    animatePosition: Boolean = false,
    modifier: Modifier = Modifier,
    subtitleStyle: TextStyle? = null,
    searchAnchor: String? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) = SettingsItem(
    title = AnnotatedString(title),
    subtitle = subtitle?.let(::AnnotatedString),
    onClick = onClick,
    icon = icon,
    iconTint = iconTint,
    trailingContent = trailingContent,
    position = position,
    animatePosition = animatePosition,
    modifier = modifier,
    subtitleStyle = subtitleStyle,
    searchAnchor = searchAnchor,
    containerColor = containerColor,
)

/** The same row with styled text, for a search result that marks the words it matched. */
@Composable
fun SettingsItem(
    title: AnnotatedString,
    subtitle: AnnotatedString?,
    onClick: (() -> Unit)? = null,
    icon: ImageVector? = null,
    iconTint: Color? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    position: CardPosition = CardPosition.SINGLE,
    animatePosition: Boolean = false,
    modifier: Modifier = Modifier,
    subtitleStyle: TextStyle? = null,
    searchAnchor: String? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) {
    val iconPress = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val shape = if (animatePosition) animatedCardShape(position, settingsRadius()) else cardShape(position, settingsRadius())
    Surface(
        border = settingsCardBorder(),
        shadowElevation = settingsCardShadow(),
        onClick = onClick ?: {},
        interactionSource = iconPress,
        enabled = onClick != null,
        modifier = modifier
            .fillMaxWidth()
            .settingsSearchAnchor(searchAnchor, shape),
        shape = shape,
        color = containerColor
    ) {
        AdaptiveTrailingRow(
            modifier = Modifier
                .heightIn(min = listSpacing(72.dp, 56.dp))
                .padding(horizontal = LocalSkin.current.spacing, vertical = listSpacing(16.dp, 6.dp)), // Coherent spacing
            trailingContent = {
                if (trailingContent != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) { trailingContent() }
                }
            }
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    val tint = iconTint ?: MaterialTheme.colorScheme.primary
                    IconTile(
                        icon = icon,
                        tint = tint,
                        motionTrigger = iconPress.collectIsPressedAsState().value,
                    )
                    Spacer(Modifier.width(IconTileDefaults.Gap))
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium) // Heavier weight (500) for legibility
                    if (subtitle != null) {
                        Text(
                            subtitle,
                            style = subtitleStyle ?: MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

/**
 * A row that does two jobs: the body opens a screen, the switch turns the feature off
 * without going there. The chevron marks that split, and that is the only thing it is
 * for — on a plain row the whole surface is already the target, so an arrow there says
 * nothing the tap does not already say.
 */
@Composable
fun SettingsNavSwitchItem(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onClick: () -> Unit,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color? = null,
    position: CardPosition = CardPosition.SINGLE,
    animatePosition: Boolean = false,
    switchEnabled: Boolean = true,
    modifier: Modifier = Modifier,
    searchAnchor: String? = null,
) {
    SettingsItem(
        title = title,
        subtitle = subtitle,
        icon = icon,
        iconTint = iconTint,
        onClick = onClick,
        position = position,
        animatePosition = animatePosition,
        modifier = modifier,
        searchAnchor = searchAnchor,
        trailingContent = {
            NavSwitchControls(checked, onCheckedChange, title, switchEnabled)
        }
    )
}

@Composable
private fun NavSwitchControls(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
    switchEnabled: Boolean = true,
    arrowModifier: Modifier = Modifier,
    arrowEnabled: Boolean = true,
    expanded: Boolean = false,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val tint = if (expanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        Icon(
            imageVector = Symbols.ChevronRightFilled,
            contentDescription = null,
            modifier = arrowModifier,
            tint = if (arrowEnabled) tint else tint.copy(alpha = .38f)
        )
        Spacer(Modifier.width(8.dp))
        VerticalDivider(
            modifier = Modifier.height(30.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
        )
        Spacer(Modifier.width(8.dp))
        StyledSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = switchEnabled,
            modifier = Modifier.semantics { contentDescription = label }
        )
    }
}

@Composable
fun SettingsSwitchItem(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector? = null,
    iconTint: Color? = null,
    position: CardPosition = CardPosition.SINGLE,
    animatePosition: Boolean = false,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    subtitleStyle: TextStyle? = null,
    searchAnchor: String? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) {
    SettingsItem(
        title = title,
        subtitle = subtitle,
        icon = icon,
        iconTint = iconTint,
        onClick = if (enabled) {
            { onCheckedChange(!checked) }
        } else {
            null
        },
        modifier = modifier,
        subtitleStyle = subtitleStyle,
        searchAnchor = searchAnchor,
        containerColor = containerColor,
        trailingContent = {
            StyledSwitch(
                checked = checked,
                onCheckedChange = null, // Handled by parent click
                enabled = enabled
            )
        },
        position = position,
        animatePosition = animatePosition
    )
}

@Composable
fun MasterSwitchCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    enabled: Boolean = true,
) {
    Surface(
        border = settingsCardBorder(),
        shadowElevation = settingsCardShadow(),
        modifier = modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            ),
        shape = cardShape(CardPosition.SINGLE, settingsRadius()),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        AdaptiveTrailingRow(
            modifier = Modifier
                .heightIn(min = listSpacing(56.dp, 48.dp))
                .padding(horizontal = LocalSkin.current.spacing, vertical = listSpacing(8.dp, 4.dp)),
            trailingContent = {
                StyledSwitch(checked = checked, onCheckedChange = null, enabled = enabled)
            },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(
                    icon = icon,
                    motionTrigger = checked,
                    tint = if (checked) iconTint else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(IconTileDefaults.Gap))
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * The controls of one settings section that are not list rows (choices, sliders), together
 * in one card of the section's group: each a label over its control, at the rows' 16dp
 * inset. Switches stay rows around it.
 */
@Composable
fun SettingsControlsCard(
    position: CardPosition = CardPosition.SINGLE,
    animatePosition: Boolean = false,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        border = settingsCardBorder(),
        shadowElevation = settingsCardShadow(),
        modifier = modifier.fillMaxWidth(),
        shape = if (animatePosition) animatedCardShape(position, settingsRadius()) else cardShape(position, settingsRadius()),
        color = containerColor
    ) {
        // A slider's touch target leaves ~14dp under its track and a choice keeps 12dp
        // under its buttons, so the bottom padding and the gaps are 8dp, not 16.
        Column(
            modifier = Modifier
                .animateContentSize(animationSpec = spring(stiffness = controlStiffness(Spring.StiffnessMediumLow)))
                .padding(start = LocalSkin.current.spacing, end = LocalSkin.current.spacing, top = listSpacing(16.dp, 6.dp), bottom = listSpacing(8.dp, 4.dp)),
            verticalArrangement = Arrangement.spacedBy(listSpacing(8.dp, 4.dp)),
            content = content
        )
    }
}

// A control inside a [SettingsControlsCard] sits in the card's 16dp padding; its search
// mark grows into half of it, so it frames the control without touching the card edge.
private val SearchAnchorInCardShape = RoundedCornerShape(12.dp)
private val SearchAnchorInCardOutset = 8.dp

/**
 * A slider in a [SettingsControlsCard], under a [SliderHeader]: [title] at the start,
 * [valueText] at the end. The header shows the value, so the track draws no tick per step:
 * at 10-50 steps they are a row of dots.
 */
@Composable
fun SettingsSlider(
    title: String,
    valueText: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    modifier: Modifier = Modifier,
    searchAnchor: String? = null,
    onValueChangeFinished: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    Column(
    modifier = modifier
        .fillMaxWidth()
        .settingsSearchAnchor(
            searchAnchor,
            SearchAnchorInCardShape,
            outset = SearchAnchorInCardOutset
        ),
    verticalArrangement = Arrangement.spacedBy(SliderHeaderGap)
    ) {
    SliderHeader(label = title, value = valueText, enabled = enabled)
        ControlledSlider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            enabled = enabled,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/**
 * A choice between a few short options in a [SettingsControlsCard]: the title over a
 * [tk.glucodata.ui.util.ConnectedButtonGroup]. With [multiSelect], [selectedOptions] holds
 * the checked ones, which carry a check mark. [maxItemsPerRow] keeps longer lists in
 * aligned rows. [titleTrailingContent] can hold a help button without enlarging the heading.
 */
@Composable
fun <T> SettingsChoice(
    title: String,
    options: List<T>,
    labels: List<String>,
    onOptionSelected: (T) -> Unit,
    selectedOption: T? = null,
    selectedOptions: List<T> = emptyList(),
    multiSelect: Boolean = false,
    modifier: Modifier = Modifier,
    maxItemsPerRow: Int = Int.MAX_VALUE,
    titleTrailingContent: (@Composable () -> Unit)? = null,
    searchAnchor: String? = null,
) {
    // The bottom padding matches the room a slider leaves under its track.
    Column(
        modifier = modifier
            .fillMaxWidth()
            .settingsSearchAnchor(searchAnchor, SearchAnchorInCardShape, outset = SearchAnchorInCardOutset)
            .padding(bottom = listSpacing(12.dp, 4.dp)),
        verticalArrangement = Arrangement.spacedBy(listSpacing(8.dp, 6.dp))
    ) {
        if (titleTrailingContent == null) {
            Text(title, style = MaterialTheme.typography.labelMedium)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                // Let a 48dp help target extend into the card inset and title gap,
                // keeping the same title height as the other settings choices.
                Box(Modifier.height(24.dp).wrapContentHeight(unbounded = true)) {
                    titleTrailingContent()
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(listSpacing(8.dp, 4.dp))) {
            options.chunked(maxItemsPerRow).forEach { row ->
                tk.glucodata.ui.util.ConnectedButtonGroup(
                    options = row,
                    selectedOption = selectedOption,
                    selectedOptions = selectedOptions,
                    multiSelect = multiSelect,
                    onOptionSelected = onOptionSelected,
                    label = {},
                    labelText = { labels[options.indexOf(it)] },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
fun DangerItem(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    position: CardPosition = CardPosition.SINGLE,
    severity: DangerSeverity = DangerSeverity.HIGH
) {
    val colors = MaterialTheme.colorScheme
    // Retain a visible risk hierarchy without the full-strength container fills.
    val containerColor = when (severity) {
        DangerSeverity.LOW -> colors.surfaceContainerHigh
        DangerSeverity.MEDIUM -> colors.tertiaryContainer.copy(alpha = 0.16f)
            .compositeOver(colors.surfaceContainerHigh)
        DangerSeverity.HIGH -> colors.errorContainer.copy(alpha = 0.40f)
            .compositeOver(colors.surfaceContainerHigh)
    }
    val titleColor = if (severity == DangerSeverity.HIGH) colors.onErrorContainer else colors.onSurface
    val subtitleColor = if (severity == DangerSeverity.HIGH) colors.onErrorContainer else colors.onSurfaceVariant
    val iconColor = when (severity) {
        DangerSeverity.LOW -> colors.onSurface
        DangerSeverity.MEDIUM -> colors.tertiary
        DangerSeverity.HIGH -> colors.onErrorContainer
    }
    
    Surface(
        border = settingsCardBorder(),
        shadowElevation = settingsCardShadow(),
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = cardShape(position, settingsRadius()),
        color = containerColor
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = listSpacing(72.dp, 56.dp))
                .padding(horizontal = LocalSkin.current.spacing, vertical = listSpacing(16.dp, 6.dp)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconTile(icon = icon, tint = iconColor)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = titleColor
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = subtitleColor
                )
            }
        }
    }
}

enum class DangerSeverity { LOW, MEDIUM, HIGH }

@Composable
internal fun settingsCardBorder(
    status: androidx.compose.foundation.BorderStroke? = null
): androidx.compose.foundation.BorderStroke? {
    val width = effectControls().settingsBorderDp
    // A status outline carries meaning even when decorative borders are disabled.
    if (status != null) return androidx.compose.foundation.BorderStroke(maxOf(width.dp, status.width), status.brush)
    return if (width == 0) null else androidx.compose.foundation.BorderStroke(
        width.dp, MaterialTheme.colorScheme.outlineVariant
    )
}

@Composable
internal fun settingsCardShadow(): Dp =
    effectControls().settingsShadowDp.dp

@Composable
private fun settingsRadius() = LocalSkin.current.radius(12.dp, tk.glucodata.ui.designsystem.effectControls().corners)

// Shared cards follow the active screen, including the journal and the sensor carousel.
@Composable
internal fun areaCardBorder(status: androidx.compose.foundation.BorderStroke? = null) =
    if (LocalArea.current == Area.SETTINGS) settingsCardBorder(status)
    else tk.glucodata.ui.designsystem.contentBorder(status = status)

@Composable
internal fun areaCardShadow() =
    if (LocalArea.current == Area.SETTINGS) settingsCardShadow()
    else tk.glucodata.ui.designsystem.contentShadow()
