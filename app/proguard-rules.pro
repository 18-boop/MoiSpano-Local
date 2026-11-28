# Keep OpenCV Java wrappers if release minification is enabled in the future.
-keep class org.opencv.** { *; }

# libcorenew.so resolves these classes and members by their literal JNI names.
-keep class com.nativesystem.Core { *; }
-keep class com.dermandar.dmd_lib.DMD_Capture { *; }
-keep class com.dermandar.dmd_lib.DMD_Capture$* { *; }
-keep class com.dermandar.dmd_lib.VRkitRotatorManager { *; }
