# Vezir Evrak Stüdyosu (Vezir Document Studio)

**Vezir Evrak Stüdyosu** (`com.vezir.docstudio`), belgelerinizi sunucuya yüklemeden cihazınızda düzenleyip resmi kurumlara ve arşivlere uygun hale getirmenizi sağlayan, açık kaynaklı (**GPL-3.0**) ve reklamsız bir Android evrak stüdyosudur.

- **Paket Adı:** `com.vezir.docstudio`
- **Hedef Platform:** `Android 5.0 (minSdk 21)` — `Android 16 (targetSdk 36)`
- **Dil Desteği:** Türkçe (`values-tr`) ve İngilizce (`values`)
- **Lisans:** GNU GPL-3.0

---

## Özellikler

- **Gerçek 300 DPI CCITT Group 4 Faks Formatı:** Ara TIFF adımına gerek kalmadan 1-bit G4 verisini doğrudan PDF içine gömer (`CCITTFaxDecode`, `K=-1`) veya **çok sayfalı 300 DPI G4 TIFF** üretir.
- **Gelişmiş Uyarlamalı S/B (Bradley-Roth):** 64-bit integral görüntü tabanlı, dinamik pencereli eşikleme ile gölgeli/eğimli taramalarda dahi yazıları korur.
- **Kayıpsız Vektör PDF Birleştirme & Boyutlandırma:** `PdfBox-Android` ile düzenlenmemiş PDF sayfalarını vektör kalitesini bozmadan kopyalar, birleştirir ve **A5–A0, Letter, Legal veya özel cm** boyutuna sığdırır.
- **Otomatik Köşe Bulma & Perspektif Düzeltme:** `OpenCV` çoklu-hatlı 4 köşe tespiti, kenar ortasından paralel sürükleme, özel `Canvas` **2.5x büyüteç**, leke silici fırça ve geri al (`Undo`).
- **Çok Sayfalı TIFF Okuma:** Saf Java IFD okuyucu (anlık boyut/DPI) ve `OpenCV` (`libtiff`) ile tek ve çok sayfalı TIFF dosyalarını açar.
- **Katmanlı Çevrimdışı OCR (Tesseract):** `tur` ve `eng` hızlı dil paketleri (`tessdata_fast`) uygulama içinde gömülüdür. Ek diller (`deu`, `spa`, `fra`, `ara`, `rus`) yalnızca kullanıcı onayıyla resmi Tesseract deposundan indirilir. **300 DPI G4 Faks dahil** tüm PDF filtreleriyle birlikte kelime konumlu aranabilir metin katmanı ekler, korur veya görünmez OCR katmanını siler (gömülü OFL `NotoSans` + `NotoSansArabic` fontlarıyla).
- **Açık / Koyu / Sistem Teması:** Koyu tema varsayılan olmak üzere 3 tema seçeneği.
- **Esnek Dışa Aktarma:** Tek birleşik PDF, çok sayfalı G4 TIFF, toplu dosya bazlı dönüştürme (4 dosya → 4 PDF/TIFF/TXT), klasör içine ayrı PDF / JPG / PNG / `.txt` (SAF).

---

## Derleme ve Test (Gradle)

> Not: `AGP 8.10.1` + `Gradle 8.11.1` için **JDK 17 veya JDK 21** kullanılmalıdır.

```powershell
$env:JAVA_HOME = '<JDK_21_PATH>'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"

# Lint + Debug APK + Release AAB
.\gradlew.bat :app:lintDebug :app:assembleDebug :app:bundleRelease
```

Release imzalama için [keystore.properties.example](keystore.properties.example) dosyasını `keystore.properties` olarak kopyalayıp kendi keystore bilgilerinizi girin.

### Saf JVM Motor Birim Testleri
```powershell
javac -encoding UTF-8 -d app\build\engine_test app\src\main\java\com\vezir\docstudio\engine\CcittG4Encoder.java app\src\main\java\com\vezir\docstudio\engine\TiffWriter.java app\src\main\java\com\vezir\docstudio\engine\AdaptiveThreshold.java app\src\main\java\com\vezir\docstudio\engine\MagicColorFilter.java app\src\test\java\com\vezir\docstudio\engine\EngineSelfTest.java
java -cp app\build\engine_test com.vezir.docstudio.engine.EngineSelfTest
```
