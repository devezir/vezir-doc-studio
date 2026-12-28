# Vezir Evrak Studyosu ProGuard / R8 kurallari
-keepclassmembers class com.vezir.docstudio.** { *; }

# PdfBox-Android opsiyonel JPEG2000 (JPX) bagimliligi uyarilarini sustur
-dontwarn com.gemalto.jp2.**
-keep class com.tom_roush.pdfbox.** { *; }

# OpenCV ve Tesseract JNI siniflarini koru
-keep class org.opencv.** { *; }
-keep class com.googlecode.tesseract.** { *; }
-keep class com.googlecode.leptonica.** { *; }
