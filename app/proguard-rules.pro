# Release shrinking for Motion Wake: R8 shrink + optimise, no renaming (open-source app; readable crash traces,
# and no name-based reflection surprises in CameraX / Tink / RootEncoder).
-dontobfuscate
# Library consumer rules (CameraX, AndroidX, Tink where shipped) are applied automatically; only gaps are covered here.

# Tink (EncryptedSharedPreferences) reads protobuf-lite message fields by reflection. tink-android ships the same
# rule; it is repeated here so the app does not depend on that detail.
-keepclassmembers class * extends com.google.crypto.tink.shaded.protobuf.GeneratedMessageLite {
    <fields>;
}
-keepclassmembers class * extends com.google.crypto.tink.shaded.protobuf.GeneratedMessageLite$Builder {
    <fields>;
}
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn org.checkerframework.**

# Keep line numbers for readable crash reports.
-keepattributes SourceFile,LineNumberTable
