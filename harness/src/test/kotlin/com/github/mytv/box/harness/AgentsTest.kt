package com.github.mytv.box.harness

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentsTest {
    @Test
    fun `日志相关请求自动分诊到播放医生并开放日志工具`() {
        assertEquals(DefaultAgents.DOCTOR, AutoRouter.pick("读取一下 logcat 和应用日志"))
        assertEquals(DefaultAgents.DOCTOR, AutoRouter.pick("帮我看看崩溃日志"))
        assertTrue(ToolNames.LOGS_READ in DefaultAgents.find(DefaultAgents.DOCTOR).toolNames)
        assertTrue(Skills.builtIn.first { it.id == Skills.PLAYBACK_TRIAGE }.tools.contains(ToolNames.LOGS_READ))
    }
}
