# 保留行号，方便定位崩溃
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# zxing 只用到核心解码/编码，无反射；这里不需要额外 keep。
-dontwarn com.google.zxing.**
