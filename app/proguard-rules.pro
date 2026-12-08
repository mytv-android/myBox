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
