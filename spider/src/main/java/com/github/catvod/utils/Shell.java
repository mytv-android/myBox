/*
 * 移植自 FongMi/TV catvod 模块 com/github/catvod/utils/Shell.java（GPL-3.0，2026-10 之前的旧版 SDK）。
 * 去掉了 androidx / logger 依赖；其余逻辑保持原样，供依赖宿主工具类的爬虫 jar 调用。
 */
package com.github.catvod.utils;

import com.github.catvod.crawler.SpiderDebug;

import java.io.BufferedReader;
import java.io.InputStreamReader;

public class Shell {

    private static final String TAG = Shell.class.getSimpleName();

    public static String exec(String command) {
        try {
            StringBuilder sb = new StringBuilder();
            Process p = Runtime.getRuntime().exec(command);
            BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append("\n");
            SpiderDebug.log(String.format("Shell command '%s' with exit code '%s'", command, p.waitFor()));
            return Util.substring(sb.toString());
        } catch (Exception e) {
            e.printStackTrace();
            return "";
        }
    }
}