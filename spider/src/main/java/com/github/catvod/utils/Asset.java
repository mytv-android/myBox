/*
 * 移植自 FongMi/TV catvod 模块 com/github/catvod/utils/Asset.java（GPL-3.0，2026-10 之前的旧版 SDK）。
 * 去掉了 androidx / logger 依赖；其余逻辑保持原样，供依赖宿主工具类的爬虫 jar 调用。
 */
package com.github.catvod.utils;

import com.github.catvod.Init;

import java.io.InputStream;

public class Asset {

    public static InputStream open(String fileName) {
        try {
            return Init.context().getAssets().open(fileName.replace("assets://", ""));
        } catch (Exception e) {
            return null;
        }
    }

    public static String read(String fileName) {
        try {
            return Path.read(open(fileName));
        } catch (Exception e) {
            return "";
        }
    }
}
