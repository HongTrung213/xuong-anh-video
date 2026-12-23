-keepattributes *Annotation*, InnerClasses
-dontwarn org.checkerframework.**

# ML Kit tìm các bộ phận của nó qua tên lớp trong manifest và tạo bằng hàm dựng rỗng.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
