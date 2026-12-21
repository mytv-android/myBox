package com.github.mytv.box.update

import android.content.pm.PackageInstaller
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 安装会话失败后能不能自动改用系统安装器：只兜底「换安装器可能成功」的那些。 */
class UpdateInstallFallbackTest {
    @Test fun `取消、被拦和笼统失败可以兜底`() {
        assertTrue(UpdateInstallPolicy.canFallBackToSystemInstaller(PackageInstaller.STATUS_FAILURE_ABORTED))
        assertTrue(UpdateInstallPolicy.canFallBackToSystemInstaller(PackageInstaller.STATUS_FAILURE_BLOCKED))
        assertTrue(UpdateInstallPolicy.canFallBackToSystemInstaller(PackageInstaller.STATUS_FAILURE))
    }

    @Test fun `包或设备本身的问题不兜底`() {
        assertFalse(UpdateInstallPolicy.canFallBackToSystemInstaller(PackageInstaller.STATUS_SUCCESS))
        assertFalse(UpdateInstallPolicy.canFallBackToSystemInstaller(PackageInstaller.STATUS_FAILURE_INVALID))
        assertFalse(UpdateInstallPolicy.canFallBackToSystemInstaller(PackageInstaller.STATUS_FAILURE_CONFLICT))
        assertFalse(UpdateInstallPolicy.canFallBackToSystemInstaller(PackageInstaller.STATUS_FAILURE_STORAGE))
        assertFalse(UpdateInstallPolicy.canFallBackToSystemInstaller(PackageInstaller.STATUS_FAILURE_INCOMPATIBLE))
    }

    @Test fun `Android 12 以下优先交给系统安装器`() {
        assertTrue(UpdateInstallPolicy.preferSystemInstallerBeforeSession(30))
        assertFalse(UpdateInstallPolicy.preferSystemInstallerBeforeSession(31))
    }
}
