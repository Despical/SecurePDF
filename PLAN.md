# SecurePDF — Proje Planı

> Çalışma adı: **SecurePDF** · Package: `dev.despical.securepdf` · Lisans: GPLv3 · Yayın: VDS (Docker Compose + nginx)

Amaç: PDF'leri güvenli şekilde görüntülemek. Kullanıcı PDF yükler, sunucu dosyayı zararlı içerikten arındırır, kullanıcı temiz kopyayı görüntüler, metadata'sını inceler/düzenler, tehdit raporunu görür. Giriş yalnızca admin paneli için var.

---

## 1. Teknoloji yığını

| Katman | Seçim |
|---|---|
| Dil / Runtime | Java 25 (virtual threads, AOT cache) |
| Framework | Spring Boot (Web, Security, Data JPA, Validation, Actuator, Cache) |
| Build | Gradle (Groovy DSL) |
| Yardımcılar | Lombok, MapStruct |
| Veritabanı | PostgreSQL + Flyway |
| Cache / Idempotency / Rate limit | Redis (Bucket4j, ShedLock) |
| PDF işleme | Apache PDFBox 3 |
| Antivirüs | ClamAV (`clamd`, Docker) |
| Görüntüleyici | PDF.js (scripting kapalı) |
| Frontend | Thymeleaf + Tailwind CSS + Vite |
| Auth (admin) | JWT (HttpOnly cookie, access + refresh), Argon2, TOTP 2FA |
| Monitoring | Actuator + Micrometer + Prometheus + Grafana, admin dashboard |
| API dokümanı | springdoc-openapi, hatalar RFC 9457 Problem Details |
| Test | JUnit 5, Cucumber, Testcontainers |
| Format / lisans | Spotless (`licenseHeader` ile GPLv3 header zorunlu) |
| Deploy | Docker, Docker Compose, nginx, GitHub Actions CI |

## 2. Kod standartları

Her Java dosyası şu header ile başlar (TNTRun stili):

```java
/*
 * SecurePDF - <kısa açıklama>
 * Copyright (C) 2026  Berke Akçen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
```

Class Javadoc:

```java
/**
 * @author Despical
 * <p>
 * Created at dd.MM.yyyy
 */
```

## 3. Güvenlik

- **CDR (Content Disarm & Reconstruction):** PDFBox ile aç → JavaScript, `OpenAction`, `AA` (additional actions), `Launch`, gömülü dosyalar, XFA, `SubmitForm`/`ImportData` aksiyonları temizlenir → temiz PDF yeniden yazılır. Kullanıcıya **yalnızca temiz kopya** sunulur.
- **Tehdit raporu + risk skoru** (Temiz / Şüpheli / Tehlikeli): bulunan JS, otomatik aksiyonlar, gömülü dosyalar, dış linkler, formlar, şifreleme vb.
- **ClamAV** taraması (yükleme sırasında).
- **Magic byte kontrolü** (`%PDF-`), uzantıya güvenilmez.
- **Boyut sınırı:** limitin üzerindeki dosyalar **hiç işlenmez, reddedilir** (nginx `client_max_body_size` + uygulama kontrolü). Sayfa sayısı sınırı, işlem timeout'u, PDFBox temp-file bellek modu (decompression bomb koruması).
- **Görüntüleyici:** PDF.js `enableScripting: false`, `isEvalSupported: false`; nonce'lu katı CSP; `X-Content-Type-Options`, `Referrer-Policy`, `Permissions-Policy`, HSTS.
- **Admin:** JWT HttpOnly cookie (kısa ömürlü access + refresh), Argon2 hash, TOTP 2FA, brute-force kilitleme, CSRF koruması.
- **Rate limit:** nginx `limit_req` + Redis Bucket4j.
- **Hash kara listesi:** admin bir SHA-256'yı engelleyebilir.

## 4. Kullanıcı (anonim) özellikleri

- Sürükle-bırak, dosya seçme ve Ctrl+V ile yükleme.
- Yüklemede **silme token'ı** verilir (erken silme için).
- Saklama süresi seçimi (1 / 7 / 30 gün; admin üst sınırı belirler).
- Opsiyonel link şifresi, opsiyonel "tek görüntülemelik" link.
- Paylaşım: kısa link + QR kod.
- **Görüntüleyici:** PDF.js; metin seçince imleç yanında ikonlu bir **bağlam menüsü** açılır.
- **Metadata:** görüntüleme, **düzenleme** ve tek tıkla tüm metadata'yı silme; düzenlenmiş PDF indirilebilir.
- **İçerik düzenleme yok** (Word tarzı metin/sayfa düzenleme kapsam dışı, ileride değerlendirilebilir).
- Tehdit raporu sayfası.
- "Report" (kötüye kullanım bildirimi) → admin paneline düşer.
- Türkçe / İngilizce, karanlık mod.

