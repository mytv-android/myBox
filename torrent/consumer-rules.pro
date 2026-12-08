# libtorrent4j 是 SWIG 生成的 JNI 绑定：本地代码按类名、方法名回调 Java（director、alert 包装类），不能混淆或删除
-keep class org.libtorrent4j.** { *; }
-dontwarn org.libtorrent4j.**
