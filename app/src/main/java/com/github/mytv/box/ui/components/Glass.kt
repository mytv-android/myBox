package com.github.mytv.box.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.github.mytv.box.ui.theme.blurSource
import com.github.mytv.box.ui.theme.glassSegment
import com.github.mytv.box.ui.theme.AmbientBackdrop
import com.github.mytv.box.ui.theme.AmbientShade
import com.github.mytv.box.ui.theme.FrostLevel
import com.github.mytv.box.ui.theme.GlassLevel
import com.github.mytv.box.ui.theme.LargeTitleStyle
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.LocalOnAmbient
import com.github.mytv.box.ui.theme.PanelShape
import com.github.mytv.box.ui.theme.SectionTitleStyle
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.theme.frosted
import com.github.mytv.box.ui.theme.glass
import com.github.mytv.box.ui.theme.sheetGlassColor
import com.github.mytv.box.ui.vod.tvFocus
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState

/**
 * 手机底部导航是一层浮在内容上的 thin 磨砂（设计稿 2.2「底部导航栏 thin：内容滚到下面时透出颜色」），
 * 内容一直画到屏幕底边。一级页面的列表、悬浮条和提示条底部要多留出这一段：导航栏高度 + 系统导航条。
 * 二级页面、平板导航轨与电视上为 0。
 */
val LocalBottomBarInset = compositionLocalOf { 0.dp }

/**
 * v0.7 的一级 / 工具页骨架（设计稿 2.2、2.6「大标题与玻璃面板」）：
 * 背后铺氛围底（[ambient] 是封面地址，空的时候用品牌色网格），顶上是 M3 Expressive 的大标题栏，
 * 展开时透明、34 sp 大标题直接落在氛围底上，滚动折叠成小标题栏后铺 thin 磨砂。
 * 电视上保持原来的不透明小标题栏。[topBar] 不为空时整个替换顶栏（例如多选态）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AmbientScaffold(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    back: (() -> Unit)? = null,
    ambient: String? = null,
    shade: AmbientShade = AmbientShade.Normal,
    actions: @Composable RowScope.() -> Unit = {},
    topBar: (@Composable () -> Unit)? = null,
    bottomBar: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val tv = LocalIsTv.current
    val haze = rememberHazeState()
    val behavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val barInset = LocalBottomBarInset.current
    Box(modifier.fillMaxSize()) {
        AmbientBackdrop(ambient, Modifier.fillMaxSize(), shade)
        CompositionLocalProvider(LocalOnAmbient provides !tv) {
            Scaffold(
                modifier = Modifier.fillMaxSize().then(if (tv || topBar != null) Modifier else Modifier.nestedScroll(behavior.nestedScrollConnection)),
                containerColor = Color.Transparent,
                topBar = topBar ?: {
                    if (tv) {
                        TopAppBar(
                            title = { Text(title) },
                            navigationIcon = { if (back != null) BackButton(back) },
                            actions = actions,
                        )
                    } else {
                        LargeTitleBar(title, behavior, haze, subtitle = subtitle, back = back, actions = actions)
                    }
                },
                bottomBar = bottomBar,
                snackbarHost = { Box(Modifier.padding(bottom = barInset)) { snackbarHost() } },
                floatingActionButton = { Box(Modifier.padding(bottom = barInset)) { floatingActionButton() } },
            ) { padding ->
                val dir = LocalLayoutDirection.current
                val inner = if (barInset == 0.dp) padding else PaddingValues(
                    start = padding.calculateStartPadding(dir), top = padding.calculateTopPadding(),
                    end = padding.calculateEndPadding(dir), bottom = padding.calculateBottomPadding() + barInset,
                )
                Box(Modifier.fillMaxSize().blurSource(haze)) { content(inner) }
            }
        }
    }
}

/**
 * 大标题栏（M3 Expressive Large flexible top app bar）：标题 34 sp 黑体，副标题 15 sp；
 * 返回与操作按钮是玻璃圆钮。折叠进度越大，背后的 thin 磨砂越实。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LargeTitleBar(
    title: String,
    behavior: TopAppBarScrollBehavior,
    haze: HazeState?,
    subtitle: String? = null,
    back: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Box {
        if (haze != null) {
            Box(Modifier.matchParentSize().graphicsLayer { alpha = behavior.state.collapsedFraction }.frosted(haze, FrostLevel.Thin))
        }
        // LargeFlexibleTopAppBar 的展开标题取 displaySmall；本应用的 display 是片名宋体，这里换成黑体大标题
        MaterialTheme(typography = MaterialTheme.typography.copy(displaySmall = LargeTitleStyle)) {
            LargeFlexibleTopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                subtitle = subtitle?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                navigationIcon = {
                    if (back != null) GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onClick = back, modifier = Modifier.padding(start = 4.dp))
                },
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    actionIconContentColor = MaterialTheme.colorScheme.onSurface,
                ),
                scrollBehavior = behavior,
            )
        }
    }
}

/** 玻璃圆钮（设计稿 `.icon-btn.gl`）：大标题栏、氛围底上的图标按钮。[badge] 右上角红点。 */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    badge: Boolean = false,
) {
    IconButton(onClick = onClick, modifier = modifier.tvFocus(CircleShape).size(size).glass(CircleShape, GlassLevel.Regular)) {
        if (badge) {
            BadgedBox(badge = { Badge() }) { Icon(icon, contentDescription) }
        } else {
            Icon(icon, contentDescription)
        }
    }
}