## 5. Veri, saklama ve idempotency

- **ID:** UUIDv7 (zaman sıralı, index dostu).
- Süresi dolan dosya **diskten silinir**, DB kaydı kalır (`status = EXPIRED`), UUID **asla tekrar kullanılmaz**.
- **İçerik tekilleştirme:** SHA-256 ile; aynı içerik diskte tek kopya (referans sayımı ile).
- **Idempotency:** `Idempotency-Key` header'ı, anahtar + yanıt Redis'te 24 saat TTL.
- **Temizlik job'u:** `@Scheduled` + ShedLock.
- **Depolama:** `StorageService` arayüzü; ilk implementation yerel disk (Docker volume), ileride MinIO/S3.

## 6. Performans

- Virtual threads, belleğe almadan stream upload.
- Dosya servisi nginx `X-Accel-Redirect` ile; HTTP Range desteği (PDF.js parça parça yükler).
- HTTP/2, Brotli/gzip, Vite hash'li asset'ler + uzun cache.
- PDF analiz sonuçları ve metadata DB'de; sık okunanlar Redis cache'te.
- Java 25 AOT cache ile hızlı açılış.

## 7. Admin paneli

- Giriş (JWT + 2FA).
- Dashboard: günlük yükleme, disk kullanımı, tehdit istatistikleri, işlem süreleri, kuyruk durumu.
- Dosya yönetimi: listeleme, arama, erken silme, hash kara listesi.
- Report'lar.
- Ayarlar: maksimum boyut, maksimum saklama süresi vb.
- Audit log (admin işlemleri).
- Grafana bağlantısı (Prometheus metrikleri).

## 8. Test

- JUnit 5: kritik birimler (CDR temizleyici, risk skorlama, idempotency).
- Cucumber + Testcontainers (Postgres, Redis, ClamAV) senaryoları: zararlı PDF yükleme, limit üstü dosya, süre dolumu, idempotent tekrar istek, admin girişi.

## 9. Deploy (VDS)

- Docker Compose: `app`, `postgres`, `redis`, `clamav`, `nginx`, `prometheus`, `grafana`.
- nginx: TLS, HTTP/2, rate limit, `X-Accel-Redirect`, gövde boyutu limiti.
- GitHub Actions: build + test + image.
- Favicon seti, `site.webmanifest`, OG görselleri.

## 10. Son kararlar (02.12.2026)

Planlama sırasında netleşenler ve uygulamada plandan farklı olanlar:

- **Alan adı / repo:** `pdf.despical.dev`, public GitHub repo `Despical/SecurePDF`.
- **Varsayılan limitler:** 50 MB, 2000 sayfa, 7 gün saklama (üst sınır 30). Admin panelinden canlı değişir; sunucu sabit üst sınırı 100 MB / 10.000 sayfa.
- **Birden fazla admin:** `OWNER` ve `ADMIN` rolleri; adminleri yalnızca owner yönetir.
- **Seçim menüsü:** kopyala, vurgula (5 renk), altı çizili, üstü çizili, belgede ara, web'de ara, alıntı bağlantısı, kelime say. Vurgular yalnızca ekranda tutulur, PDF'e yazılmaz.
- **Testler:** Testcontainers yerine gömülü PostgreSQL (zonky) + jedis-mock; Docker olmadan çalışır. Aynı altyapı `./gradlew bootTestRun -PskipFrontend` ile yerel geliştirme sunucusunu da başlatır.
- **Spring Boot 4.2 / Jackson 3 / Spring Security 7** kullanıldı; parola hash'i Argon2.
- **Rate limit:** Bucket4j (Redis/Lettuce) + nginx `limit_req`.
- **Zamanlanmış iş:** retention job her 5 dakikada çalışır, ShedLock ile tek instance'ta.
- **AOT cache:** henüz açılmadı, ileride Dockerfile'a eklenebilir.

## 11. Yapılmadı / sonraya kalanlar

- VDS'e ilk kurulum (README'deki adımlar hazır, onay bekliyor).
- MinIO/S3 depolama, OCR, içerik düzenleme.
