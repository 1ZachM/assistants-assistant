-keep class org.drinkless.tdlib.** { *; }
-keep class io.github.tdlibandroid.** { *; }
-keep class com.assistant.gemini.gemini.** { *; }
-keep class com.assistant.gemini.ai.** { *; }
-keep class com.assistant.gemini.data.** { *; }
-keep class com.assistant.gemini.diagnostics.** { *; }
-keep class eu.darken.porter.** { *; }
-keep class moe.shizuku.** { *; }

-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod

-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}

-keep,includedescriptorclasses class **$$serializer { *; }
-keepclassmembers class ** {
    *** Companion;
}
-keepclasseswithmembers class ** {
    public kotlinx.serialization.KSerializer serializer(...);
}

-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
