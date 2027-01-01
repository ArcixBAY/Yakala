# Yakala

Kopyaladığın video linkini yakalayan ve "indirmek ister misin?" diye soran ücretsiz video indirici.
YouTube, Shorts, Instagram (hikâyeler dahil), TikTok, X, Threads, Facebook, Reddit, Pinterest, Snapchat, Twitch, Vimeo ve daha fazlası.

## İndir

| Cihaz | Dosya |
|---|---|
| **Android telefon** | [Yakala-Android.apk](https://github.com/ArcixBAY/Yakala/releases/latest/download/Yakala-Android.apk) |
| **Windows bilgisayar** | [Yakala-Kurulum.exe](https://github.com/ArcixBAY/Yakala/releases/latest/download/Yakala-Kurulum.exe) |
| Eski Android telefon (üstteki kurulmazsa) | [Yakala-Android-eski-telefon.apk](https://github.com/ArcixBAY/Yakala/releases/latest/download/Yakala-Android-eski-telefon.apk) |

**Telefona kurulum:** Dosyayı indir, aç. "Bilinmeyen uygulama" izni isterse izin ver, sonra **Yükle**'ye bas.

**Bilgisayara kurulum:** Dosyaya çift tıkla. Mavi uyarı çıkarsa **Ek bilgi > Yine de çalıştır** de. Uyarı, uygulamanın ücretli bir
yayıncı sertifikası olmadığı için çıkar.

Yeni sürüm çıkınca uygulama kendisi haber verir.

## Kullanım

1. Bir videonun linkini kopyala.
2. Yakala'yı aç. Linki görüp indirmek isteyip istemediğini sorar.
3. Kaliteyi seç, **İndir**'e bas.

> Yalnızca kendi videolarını ya da indirmeye iznin olan videoları indir. Sitelerin kullanım koşullarına ve telif haklarına uymak
> kullanıcının sorumluluğundadır.

## Gizlilik

- Uygulama bilgi toplamaz. Site girişleri sitenin kendi sayfasında yapılır, yalnızca cihazında saklanır.
- Yeni sürüm ve duyuru var mı diye birkaç saatte bir bu depodaki `yayin/durum.json` dosyasına, motor güncellemesi için de
  günde bir kez yt-dlp'nin GitHub sayfasına bakar. Duyurular Ayarlar'dan kapatılabilir.

## Geliştiriciler için

| Klasör | İçerik |
|---|---|
| `pc/` | Windows uygulaması (Electron) |
| `android/` | Android uygulaması (Kotlin, Compose) |
| `shared/plugins/` | yt-dlp için yazılmış Threads ve Instagram eklentileri |
| `shared/*-cases.json` | İki uygulamanın da sınandığı ortak örnekler |
| `yayin/durum.json` | Uygulamaların okuduğu son sürüm ve duyuru |

```
cd pc && npm install && npm run fetch && npm test && npm run dist     # dist/Yakala-Kurulum.exe
cd android && gradle test assembleRelease                             # app/build/outputs/apk/release/
```

Android sürümünü imzalamak için `android/keystore.properties` gerekir (`storeFile`, `password`, `alias`).
Bu dosya ve anahtar depoya girmez. **Kaybolursa eski sürümün üzerine güncelleme kurulamaz**, yedekle.

Yeni bir siteyi "sorulacak linkler" listesine eklemek için `pc/lib/links.js` ve `android/.../Links.kt` dosyalarını birlikte değiştir,
örneğini `shared/link-cases.json` içine yaz.

### Yeni sürüm yayınlama

1. Sürüm numarasını `pc/package.json` ve `android/app/build.gradle.kts` içinde artır (`versionCode` da artmalı), iki uygulamayı derle.
2. GitHub'da `v1.2.3` etiketiyle bir sürüm (release) aç, üç dosyayı yukarıdaki tablodaki adlarıyla yükle.
3. `node yayin/surum.js 1.2.3 "Yenilikler" <dosyaların klasörü>` çalıştır, değişen `durum.json` dosyasını gönder.
   Kullanıcılara uyarı bu adımdan sonra gider, bu yüzden dosyalar önce yüklenmiş olmalı.

### Duyuru yayınlama

`yayin/durum.json` içindeki `duyuru` bölümünü değiştir. Her yeni duyuruya yeni bir `id` ver, `bitis` gününden sonra gösterilmez.

Özel günler `takvim` bölümündedir ve günü gelince kendiliğinden gösterilir. Her yıl aynı gün olanlar `gun` (ay-gün) ile yazılır. Dinî
bayramların tarihi her yıl değiştiği için `bas` ve `bit` ile, **her yıl yeni tarihleri açıklanınca** eklenmelidir.

## Lisans

[GPL-3.0](LICENSE). Kullanılan başlıca parçalar: yt-dlp (Unlicense), FFmpeg (LGPL/GPL), youtubedl-android (GPL-3.0), Electron (MIT).
