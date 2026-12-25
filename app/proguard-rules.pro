-keepattributes *Annotation*, InnerClasses
-dontwarn org.checkerframework.**

# Thư viện C++ của ONNX Runtime và bộ nghe tiếng nói gọi ngược vào Java theo tên.
-keep class ai.onnxruntime.** { *; }
-keepclasseswithmembernames class vn.xuong.app.ai.** { native <methods>; }
