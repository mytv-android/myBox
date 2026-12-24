# ---------------------------------------------------------------------------------------------
# 爬虫 jar（dex）、JS（QuickJS）、Python（Chaquopy）都按「类名 + 方法签名」调用宿主。
# 这些类一旦被 R8 改名或删掉，公开爬虫就会 ClassNotFoundException / NoSuchMethodError。
# ---------------------------------------------------------------------------------------------

# TVBox / FongMi / TVBoxOS-M3 的宿主 API（Spider、SpiderApi、SpiderDebug、OkHttp、Net、utils …）
-keep class com.github.catvod.** { *; }
-keepclassmembers class com.github.catvod.** { *; }

# 爬虫 jar 以 compileOnly 方式依赖、由宿主提供的第三方库
-keep class okhttp3.** { *; }
-keep interface okhttp3.** { *; }
-keep class okio.** { *; }
-keep class com.google.gson.** { *; }
-keep class org.jsoup.** { *; }
-keep class org.json.** { *; }

# QuickJS 绑定（JNI 反调 Java 方法，且 TVBoxOS-M3 系的 jar 直接引用 com.whl.quickjs.*）
-keep class com.whl.quickjs.** { *; }
-keepclasseswithmembers class * {
    native <methods>;
}

# 宿主的 JS / Python 桥接入口（被 JS 回调、被 Python 反射调用）
-keep class com.github.mytv.box.spider.js.** { *; }
-keep class com.github.mytv.box.spider.py.** { *; }
# 包名迁移前发布的 Python 组件（api1-r1）按旧接口名链接
-keep interface com.mytv.box.spider.py.PythonEngine { *; }

# Node 运行时组件的接口：components/node 的 NodeComponent 在下载来的 APK 里实现它，
# 宿主里没有实现类，R8 会把这个接口删掉并把 engine 字段、check-cast 改成 ComponentNodeEngine，
# 组件一加载就 ClassCastException
-keep interface com.github.mytv.box.spider.node.NodeEngine { *; }

-dontwarn com.google.re2j.**
-dontwarn org.jspecify.annotations.**
-dontwarn javax.annotation.**
