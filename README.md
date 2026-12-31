# Vezir Evrak Stüdyosu (Vezir Document Studio)

**Vezir Evrak Stüdyosu** (`com.vezir.docstudio`), belgelerinizi sunucuya yüklemeden cihazınızda düzenleyip arşivlemeye hazır hale getirmenizi sağlayan, açık kaynaklı (**GPL-3.0**) ve reklamsız bir Android evrak stüdyosudur.

- **Sürüm:** `1.2.0` (`versionCode 3`)
- **Paket Adı:** `com.vezir.docstudio`
- **Hedef Platform:** `Android 5.0 (minSdk 21)` — `Android 16 (targetSdk 36)`
- **Dil Desteği:** Türkçe (`values-tr`) ve İngilizce (`values`)
- **Lisans:** GNU GPL-3.0

---

## Özellikler

### Çekirdek Stüdyo
- **Gerçek 300 DPI CCITT Group 4 Faks Formatı:** Ara TIFF adımına gerek kalmadan 1-bit G4 verisini doğrudan PDF içine gömer (`CCITTFaxDecode`, `K=-1`) veya **akışlı (O(1) RAM) çok sayfalı G4 TIFF** üretir.
- **Gelişmiş Uyarlamalı S/B (Bradley-Roth):** 64-bit integral görüntü tabanlı, dinamik pencereli eşikleme ile gölgeli/eğimli taramalarda dahi yazıları korur.
- **Kayıpsız Vektör PDF Birleştirme:** `PdfBox-Android` ile düzenlenmemiş PDF sayfalarını vektör kalitesini bozmadan kopyalar ve birleştirir.
- **Otomatik Köşe Bulma & Perspektif Düzeltme:** `OpenCV` çoklu-hatlı 4 köşe tespiti, kenar ortasından paralel sürükleme, özel `Canvas` **2.5x büyüteç**, leke silici fırça ve geri al (`Undo`).
- **Çok Sayfalı TIFF Okuma & Paylaşım:** Saf Java IFD okuyucu ve `OpenCV` (`libtiff`) ile tek/çok sayfalı TIFF açma ve doğrudan paylaşım menüsü (`image/tiff`).
- **Katmanlı Çevrimdışı OCR (Tesseract):** `tur` ve `eng` hızlı dil paketleri (`tessdata_fast`) uygulama içinde gömülüdür. Ek diller (`deu`, `spa`, `fra`, `ara`, `rus`) yalnızca kullanıcı onayıyla bütünlük kontrolü yapılarak indirilir ve **Ayarlar → OCR Dil Paketleri** ekranından yönetilip silinebilir. Tüm PDF filtreleriyle kelime konumlu aranabilir metin katmanı ekler, korur veya görünmez OCR katmanını siler (gömülü OFL `NotoSans` + `NotoSansArabic` fontlarıyla). Büyük PDF'lerde (30+ sayfa) metin katmanı analizi arka planda aşamalı çalışır ve çok sayfalı OCR dışa aktarmada 2 aşamalı ön-yükleme boru hattı kullanılır.
- **Seçili Sayfaları Doğrudan Dışa Aktarma & Sıralama:** Sayfalar ızgarasında `◀ / ▶` ile sıralama, oturumu bozmadan **Seçilileri Dışa Aktar** (PDF / G4 TIFF).
- **Arka Plan Dayanıklılığı:** Activity yaşam döngüsünden bağımsız `ExportRunner` (`PendingOutcome` tamponlu), Android 14–16 uyumlu hafif Foreground `ExportService`, süreç ölümü kurtarma (`SessionPersistence`, parola diske yazılmaz), iptal desteği ve şifreli PDF parola kurtarma.
- **Açık / Koyu / Sistem Teması:** Koyu tema varsayılan olmak üzere 3 tema seçeneği ve isteğe bağlı **Hata Denetim Merkezi**.

### Modüler "Lego" Özellikler (`Ayarlar → Modüller`)
Tüm ek modüller ilk kurulumda **kapalıdır**; yalnızca açılan modüller arayüzde görünür ve dışa aktarmayı etkiler:
- **Sayfa Boyutlandırma:** A5–A0, Letter, Legal veya özel cm olarak yeniden boyutlandırma.
- **Çözünürlük (DPI) & Kalite:** Çıktı dosyaları için `150 / 200 / 300 DPI` ve renkli/gri sıkıştırma kalitesi (`%90 / %75 / %55`) seçimi.
- **Çoklu Yerleşim (N-Up):** Tek PDF yaprağına `2` (yan yana) veya `4` (2×2 ızgara) sayfa yerleştirme.
- **Filigran & Sayfa No:** Kullanıcının kendi belirlediği serbest çapraz filigran metni ve altbilgi sayfa numarası (`1 / N`).
- **PDF Şifre & Gizlilik:** Çıktı PDF'ini 128-bit parola ile şifreleme ve PDF meta verilerini (yazar, tarih, oluşturucu) temizleme.
- **Toplu Adlandırma:** Dosya/sayfa bazlı çıktılara özel önek ve tarih (`YYYY-AA-GG`) ekleme.
- **Hızlı Profiller:** Üst barda tek tık hazır profil kısayolunu gösterme.
- **Gelişmiş Tarama & Seçim:** Otomatik hizalama (`Auto-Deskew`), parlaklık/kontrast ince ayarı, hızlı tek sayfa OCR metin görüntüleyici, boş sayfa algılama, aralık seçimi (`1-5, 8`), seçili sayfaları çoğaltma ve boş ayırıcı sayfa ekleme.
- **El Yazısı İmza:** Hazır damga olmadan kullanıcının kendi çizdiği şeffaf imzayı sayfaya yerleştirme.

---

## Derleme ve Test

> Not: `AGP 8.10.1` + `Gradle 8.11.1` için **JDK 17 veya JDK 21** kullanılmalıdır.

```powershell
$env:JAVA_HOME = '<JDK_21_PATH>'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"

# Lint + Debug APK + Release AAB
.\gradlew.bat :app:lintDebug :app:assembleDebug :app:bundleRelease

# i18n tutarlilik kontrolu + saf JVM JUnit 4 birim testleri
powershell -ExecutionPolicy Bypass -File scripts\run-tests.ps1
```

Release imzalama için [keystore.properties.example](keystore.properties.example) dosyasını `keystore.properties` olarak kopyalayıp kendi keystore bilgilerinizi girin.
