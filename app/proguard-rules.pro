-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# App classes & data models
-keep class com.guvenliadimlar.app.** { *; }

# org.json helpers
-keep class org.json.** { *; }

# ZXing & embedded scanner
-keep class com.google.zxing.** { *; }
-keep class com.journeyapps.barcodescanner.** { *; }
-dontwarn com.google.zxing.client.j2se.**
-dontwarn com.google.zxing.pdf417.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
