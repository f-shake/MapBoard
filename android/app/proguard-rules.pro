# 地图 SDK 的 AAR 自带 keep 规则；这里只放我们自己的规则，A1 暂不需要额外规则。

# Tink（Esri 依赖链）引用了编译期注解，运行时不需要
-dontwarn com.google.errorprone.annotations.Immutable
