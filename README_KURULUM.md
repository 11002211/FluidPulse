# Pulse 6

Android 8 ve üstü için bildirim, müzik ve cihaz durumunu diğer uygulamaların üstünde gösteren dinamik ada.

## Başlangıç

1. Ana ekranda örnek adaya dokunarak mini ve geniş görünümü dene. Ada turu, sistem bildirimlerine erişmeden çalışır.
2. **İzinler** bölümünden diğer uygulamaların üzerinde gösterme iznini ver. Medya oturumları ve bildirimler için Android bildirim erişimini ayrıca aç. Adım sayacı ve fener izinleri isteğe bağlıdır. Bu izinler yalnızca ilgili donanım varsa listelenir.
3. Sağ üst anahtarı açıp ana ekrana dön. Uygulama içindeyken ada varsayılan olarak gizlenir. Ayarlardan dokunma alanını görünür yapabilirsin.
4. Mini adaya dokunarak genişlet, yukarı kaydırarak gizle. Müzikte yatay kaydırma parça değiştirir. Bildirime dokunmak ilgili uygulamayı açar. Aşağı kaydırma ayrıntıları gösterir.

**Cam efekti.** Android 12 ve üstünde sistem destekliyorsa tek parçalı ada penceresinde arka plan bulanıklığı kullanılır. Android 11, güç tasarrufu ve üretici kısıtlamaları için katmanlı yarı saydam yüzey, kenar ışığı ve albüm renkleri bulunur. Tam siyah temada cam kapalıdır. Pulse ekran görüntüsü almaz.

**Cihazlar.** Her iki cihazda yerel eşitlemeyi etkinleştir, aynı özel anahtarı kaydet (en az 16 karakter) ve servisi çalıştır. Eşleştirme anahtarı JSON yedeğine eklenmez. Yalnızca güvenilen özel ağda kullan. Yerel ağ aktarımları uçtan uca şifreli değildir. Dosya ve uzaktan komut kabulü ayrı ayarlardır.

## Derleme

JDK 17, Gradle 8.11.1, Android SDK 36 ve Build Tools 35.0.0 ile proje kökünde çalıştır.

```sh
gradle testDebugUnitTest lintDebug assembleDebug assembleRelease
```

GitHub Actions ayrıca testleri, Lint ve R8 denetimlerini çalıştırır. Kurulabilir geliştirme paketi app/build/outputs/apk/debug/app-debug.apk içindedir. Release çıktısı imzasızdır. Farklı imzalı APK mevcut kurulumun üzerine yüklenemez. Ayarları ve kayıtları silmeden önce yedekle.