/** 玻璃面板（设计稿 `.group-card.glass`）：圆角 28 dp，内容分组放在上面。 */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    level: GlassLevel = GlassLevel.Regular,
    content: @Composable ColumnScope.() -> Unit,
) {
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Column(modifier.fillMaxWidth().glass(PanelShape, level), content = content)
    }
}

/**
 * 玻璃面板里的一行（设计稿 `.app.v7 .li`）：60 dp 起，左边图标、中间标题与说明、右边数值与箭头。
 * [badge] 是右侧的红色徽标文字（例如「3 部有更新」）。
 */
@Composable
fun PanelRow(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    subtitle: String? = null,
    value: String? = null,
    badge: String? = null,
    chevron: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.tvFocus(RoundedCornerShape(20.dp), 1.02f).clickable(onClick = onClick) else Modifier)
            .heightIn(min = Space.RowMin)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(24.dp), tint = c.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 24.sp), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp), color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (badge != null) {
            Badge(containerColor = c.error, contentColor = c.onError) { Text(badge, modifier = Modifier.padding(horizontal = 4.dp)) }
        }
        if (value != null) Text(value, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp), color = c.onSurfaceVariant, maxLines = 1)
        trailing?.invoke()
        if (chevron && onClick != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(20.dp), tint = c.onSurfaceVariant)
    }
}

/** 面板里两行之间的分隔线：有图标的行从文字起头处开始（62 dp），35% 透明。 */
@Composable
fun PanelDivider(inset: Boolean = true) {
    HorizontalDivider(
        Modifier.padding(start = if (inset) 62.dp else 20.dp, end = 20.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .35f),
    )
}

/** 分区标题（设计稿 `.app.v7 .row-head`）：21 sp 粗体，右侧可带「全部 ›」。 */
@Composable
fun SectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().padding(start = Space.Page, end = 12.dp, top = 22.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = SectionTitleStyle, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing?.invoke(this)
        if (action != null && onAction != null) {
            TextButton(onClick = onAction, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                Text(action, style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp))
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(18.dp))
            }
        }
    }
}

/** 玻璃按钮组（设计稿 `.gbtn-row`）：次要动作排成一行，代替一排 tonal 按钮。 */
@Composable
fun GlassActionRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

/** 玻璃按钮（设计稿 `.gbtn`）：64 dp 高，图标在上、字在下；选中项换成 secondaryContainer 实心色。 */
@Composable
fun RowScope.GlassAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(20.dp)
    val c = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        color = if (selected) c.secondaryContainer else Color.Transparent,
        contentColor = if (selected) c.onSecondaryContainer else c.onSurface,
        modifier = modifier.weight(1f).height(64.dp).tvFocus(shape, 1.05f).then(if (selected) Modifier else Modifier.glass(shape)),
    ) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(icon, null, Modifier.size(22.dp))
            Spacer(Modifier.height(4.dp))
            Text(label, style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, lineHeight = 16.sp), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 大号统计数字（设计稿 `.stat-xl`）：30 sp 数字 + 13 sp 说明，「我的」页头用。 */
