package com.github.mytv.box.ui.components

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AmbientScaffoldTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun customTopBarDoesNotConsumeListScroll() {
        val state = setListContent(customTopBar = true)

        compose.onNodeWithTag(LIST_TAG).performTouchInput { swipeUp() }

        compose.runOnIdle {
            assertTrue("自定义固定顶栏不应吃掉列表的上滑手势", state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0)
        }
    }

    @Test
    fun defaultTopBarStillAllowsListScroll() {
        val state = setListContent(customTopBar = false)

        repeat(3) {
            compose.onNodeWithTag(LIST_TAG).performTouchInput { swipeUp() }
        }

        compose.runOnIdle {
            assertTrue("默认大标题折叠后列表应继续滚动", state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0)
        }
    }

    private fun setListContent(customTopBar: Boolean): LazyListState {
        lateinit var state: LazyListState
        compose.setContent {
            state = rememberLazyListState()
            AmbientScaffold(
                title = "OpenList",
                topBar = if (customTopBar) {
                    { Text("固定顶栏", modifier = Modifier.height(64.dp)) }
                } else {
                    null
                },
            ) { padding ->
                LazyColumn(
                    state = state,
                    modifier = Modifier.fillMaxSize().padding(padding).testTag(LIST_TAG),
                ) {
                    items(100) { index ->
                        Text("文件 $index", modifier = Modifier.height(48.dp))
                    }
                }
            }
        }
        return state
    }

    private companion object {
        const val LIST_TAG = "files"
    }
}
