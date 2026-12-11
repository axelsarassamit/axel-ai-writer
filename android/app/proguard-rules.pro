-keepattributes SourceFile,LineNumberTable
-keep public class com.axel.aiwriter.*Activity { *; }
-keep public class com.axel.aiwriter.ApkFileProvider { *; }
-keep class com.axel.aiwriter.** { *; }
-keepclassmembers class * extends android.app.Activity {
    public void *(android.view.View);
}
-dontwarn java.lang.invoke.*
