# Yakala

Kopyaladığın video linkini yakalayan ve "indirmek ister misin?" diye soran video indirici.
Windows ve Android için. YouTube, Shorts, Instagram, TikTok, X, Threads, Facebook, Reddit, Pinterest, Snapchat, Twitch, Vimeo ve
yt-dlp'nin desteklediği diğer siteler.

## Klasörler

| Klasör | İçerik |
|---|---|
| `pc/` | Windows uygulaması (Electron) |
| `android/` | Android uygulaması (Kotlin, Compose) |
| `shared/plugins/` | yt-dlp için yazılmış Threads eklentisi |
| `shared/link-cases.json` | İki uygulamanın da sınandığı ortak link örnekleri |

Yeni bir siteyi "sorulacak linkler" listesine eklemek için `pc/lib/links.js` ve `android/.../Links.kt` dosyalarını birlikte değiştir,
örneğini `shared/link-cases.json` içine yaz.

## Derleme

```
cd pc && npm install && npm run fetch && npm test && npm run dist     # dist/Yakala-Kurulum.exe
cd android && gradle test assembleRelease                             # app/build/outputs/apk/release/
```

Android sürümünü imzalamak için `android/keystore.properties` gerekir (`storeFile`, `password`, `alias`).
Bu dosya ve anahtar depoya girmez. **Kaybolursa eski sürümün üzerine güncelleme kurulamaz**, yedekle.

## Notlar

- Site girişleri sitenin kendi sayfasında yapılır, çerezler yalnızca cihazda durur.
- İndirme motoru günde bir kez kendini günceller. Ayarlar'dan elle de güncellenir.
- yt-dlp (Unlicense) ve FFmpeg (PC: LGPL) uygulamayla birlikte dağıtılır.