@Composable
fun StatXl(value: String, label: String, modifier: Modifier = Modifier, unit: String? = null, onClick: (() -> Unit)? = null) {
    Column(
        modifier.then(if (onClick != null) Modifier.tvFocus(RoundedCornerShape(12.dp)).clickable(onClick = onClick) else Modifier),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = MaterialTheme.typography.headlineMedium.copy(fontSize = 30.sp, lineHeight = 34.sp, letterSpacing = (-0.5).sp), fontWeight = FontWeight.SemiBold)
            if (unit != null) {
                Spacer(Modifier.width(2.dp))
                Text(unit, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
            }
        }
        Text(label, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * 列表里连续的几行拼成一张玻璃面板（设计稿 `.group-card.glass`）：[index] / [count] 决定上下圆角，
 * 行与行之间画 35% 的细分隔线。电视上不加面板，保持原来的透明行。
 */
@Composable
fun GlassGroupItem(index: Int, count: Int, modifier: Modifier = Modifier, divider: Boolean = true, inset: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val tv = LocalIsTv.current
    Column(modifier.fillMaxWidth().then(if (tv) Modifier else Modifier.glassSegment(index, count))) {
        if (!tv && divider && index > 0) PanelDivider(inset)
        content()
    }
}

/**
 * 页面右上角的操作按钮：手机是 44 dp 的玻璃圆钮（设计稿 `.icon-btn.gl`），电视保持原来的图标按钮。
 */
@Composable
fun PageAction(icon: ImageVector, contentDescription: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    if (LocalIsTv.current) {
        IconButton(onClick = onClick, modifier = modifier) { Icon(icon, contentDescription) }
    } else {
        GlassIconButton(icon, contentDescription, onClick = onClick, modifier = modifier.padding(horizontal = 4.dp))
    }
}

/** 对话框与底部面板的大圆角（设计稿 2.2 浮层：28–32 dp）。 */
val GlassDialogShape = RoundedCornerShape(32.dp)

/**
 * 对话框的厚玻璃色（设计稿 2.2 浮层）：对话框在独立窗口里，Haze 取不到下面的内容，用实心的面板色（见 sheetGlassColor）；
 * 电视上保持原来的实心色。
 */
@Composable
fun glassDialogColor(): Color =
    if (LocalIsTv.current) AlertDialogDefaults.containerColor else sheetGlassColor()

/**
 * v0.7 的对话框（设计稿 2.2「浮层用厚材质」）：参数与 M3 [AlertDialog] 一致，只换成厚玻璃色与 32 dp 大圆角；
 * 电视上原样是不透明的 M3 对话框。设置、源中心、同步、反馈等工具页的对话框都走这里。
 */
@Composable
fun GlassAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
) {
    val tv = LocalIsTv.current
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = modifier,
        dismissButton = dismissButton,
        icon = icon,
        title = title,
        text = text,
        shape = if (tv) AlertDialogDefaults.shape else GlassDialogShape,
        containerColor = glassDialogColor(),
        properties = properties,
    )
}

/**
 * 玻璃输入框的配色（设计稿 S02 `.a7-field.glass`）：容器是 46% 的玻璃色、没有下划线；电视上是实心的容器色。
 * 配合 [TextField] 与 [GlassFieldShape] 使用。
 */
@Composable
fun glassFieldColors(): TextFieldColors {
    val c = MaterialTheme.colorScheme
    val container = if (LocalIsTv.current) c.surfaceContainerHigh else c.surfaceContainerHighest.copy(alpha = .46f)
    return TextFieldDefaults.colors(
        focusedContainerColor = container, unfocusedContainerColor = container,
        disabledContainerColor = container, errorContainerColor = container,
        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        disabledIndicatorColor = Color.Transparent, errorIndicatorColor = Color.Transparent,
    )
}

/** 玻璃输入框的圆角（设计稿 `.a7-field`：22 dp）。 */
val GlassFieldShape = RoundedCornerShape(22.dp)

/**
 * 底部面板（设计稿 `.sheet.glass.thick`）：面板在独立窗口里，Haze 取不到下面的内容，
 * 手机上是实心面板色（见 sheetGlassColor）、32 dp 圆角；电视保持默认的实心面板。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val tv = LocalIsTv.current
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        shape = if (tv) BottomSheetDefaults.ExpandedShape else RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = if (tv) BottomSheetDefaults.ContainerColor else glassDialogColor(),
        contentColor = MaterialTheme.colorScheme.onSurface,
        scrimColor = if (tv) BottomSheetDefaults.ScrimColor else Color.Black.copy(alpha = .36f),
        content = content,
    )
}
