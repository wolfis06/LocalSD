# Yerel Görsel Üretici (LocalSD)

Telefonda, internet olmadan yapay zekâ ile görsel üreten Android uygulaması.
Motor: [stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp) (CPU).
Model: SD-Turbo (GGUF, ~2 GB), ilk açılışta uygulama içinden indirilir.

## APK'yı GitHub'da derletme (bilgisayarda)

1. Bu klasörü bir GitHub deposuna yükle:
   - github.com → **New repository** (adı: `LocalSD`, Public veya Private).
   - Depo sayfasında **uploading an existing file** bağlantısına tıkla ve
     klasörün **içindekileri** (`.github` klasörü dahil) sürükle-bırak, **Commit changes**.
     `.github` gizli klasör olduğu için dosya yöneticisinde "gizli dosyaları göster" açık olmalı.
   - Ya da komut satırından:
     ```sh
     git init && git add . && git commit -m "ilk surum"
     git branch -M main
     git remote add origin https://github.com/KULLANICI/LocalSD.git
     git push -u origin main
     ```
2. Depoda **Actions** sekmesine gir. "APK derle" akışı yüklemeden hemen sonra başlar
   (başlamazsa soldan seç → **Run workflow**). İlk derleme 20-40 dakika sürebilir.
3. Akış bitince en altta **Artifacts → LocalSD-apk** dosyasını indir, zip'ten çıkar.
4. APK'yı telefona gönder ve kur (Android "bilinmeyen kaynaklardan yükleme" izni isteyecek).

## İlk kullanım

1. Uygulamayı aç → **Modeli indir (≈2 GB)**. Wi-Fi önerilir. İndirme kesilirse
   butona tekrar basınca kaldığı yerden devam eder.
2. Bir prompt yaz (İngilizce en iyi sonucu verir) → **Üret**.
3. İlk üretimde model belleğe okunduğu için uzun sürer; sonrakiler daha hızlıdır.
4. Üretim sırasında uygulamayı kapatma/arka plana atma; ekran açık kalır.

## Hız ipuçları

- Çözünürlük ve adım sayısı süreyi doğrudan etkiler. Önce 256 veya 384 ve 1 adım dene.
- "İşlemci çekirdeği" ayarını 3-6 arasında dene; en hızlı değer telefona göre değişir.
- Daha hızlı kod yolu için GitHub'da **Actions → APK derle → Run workflow** ekranında
  `arm_arch` alanına `armv8.2-a+dotprod+i8mm+fp16` yazıp yeniden derlet.
  Telefonun işlemcisi desteklemiyorsa uygulama kapanır; o durumda alanı boş bırakıp derlet.

## Sorun giderme

- Derleme hata verirse Actions sayfasında kırmızı adıma tıkla ve hata metnini paylaş.
- Uygulama "Hata: ..." yazarsa metni olduğu gibi paylaş.
- Çökerse: bilgisayarda `adb logcat -s LocalSD sd.cpp AndroidRuntime` çıktısı çok yardımcı olur.

## Notlar

- Sabitlenmiş sürümler: stable-diffusion.cpp `af25402`, ggml `5db9ef6` (`scripts/fetch_sd.sh`).
- Model: [Green-Sky/SD-Turbo-GGUF](https://huggingface.co/Green-Sky/SD-Turbo-GGUF)
  (Stability AI Community Licence). Ticari kullanımdan önce lisansı kontrol et.
- Yalnızca `arm64-v8a` cihazlar desteklenir. Android 10 (API 29) ve üstü gerekir.
- Video üretimi bu sürümde yok.
