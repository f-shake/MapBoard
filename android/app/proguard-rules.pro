# 地图 SDK 的 AAR 自带 keep 规则；这里只放我们自己的规则。

# Tink（Esri 依赖链）引用了编译期注解，运行时不需要
-dontwarn com.google.errorprone.annotations.Immutable

# Apache FtpServer 1.2.1（文件通道）：Spring 与 SASL 都是可选依赖，
# 我们没有引入它们，但字节码里有引用，R8 会报缺类
-dontwarn org.springframework.**
-dontwarn javax.security.sasl.**

# FtpServer 的命令表、监听器与文件系统视图都是运行时装配的（工厂 + 可配置命令集），
# 裁掉就会退化成“能连上但所有命令都 500”。这一层约 1 MB，相对 108 MB 的包可以忽略。
-keep class org.apache.ftpserver.** { *; }
-keep class org.apache.mina.** { *; }
-dontwarn org.apache.ftpserver.**
-dontwarn org.apache.mina.**
# MINA 用 slf4j 打日志；我们只放空绑定，不引实现
-dontwarn org.slf4j.**
