# Pulse 的 R8 规则。
#
# 这里只写「库自带 consumer rules 覆盖不到」的部分。当前各依赖都自带规则：
# Compose / Miuix、OkHttp、Coil、kotlinx-serialization、DataStore 均有 META-INF/proguard。
#
# 本项目唯一用反射的地方是 XiaomiFocus：按字符串名去调 android.os.SystemProperties
# （系统类，不在本包里，R8 不会重命名它，也用不到 keep 规则）。
# ContentResolver.call(content://miui.statusbar.notification.public) 和 miui.focus.* extras
# 全是字符串，混淆不影响。

# 崩溃日志里保留行号，方便配合 mapping.txt 还原（R8 默认会保留行号表，这里显式声明意图）
-keepattributes SourceFile,LineNumberTable

# 保留注解信息：kotlinx-serialization 通过注解生成/查找序列化器，
# 带 @Serializable 的类本身由库的 consumer rules 保护，这里避免 @SerialName 等被裁
-keepattributes *Annotation*, InnerClasses, Signature
