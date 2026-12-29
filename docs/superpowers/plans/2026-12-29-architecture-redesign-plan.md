# Vezir Evrak Stüdyosu Mimari İyileştirme Uygulama Planı

> **Metodoloji:** `obra/superpowers` (`writing-plans`, `test-driven-development`, `verification-before-completion`).

**Goal:** Vezir Evrak Stüdyosu'nda saf iş kurallarını küçük, test edilebilir sınıflara ayırmak, Gradle JUnit test ağını kurmak, i18n kontrol betiğini ve GitHub Actions CI kapısını eklemek.

**Architecture:** Mevcut AndroidX'siz çekirdek korunarak yalnızca saf Java politika/durum sınıfları (`OcrPolicy`, `ExportNaming`, `EditorSessionState`) çıkarılır; `ExportOrchestrator` ve `EditorActivity` bu sınıflara delege edilir.

**Tech Stack:** Java 8, Gradle 8.11.1, AGP 8.10.1, JUnit 4.13.2 (test only), Python 3 (stdlib i18n kontrolü), GitHub Actions.

**Spec:** `docs/superpowers/specs/2026-12-29-architecture-redesign.md`

## Global Constraints

- `minSdk 21`, `targetSdk 36`, `compileSdk 36`, `Java 8`.
- `error 'NewApi', 'MissingTranslation'`, `abortOnError true`.
- AndroidX eklenmez; yeni bağımlılık yalnızca `testImplementation 'junit:junit:4.13.2'`.
- `values/strings.xml` ↔ `values-tr/strings.xml` birebir eşit ve 0 kullanılmayan anahtar.
- `versionName "1.1.0"`, `versionCode 2` korunur.

## Review Focus

1. `DIGITAL_TEXT` katmanlı bir sayfada `REMOVE_OCR` istendiğinde metin korunmalı (`KEEP`).
2. `skipDigitalTextOnOcr == true` iken `DIGITAL_TEXT` sayfasında `RE_OCR` atlanmalı (`KEEP`); `false` iken çalışmalı.
3. Kırpılmış (`geometryModified == true`) ve metin katmanlı sayfada `KEEP` istense bile otomatik `RE_OCR` tetiklenmeli.
4. Dosya adında Windows/SAF yasak karakterleri (`\ / : * ? " < > |`) temizlenmeli ve çakışan adlar `_2`, `_3` ile tekilleştirilmeli.
5. Editörde yalnızca döndürme yapıldığında vektör PDF korunmalı (`needRasterSave == false`); kırpma/fırça yapıldığında `bakedRotationDegrees` ve en/boy oranı doğru güncellenmeli.

---

### Task 1: i18n Kontrol Betiği (`scripts/check-i18n.py`)
- [x] **Step 1:** `values/strings.xml` ve `values-tr/strings.xml` anahtar paritesi ile kullanılmayan anahtar sayısını kontrol eden sıfır bağımlılıklı Python betiği yaz.
- [x] **Step 2:** `python scripts/check-i18n.py` çalıştırıp `OK` çıktısını doğrula.

### Task 2: Saf Java Politika ve Durum Sınıfları
- **Create:** `app/src/main/java/com/vezir/docstudio/engine/OcrPolicy.java`
  - `resolveEffectiveOcr(TextLayerKind, OcrAction, OcrAction, boolean, boolean)`
- **Create:** `app/src/main/java/com/vezir/docstudio/engine/ExportNaming.java`
  - `buildUniqueBaseName(String, int, Set<String>)`
- **Create:** `app/src/main/java/com/vezir/docstudio/ui/editor/EditorSessionState.java`
  - `needsRasterSave(boolean rasterDirty, boolean cornersModified)`
  - `applyNonRasterRotation(int currentPageRotation, int editorRotatedDeg)`
  - `computeBakedDimensions(float prevW, float prevH, int editorRotatedDeg, boolean geometryChanged, int bmpW, int bmpH)`
- **Modify:** `ExportOrchestrator.java` ve `EditorActivity.java` bu sınıflara delege eder.

### Task 3: Gradle JUnit 4 Test Ağı
- **Modify:** `app/build.gradle` (`testImplementation 'junit:junit:4.13.2'`).
- **Create:**
  - `app/src/test/java/com/vezir/docstudio/engine/EngineCoreTest.java` (`CcittG4Encoder`, `TiffWriter`, `AdaptiveThreshold`, `MagicColorFilter`, `PaperSize`, `PageGeometry`)
  - `app/src/test/java/com/vezir/docstudio/engine/OcrPolicyTest.java`
  - `app/src/test/java/com/vezir/docstudio/engine/ExportNamingTest.java`
  - `app/src/test/java/com/vezir/docstudio/ui/editor/EditorSessionStateTest.java`

### Task 4: Otomatik CI Kapısı
- **Create:** `.github/workflows/ci.yml`
  - Python i18n check + JDK 21 + Android SDK ile `:app:testDebugUnitTest :app:lintDebug :app:assembleDebug`.

### Task 5: Tam Doğrulama
- `python scripts/check-i18n.py`
- `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:bundleRelease "-Pandroid.overridePathCheck=true" --no-daemon`
- `jarsigner -verify app\build\outputs\bundle\release\VezirDocStudio-v1.1.0-vc2-release.aab`
