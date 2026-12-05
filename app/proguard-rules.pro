-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.j2objc.annotations.**
-dontwarn javax.annotation.**
-dontwarn org.checkerframework.**

# Named only in the manifest (Cast options provider).
-keep class app.drift.DriftCastOptions { *; }
