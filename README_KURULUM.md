# FluidPulse Spotify — Oppo A54 (4G) Kurulum Rehberi

Bu proje, **Oppo A54 4G (MediaTek Helio P35 / PowerVR GE8320 / ColorOS)** üzerinde **Spotify** çalarken diğer tüm uygulamaların üzerinde şeffaf olarak çalışabilen, **OpenGL ES 3.0 Navier-Stokes sıvı mekaniği** tabanlı bir müzik görselleştirici uygulamasıdır.

## Öne Çıkan Özellikler
- **PowerVR GE8320 Optimizasyonu:** `GL_RGBA8` sabit nokta (fixed-point) hız/basınç kodlaması ile sürücü hatası riski olmadan düşük GPU yükü ve 40 FPS dengeli mod.
- **İstediğin Yere Taşı & Hayalet Modu:** Başlattıktan sonra sıvıyı parmağınla ekranın istediğin noktasına sürükle; ardından **Dokunmayı Arkaya Geçir (Hayalet Mod)** anahtarını açarak WhatsApp, Instagram veya oyunlarda dokunmalarını engellemeden akışkan tepkiyi izle.
- **4 Farklı Sıvı Şekli:** Nebula Girdabı, Bas Halkası (Halo), İkiz Akım (Twin Jets) ve Plazma Alevi.
- **Akıllı Pil Koruması:** Spotify duraklatıldığında FPS otomatik olarak 12 FPS'e düşer.

## Android Studio ile APK Derleme
1. Bu klasörü çıkartın ve **Android Studio** ile `Open` diyerek açın.
2. Gradle senkronizasyonunun tamamlanmasını bekleyin.
3. Oppo A54 telefonunuzda **Ayarlar > Telefon Hakkında > Sürüm > Derleme Numarası** üzerine 7 kez dokunup **Geliştirici Seçenekleri > USB Hata Ayıklama**'yı açın.
4. Telefonu USB ile bağlayıp **Run (▶)** tuşuna basın veya **Build > Build Bundle(s) / APK(s) > Build APK(s)** ile `.apk` dosyasını oluşturup telefonunuza yükleyin.

## Oppo A54 (ColorOS) İçin Önemli Ayarlar
- Uygulama içinden **Üstte Göster** ve **Ses Analizi** izinlerini verin.
- ColorOS'in arka planda servisi kapatmaması için **Oppo Pil Optimizasyonunu Kapat** butonuna basın ve **Uygulama Yönetimi > FluidPulse Spotify > Pil Kullanımı** altından *"Arka plan etkinliğine izin ver"* seçeneğini aktif edin.
