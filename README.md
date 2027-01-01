# Sesli Kitap

PDF kitapları doğal Türkçe sesle okuyan Windows programı ve Android uygulaması.

![Bilgisayarda okuma](resimler/bilgisayar.png)

## İndir

**[Son sürümü indir](https://github.com/mehmetisik/SesliKitap/releases/latest)**

- **Windows 10 / 11:** `SesliKitap-1.4.exe`. Kurulum yok, çift tıklayınca açılır. Program imzasız olduğu için Windows ilk açılışta uyarı gösterebilir.
- **Android 6 ve üstü:** `SesliKitap-Android-1.6.apk`. Kurarken "bilinmeyen kaynaklar" izni istenir; kurulumdan sonra kapatabilirsiniz.

## Bilgisayarda

- PDF'i **Emel** veya **Ahmet** sesiyle okur, okunan cümleyi sayfada boyar, kaldığınız yeri hatırlar.
- **Taranmış PDF'leri** de okur: yazıyı Windows'un kendi yazı tanımasıyla, internetsiz çıkarır.
- Bölümleri **MP3**'e çevirir.
- Uyku zamanlayıcısı, yanlış okunan kelimeleri düzeltme listesi, kitaplık.
- **Telefona aktar:** Kitabı doğal sesle okutup tek dosyaya kaydeder; telefondaki uygulama bu dosyayı çalar.

## Telefonda (Android 6 ve üstü)

<img src="resimler/telefon.png" width="260" alt="Telefonda okuyucu ekranı">

- Ekran kapalıyken de okur, kilit ekranından yönetilir.
- Bilgisayarda hazırlanan doğal sesli kitabı internetsiz çalar; PDF'i telefonun kendi sesiyle de okuyabilir.
- İri yazılı okuyucu ekranıyla eski bir telefon kitap okuyucuya dönüşür.
- İnternet izni istemez.

## Bilmeniz gerekenler

- Bilgisayarda okurken internet gerekir: kitabın metni seslendirilmek üzere Microsoft'un ses servisine gönderilir. Özel belgelerde bunu göz önünde bulundurun.
- Ses, [edge-tts](https://github.com/rany2/edge-tts) ile alınır. Bu, Microsoft'un desteklediği resmî bir yol değildir; servis değişirse ses gelmeyebilir.
- Yalnız okuma hakkınız olan kitaplarda ve kişisel kullanım için kullanın; hazırladığınız ses kayıtlarını paylaşmayın.
- El yazısı ve yan çevrilmiş taramalar desteklenmez.

## Windows programını derleme

1. [Python](https://www.python.org/downloads/) kurun, kurulumda **Add python.exe to PATH** kutusunu işaretleyin.
2. Bu sayfada **Code > Download ZIP** ile dosyaları indirip bir klasöre çıkarın.
3. `DERLE.bat` dosyasına çift tıklayın. İlk seferde gereken parçaları indirir, birkaç dakika sürer.
4. Program `Program\SesliKitap.exe` olarak oluşur.

## Android uygulamasını derleme

JDK 21 ile Android SDK (build-tools 35.0.0, platform 35) gerekir; yolları `android/derle.py` dosyasının başında yazın, sonra `python android/derle.py` çalıştırın. Gradle ve Android Studio gerekmez. İlk derlemede size ait bir imza anahtarı oluşur; onu saklayın ve paylaşmayın.

Geliştirme notları: [AGENTS.md](AGENTS.md) ve [android/AGENTS.md](android/AGENTS.md). Kullanılan parçaların lisansları: [UCUNCU-TARAF.md](UCUNCU-TARAF.md).

Fikir ve denemeler benden, kod Claude ile birlikte yazıldı. · [teknomiri.com](https://teknomiri.com)
