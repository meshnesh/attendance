# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile
# ---------------------------------------------------------------- Firestore models
#
# Not currently exercised: release builds have isMinifyEnabled = false. These rules exist so
# that turning R8 on is a decision about size rather than a silent data-loss bug.
#
# Firestore maps documents onto these classes by reflecting over their field names. R8 renames
# fields by default, so without these rules `childClass` becomes `a`, every document stops
# deserialising, and the failure is silent — empty lists rather than a crash. Keep the members
# of everything the mapper touches.
-keepclassmembers class com.mw.churchattendance.data.model.** {
  <init>();
  <fields>;
  *** get*();
  void set*(***);
}
-keep class com.mw.churchattendance.data.model.** { *; }

# Firestore's own annotations drive that mapping (@DocumentId, @IgnoreExtraProperties, @Exclude).
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keep class com.google.firebase.firestore.** { *; }
-dontwarn com.google.firebase.firestore.**
