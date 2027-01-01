# Sesli Kitap (Android) – geliştirme kılavuzu

Bilgisayardaki Sesli Kitap'ın telefon sürümü. Kullanıcının önceliği: **en az işlemci, bellek ve pil**; ekran kapalıyken de okuması.

## Yapı
- `Metin.java` – ham sayfa yazısından cümle ve bölüm; `../src/metin.py`'nin birebir karşılığı. Birini değiştirince diğerini de değiştirin, `test/karsilastir.py` ile karşılaştırın.
- `Kitap.java` – çözülmüş kitabın küçük metin dosyası; `Depo.java` – kitaplık, kalınan yer, ayarlar
- `Aktarici.java` – PDF'i bir kez okur (pdfium), yazısını saklar; PDF saklanmaz
- `Okuyucu.java` – okuma servisi (bildirim, kilit ekranı, uyku, arama, kulaklık); `AnaEkran.java` – iki ekran
- `Duzeltici.java` – kelime düzeltmeleri (`../src/duzelt.py` karşılığı)
- `lib/pdfiumandroid-1.0.32-yalin.jar`: Maven `io.legere:pdfiumandroid:1.0.32` içinden coroutine kullanan sınıflar çıkarılmış hali; `jni/` aynı paketten
- `lib/kotlinx-coroutines-core-jvm-1.8.1.jar`: **gerekli**; `PdfiumCore` açılırken `Mutex` kullanır. 1.2'de yoktu, hiçbir PDF açılmadı. `koru.pro`'ya `-dontwarn **` eklemeyin: eksik sınıfı gizler, derleme o zaman durmaz.

## Kararlar
- Ses, telefonun kendi seslendirmesidir (`TextToSpeech`). Bilgisayardaki Emel sesi resmî olmayan bir servistendir; APK'ya konmadı.
- Varsayılan motorda Türkçe yoksa kurulu öbür motorlar denenir (en son kurulan başta), bulunan hatırlanır; ses uygulaması kurulup silinince baştan aranır. Samsung'un ses yükleme sayfası kullanıcının telefonunda (Android 7) boş açıldı, oraya gidilmez.
- "Türkçe ses kur" seçenek sunar: Google (Play Store veya Google sesi varsa), Piper (sherpa-onnx, huggingface; işlemciye göre arm64/armv7) ve eSpeak NG (GitHub). Dosyayı tarayıcı indirir, uygulamanın internet ve kurma izni yoktur. RHVoice Türkçe bilmez. github.com ve f-droid.org sertifikasını (ISRG) Android 7.0 sistemi tanımaz, bazı tarayıcılarda açılmayabilir; huggingface tanınır.
- Hazır ses kaydı (`Kitap.zaman` doluysa): `Okuyucu` telefonun sesini hiç açmaz, `MediaPlayer` ile çalar. `kayitAdim` yalnız sonraki cümlede (ekran kapalıyken ~1 dakikada) uyanır; yer gerektiğinde kaydın konumundan bulunur (`yeriBul`). MP3 sabit hızlı ve başlıksızdır, arama bu yüzden isabetlidir. Ses `noBackup/ses` altında, yer yoksa hafıza kartındadır (`ses_<kimlik>` ayarı).
- Okuyucu ekranı (`buyuk` ayarı): iri yazı ve düğmeler, tam ekran; açıkken uygulama son kitapla açılır ama okumaya başlamaz.
- Döngü ve saniyelik zamanlayıcı eklemeyin: iş yalnız cümle başlayıp bitince yapılır. Ekran kapalıyken arayüz güncellenmez (`Okuyucu.ekran` boş). Duraklatınca işlemci kilidi bırakılır, 5 dk sonra servis kapanır.
- Android'de `UNICODE_CHARACTER_CLASS` desteklenmeyebilir (`Metin.U`).
- En az Android 6 (API 23; PDF motorunun alt sınırı). Android 8'den yeni çağrılar `YENI` ile ayrılır; Android 6'da olmayan Java 8 yöntemleri (`Map.merge`, `List.sort`, `removeIf`, `stream`) kullanılmaz ve testler bunu yakalamaz.
- Taranmış PDF okunmaz; bilgisayardaki "Telefona aktar" aynı metin biçimini (`SESLIKITAP1`, `.skitap`) yazar, telefon doğrudan ekler. Biçim değişirse `../src/metin.py: telefona_yaz` ile birlikte değişmeli.

## Derleme ve test
- `python derle.py` → `SesliKitap-Android-X.Y.apk` (Gradle yok; JDK ve SDK `C:\Araclar`). Yeni sürümde `SURUM_KODU` 1 artırılır. APK masaüstüne kopyalanır.
- `seslikitap.keystore` + `anahtar-parola.txt`: imza anahtarı. **Kaybolursa yeni sürüm eskisinin üzerine kurulamaz.** Paylaşılmaz.
- `..\.venv\Scripts\python test\karsilastir.py kitap.pdf` – metin çözücü, bilgisayar sürümüyle karşılaştırma
- `python test\sina.py <robolectric klasörü>` – uygulama davranışı; jar'lar `robolectric_indir.py` ile, `android-all-instrumented` 15/14/8.0 Maven'dan. PDF motoru ve gerçek ses burada çalışmaz, telefonda denenmelidir.
