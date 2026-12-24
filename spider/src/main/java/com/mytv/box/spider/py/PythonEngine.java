package com.mytv.box.spider.py;

import android.content.Context;

import com.github.catvod.crawler.Spider;

/**
 * 包名迁移到 {@code com.github.mytv.box} 之前的 Python 引擎接口。
 *
 * <p>已经发布的 Python 组件（compat {@code api1}、revision 1）是迁移前构建的，入口类实现的是这个旧名字；
 * 宿主里没有它组件就加载不了，所有 .py 站点都会失败。保留它只为能继续加载那一版组件
 * （见 app 的 {@code ComponentPythonEngine}），新代码用 {@link com.github.mytv.box.spider.py.PythonEngine}。
 */
public interface PythonEngine {
    Spider create(Context context, String siteKey, String api, String ext);
}
