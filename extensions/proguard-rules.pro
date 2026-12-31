# R8 rules shared by all extensions (applied in settings.gradle.kts).

-dontoptimize
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod

# Called by bytecode that patches add, and by JNI.
-keep class io.github.tiaxter.extension.** { *; }
-keep class com.wmods.wppenhacer.xposed.utils.tinyasr.** { *; }

# LiteRT-LM finds these by name in native code. The rest of it is not used, and would bring kotlin-reflect.
-keep class com.google.ai.edge.litertlm.LiteRtLmJni { *; }
-keep class com.google.ai.edge.litertlm.LiteRtLmJni$* { *; }
-keep class com.google.ai.edge.litertlm.NativeLibraryLoader { *; }
-keep class com.google.ai.edge.litertlm.InputData { *; }
-keep class com.google.ai.edge.litertlm.InputData$* { *; }
-keep class com.google.ai.edge.litertlm.SamplerConfig { *; }
-keep class com.google.ai.edge.litertlm.BenchmarkInfo { *; }
-keep class com.google.ai.edge.litertlm.LiteRtLmJniException { *; }

# Everything else is the Kotlin standard library. The app has its own copy, shrunk to what the app uses,
# and the patcher keeps the class of the app when both have one. So it is moved to a package of its own.
-repackageclasses 'io.github.tiaxter.extension.internal'
