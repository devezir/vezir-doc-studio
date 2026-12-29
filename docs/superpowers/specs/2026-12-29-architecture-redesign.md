# Vezir Evrak Stüdyosu — Mimari Yeniden Tasarım Spesifikasyonu

**Tarih:** 2026-12-29  
**Referans Metodoloji:** `obra/superpowers` (odaklı tek sorumluluklu modüller, minimum bağımlılık, TDD, kanıt tabanlı doğrulama, otomatik CI kapıları)

## Amaç

Mevcut AndroidX'siz, %100 cihazda çalışan **Vezir Evrak Stüdyosu** (`com.vezir.docstudio`) projesinin çalışma zamanı davranışını bozmadan:
1. Saf iş mantığını Android UI sınıflarından ayırmak (`OcrPolicy`, `ExportNaming`, `EditorSessionState`).
2. Otomatik, tek komutla çalışan Gradle birim test ağını (`JUnit 4`) kurmak.
3. i18n anahtar paritesini ve kullanılmayan anahtarları denetleyen otomatik betik (`scripts/check-i18n.py`) eklemek.
4. GitHub Actions CI iş akışı (`.github/workflows/ci.yml`) ile lint, test, i18n ve derleme kapılarını zorunlu kılmak.

## Global Constraints

- **Çalışma zamanı bağımlılık sınırı:** AndroidX / Compose eklenmez. Yalnızca mevcut 3 kütüphane (`pdfbox-android`, `opencv`, `tesseract4android`) korunur. Test için yalnızca `testImplementation 'junit:junit:4.13.2'` kullanılır.
- **Platform:** `minSdk 21`, `targetSdk 36`, `compileSdk 36`, `Java 8`.
- **Lint:** `abortOnError true`, `error 'NewApi', 'MissingTranslation'`.
- **Gizlilik:** %100 cihazda işleme; belge içeriği, dosya adı, URI ve OCR metni hata loglarına girmez.
- **i18n:** `values/strings.xml` ve `values-tr/strings.xml` anahtarları birebir eşit, kullanılmayan anahtar sayısı `0`.
- **Bellek güvenliği:** Render/decode tavanı 16 MP; kayan pencereli Bradley-Roth ve akışlı CCITT G4 korunur.

## Kapsam (Bu Uygulama Turu)

- **Faz 0:** `docs/superpowers/specs/`, `docs/superpowers/plans/`, `scripts/check-i18n.py`.
- **Faz 1:** `junit:junit:4.13.2` + `EngineSelfTest` yanında Gradle JUnit test sınıfları (`OcrPolicyTest`, `ExportNamingTest`, `EditorSessionStateTest`, `PageGeometryTest`, `PaperSizeAndSpecTest`, `EngineCoreTest`).
- **Faz 2:** `.github/workflows/ci.yml`.
- **Faz 3:** `engine/OcrPolicy.java`, `engine/ExportNaming.java`, `ui/editor/EditorSessionState.java` sınıflarının TDD ile çıkarılıp `ExportOrchestrator.java` ve `EditorActivity.java` içine bağlanması.

## Sonraki Fazlara Bırakılanlar (Onay Sonrası)

- **Faz 4:** `ExportOrchestrator.java` dosyasının `PdfBatchExporter`, `TiffExporter`, `ImageFolderExporter`, `TxtExporter` olarak bölünmesi.
- **Faz 5:** `MainActivity.java` dosyasının `ImportService`, `SizeAccordionView`, `FilterOcrSection`, `ExportSectionView`, `FileListAdapter`, `SettingsDialogs` bileşenlerine bölünmesi ve `PagesActivity` diyaloglarının ayrılması.
