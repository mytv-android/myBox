# kotlinx.serialization：@Serializable 类的伴生序列化器由插件生成，R8 规则随库发布，这里只保留行号便于崩溃定位
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# smbj（:media 的 SMB 客户端）：内部事件总线 mbassador 靠 @Handler 注解反射找处理方法，
# 这些方法在 R8 看来没人调用，会被删掉或改名，连接断开、会话注销的事件就丢了
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-keep class net.engio.mbassy.** { *; }
-keepclassmembers class * {
    @net.engio.mbassy.listener.Handler <methods>;
}
-dontwarn net.engio.mbassy.**
-dontwarn org.slf4j.**
# smbj 的 SPNEGO / Kerberos 认证引用了 org.ietf.jgss，Android 没有这些类；smbj 在 Android 上只启用 NTLM 认证，
# 这条路径不会走到
-dontwarn org.ietf.jgss.**

# 只在高版本系统上才会用到的兼容类（…$Api31Impl 这类）单独留着，不和别的类合并。R8 默认按 API 级别把它们和界面代码
# 合并成一个大类，老系统上认不出里面引用的新 API，安装时校验不过，每次启动都要在主线程上重新校验（共约 50 ms）
-keep,allowshrinking,allowobfuscation class **$Api*Impl
-keep,allowshrinking,allowobfuscation class **$Api*Impl$*
-keep,allowshrinking,allowobfuscation class **.Api*Impl
-keep,allowshrinking,allowobfuscation class **VerificationHelper*
-keep,allowshrinking,allowobfuscation class androidx.compose.ui.contentcapture.AndroidContentCaptureManager$ViewTranslationHelperMethods
-keep,allowshrinking,allowobfuscation class **$Api??
