package com.github.mytv.box.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.carousel.CarouselItemScope
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.github.mytv.box.R
import com.github.mytv.box.tvbox.VodItem
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.vod.tvFocus
import kotlinx.coroutines.delay

/** 海报卡片：2:3 封面 + 片名 + 角标。电视上获得焦点时加一圈主色描边，遥控器下看得清落点。 */
@Composable
fun PosterCard(item: VodItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Column(modifier) {
        Card(
            onClick = onClick,
            interactionSource = interaction,
            shape = RoundedCornerShape(12.dp),
            border = if (focused) BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else null,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f),
        ) {
            Box(Modifier.fillMaxSize()) {
                Icon(
                    Icons.Rounded.Movie, null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .4f),
                    modifier = Modifier.align(Alignment.Center).size(36.dp),
                )
                if (!item.vodPic.isNullOrBlank()) {
                    AsyncImage(
                        model = item.vodPic, contentDescription = item.vodName,
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                    )
                }
                val remarks = item.vodRemarks
                if (!remarks.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = .92f),
                        shape = RoundedCornerShape(topStart = 8.dp),
                        modifier = Modifier.align(Alignment.BottomEnd),
                    ) {
                        Text(
                            remarks, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp).widthIn(max = 120.dp),
                        )
                    }
                }
            }
        }
        Text(
            item.vodName, style = MaterialTheme.typography.bodyMedium, maxLines = 2,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
        )
    }
}

@Composable
fun LoadingBox(modifier: Modifier = Modifier, label: String? = null) {
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        LoadingIndicator()
        if (label != null) {
            Spacer(Modifier.height(12.dp))
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * 空状态 / 出错状态：图标、标题、说明，最多两个操作。
 * 电视上两个按钮都有焦点样式；页面要让遥控器一进来就落在主操作上时，用 [primaryModifier] 挂 FocusRequester，
 * 配合 [RequestTvFocus]。
 */
@Composable
fun MessageBox(
    icon: ImageVector,
    title: String,
    message: String? = null,
    modifier: Modifier = Modifier,
    primary: Pair<String, () -> Unit>? = null,
    secondary: Pair<String, () -> Unit>? = null,
    primaryModifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        if (message != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                message, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 420.dp),
            )
        }
        if (primary != null) {
            Spacer(Modifier.height(20.dp))
            Button(onClick = primary.second, modifier = primaryModifier.tvFocus(RoundedCornerShape(50))) { Text(primary.first) }
        }
        if (secondary != null) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = secondary.second, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text(secondary.first) }
        }
    }
}

/**
 * 电视上把焦点放到 [requester] 上（手机、平板不动焦点）。节点要晚一点才挂上时（页面切换、异步检查后才出现）
 * 请求会失败，隔 50 ms 再试，最多 10 次。[key] 变了（比如换了一条出错原因）重新请求一次。
 *
 * 触屏（电视触屏、飞鼠）点过之后系统处在触摸模式，普通控件这时拿不到焦点，请求会被悄悄丢掉：等到退出触摸模式
 * （遥控器按了一下）再请求，第一下按键之后焦点就落在目标上。
 */
@Composable
fun RequestTvFocus(requester: FocusRequester, key: Any? = Unit) {
    val tv = LocalIsTv.current
    val view = LocalView.current
    LaunchedEffect(tv, key) {
        if (!tv) return@LaunchedEffect
        while (view.isInTouchMode) delay(100)
        repeat(10) {
            if (runCatching { requester.requestFocus() }.isSuccess) return@LaunchedEffect
            delay(50)
        }
    }
}

/**
 * 电视上给单行输入框用：遥控器按上/下时离开输入框，把焦点交给上/下面的控件。不挂的话焦点会一直留在输入框里，
 * 只能靠系统键盘上的「下一项」出去。键盘开着时方向键归键盘用，按键到不了这里。
 */
@Composable
fun Modifier.tvDpadExit(): Modifier {
    val manager = LocalFocusManager.current
    return onPreviewKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (e.key) {
            Key.DirectionDown -> manager.moveFocus(FocusDirection.Down)
            Key.DirectionUp -> manager.moveFocus(FocusDirection.Up)
            else -> false
        }
    }
}

@Composable
fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回") }
}

/**
 * M3 多浏览轮播的薄封装（设计稿 2.6 / 第 3 章平板 Hero）：一个大项、一个中项、一个露边小项，
 * 滑动时尺寸连续变化。组件本身不绑定数据，调用方按 [itemCount] 提供内容。
 */
@Composable
fun HeroCarousel(
    itemCount: Int,
    preferredItemWidth: Dp,
    modifier: Modifier = Modifier,
    itemSpacing: Dp = 8.dp,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable CarouselItemScope.(index: Int) -> Unit,
) {
    val state = rememberCarouselState { itemCount }
    HorizontalMultiBrowseCarousel(
        state = state,
        preferredItemWidth = preferredItemWidth,
        modifier = modifier,
        itemSpacing = itemSpacing,
        contentPadding = contentPadding,
        content = content,
    )
}

/**
 * M3 悬浮工具栏的薄封装（设计稿 2.6）：手机竖屏小窗播放、折叠屏桌面模式下半屏的主控件。
 * [expanded] 控制工具栏的展开 / 收起，内容由调用方按 [RowScope] 布局。
 */
@Composable
fun FloatingToolbar(
    expanded: Boolean = true,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = FloatingToolbarDefaults.ContentPadding,
    shape: Shape = FloatingToolbarDefaults.ContainerShape,
    content: @Composable RowScope.() -> Unit,
) {
    HorizontalFloatingToolbar(
        expanded = expanded,
        modifier = modifier,
        contentPadding = contentPadding,
        shape = shape,
        content = content,
    )
}

/** 应用图标：渐变底 + 屏幕与收纳盒前景，和启动器图标同一套矢量。 */
@Composable
fun AppIcon(size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(RoundedCornerShape(size * 0.28f))) {
        // 自适应图标画布 108，可见区是中间 72：放大 1.5 倍，和桌面上看到的一样
        val visible = Modifier.fillMaxSize().scale(1.5f)
        Image(painterResource(R.drawable.ic_launcher_background_vector), null, visible, contentScale = ContentScale.Crop)
        Image(painterResource(R.drawable.ic_launcher_foreground), null, visible, contentScale = ContentScale.Crop)
    }
}
