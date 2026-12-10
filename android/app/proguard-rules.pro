-keepattributes SourceFile,LineNumberTable
-keep public class com.axel.aiwriter.*Activity { *; }
-keepclassmembers class * extends android.app.Activity {
    public void *(android.view.View);
}
-dontwarn java.lang.invoke.*
