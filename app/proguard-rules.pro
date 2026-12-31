# Vezir Evrak Studyosu ProGuard / R8 kurallari
# Manifest bilesenleri AGP/aapt2 tarafindan otomatik korunur; uygulama kodu R8 ile kucultulur.

# Enum yansima/serilestirme guvenligi
-keepclassmembers enum com.vezir.docstudio.model.* {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# PdfBox-Android opsiyonel JPEG2000 (JPX) bagimliligi uyarilarini sustur
-dontwarn com.gemalto.jp2.**
-keep class com.tom_roush.pdfbox.** { *; }

# OpenCV ve Tesseract JNI siniflarini koru
-keep class org.opencv.** { *; }
-keep class com.googlecode.tesseract.** { *; }
-keep class com.googlecode.leptonica.** { *; }
