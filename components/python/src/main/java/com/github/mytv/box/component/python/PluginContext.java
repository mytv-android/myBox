package com.github.mytv.box.component.python;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.content.res.Resources;

import java.io.File;

/**
 * 给 Chaquopy 用的 Application：组件 APK 没有安装，Chaquopy 却要从「自己的 Application」里拿 assets
 * （Python 标准库、pip 包都在 {@code assets/chaquopy/}）、原生库目录与数据目录。
 *
 * <ul>
 *   <li>{@link #getAssets()} / {@link #getResources()}：组件 APK 自己的资源（{@code getResourcesForApplication}
 *       以 APK 路径为 sourceDir 打开，公开 API，不用反射）；</li>
 *   <li>{@link #getApplicationInfo()}：nativeLibraryDir 指向解压出来的组件原生库（Chaquopy 的 importer 会读）；</li>
 *   <li>{@link #getFilesDir()} / {@link #getCacheDir()} / SharedPreferences：落在组件自己的目录与名字下，
 *       删除组件时一并清掉解压出来的标准库；</li>
 *   <li>其余（包名、网络、系统服务）仍走宿主。</li>
 * </ul>
 */
final class PluginContext extends Application {

    private final Resources resources;
    private final ApplicationInfo info;
    private final File files;
    private final File cache;

    PluginContext(Context host, String apkPath, String libDir, File dataDir) {
        attachBaseContext(host);
        PackageManager pm = host.getPackageManager();
        PackageInfo archive = pm.getPackageArchiveInfo(apkPath, 0);
        if (archive == null || archive.applicationInfo == null) {
            throw new IllegalStateException("无法读取 Python 组件安装包：" + apkPath);
        }
        ApplicationInfo apk = archive.applicationInfo;
        apk.sourceDir = apkPath;
        apk.publicSourceDir = apkPath;
        try {
            resources = pm.getResourcesForApplication(apk);
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalStateException("无法打开 Python 组件的资源：" + e.getMessage(), e);
        }
        info = new ApplicationInfo(host.getApplicationInfo());
        info.nativeLibraryDir = libDir;
        files = mkdirs(new File(dataDir, "files"));
        cache = mkdirs(new File(dataDir, "cache"));
    }

    private static File mkdirs(File dir) {
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        return dir;
    }

    @Override
    public Context getApplicationContext() {
        return this;
    }

    @Override
    public AssetManager getAssets() {
        return resources.getAssets();
    }

    @Override
    public Resources getResources() {
        return resources;
    }

    @Override
    public ApplicationInfo getApplicationInfo() {
        return info;
    }

    @Override
    public File getFilesDir() {
        return files;
    }

    @Override
    public File getCacheDir() {
        return cache;
    }

    @Override
    public SharedPreferences getSharedPreferences(String name, int mode) {
        return super.getSharedPreferences("component_python_" + name, mode);
    }

    @Override
    public ClassLoader getClassLoader() {
        return PluginContext.class.getClassLoader();
    }
}
