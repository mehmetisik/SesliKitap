# Sesli Kitap – geliştirme kılavuzu

Bu dosya, programı ileride geliştirecek yapay zekâ (veya kişi) içindir.

## Program ne yapar
PDF kitabı doğal Türkçe sesle okur, okunan cümleyi sayfada boyar, kalınan yeri hatırlar, bölümleri MP3'e çevirir. İnternet ister: metin Microsoft'un ses servisine gider (kullanıcı 2026-12-29'da bunu bilerek seçti).

## Kullanıcı ve beklentileri
- Programcı değil, Türkçe konuşur. Bilgisayarı zayıf. Kapatınca arka planda hiçbir şey kalmaz; süren iş (MP3) pencerenin üstünde, durdurma düğmesiyle görünür.
- Biten exe sürüm numarasıyla masaüstüne kopyalanır (`SesliKitap-X.Y.exe`).

## Dosyalar
- `src/uygulama.py` – arayüz (PySide6), oynatma, `SURUM`
- `src/metin.py` – PDF'ten metin: sayfa başlığı/numarası ayıklama, satır sonu birleştirme, cümle, ses parçası, bölüm (yer imleri veya noktalı içindekiler; ikisi de yoksa 20 sayfalık bölümler)
- `src/tarama.py` – yazısı olmayan sayfaları Windows'un yazı tanımasıyla (Windows.Media.Ocr, Türkçe, internetsiz) okur; yan yana iki sayfayı ayırır, satırları sıralar
- `src/duzelt.py` – kelime düzeltme kuralları (`Duzeltici`) ve penceresi; kural bütün kitaplara veya tek kitaba (kimlik) ait olabilir
- `src/kitaplik.py` – Kitaplığım penceresi
- `src/sesli.py` – "Telefona aktar > Doğal sesle": kitabı seçili sesle okutup yazı + cümle zamanları + MP3'ü tek `.skitap` dosyasına yazar (`SESLIKITAP2`). Alınan sesler `%APPDATA%\SesliKitap\sesli\<kimlik>` altında birikir, iş yarıda kalırsa sürer, kitabın tamamı bitince silinir. Telefon yeri bayttan hesaplar: servis sabit hızlı 48 kbit MP3 dışında biçim verirse `_denetle` durdurur
- `metin.telefona_yaz` – Android uygulaması (`android/`, kendi kılavuzu var) için `.skitap` dosyası
- `src/ses.py` – `edge-tts` ile seslendirme, cümle zamanları, MP3 yazma
- Ayarlar ve kalınan yer: `%APPDATA%\SesliKitap\ayarlar.json` (testte `SESLIKITAP_VERI`). Tanınan taranmış sayfalar: `taranmis\<özet>.json`; tanıma değişirse `tarama.SURUM` artırılır. Kitap, içeriğinin özetiyle tanınır; adı değişse de yer korunur.

## Derleme ve test
- `DERLE.bat` → `Program\SesliKitap.exe` (betikten çağırırken bir parametre verin: hata olunca tuş beklemez)
- `.venv\Scripts\python test\test.py metin|arayuz|tarama|yeni|sesli|ses`: ekransız ve sessiz. Altı grup aynı anda çalışabilir (hafif). `ses` internete bağlanır, yalnız uydurma metin gönderir. Derlemeyi testlerle aynı anda çalıştırmayın.
- Derlenen exe'yi sınama: `SesliKitap.exe --dene <pdf> <sonuç.txt>` (`QT_QPA_PLATFORM=offscreen`, `SESLIKITAP_VERI` geçici klasör). PDF'in ilk parçalarını ses servisine gönderir.

## GitHub
- Depo herkese açık: github.com/mehmetisik/SesliKitap. Göndermeden önce kişisel bilgi ve parola taraması yapın; imza anahtarı hiçbir zaman gitmez.
- Yeni sürüm: exe ve apk `gh release create` ile eklenir, README'deki dosya adları güncellenir.

## Bilinen tuzaklar
- Düzeltme yalnız ses servisine giden parçaya uygulanır (`_iste`, `mp3_baslat`); `kitap.parcalar` ve sayfa değişmez. Kurallar değişince `duzeltme_no` artar, eski sesler kullanılmaz.
- Uyku süresi yalnız ses çalarken işler. Kısılan ses `duraklat` içinde geri açılır (`_ses_geri`).
- Kitap yalnız "Dinle" ile açılınca okumaya başlar; `ac()` tek başına başlatmaz (kullanıcı kuralı).
- `edge-tts` resmî bir servis değildir; Microsoft değiştirirse ses gelmez. Önce `.venv\Scripts\python -m pip install -U edge-tts`, sonra yeniden derleme.
- Cümleler tek tek değil ~600 harflik parçalar halinde gönderilir (tonlama ve hız için); cümle zamanı kelime işaretlerinden bulunur.
- `Cumle.yerler` PDF'in ham karakter sırasıdır (`getSelectionAtIndex` ile aynı); temizlik yaparken bu eşleşmeyi bozmayın.
- PDF satır sonu tiresini `\ufffe` olarak verir.
- `QPdfDocument.close()` dosyayı serbest bırakmaz, nesnenin silinmesi gerekir.
- Taranmış sayfada vurgu `Taranmis.bolgeler`'den, yazılı sayfada `getSelectionAtIndex`'ten gelir.
- Yazı tanıma satırları karışık sırayla, içindekiler numaralarını ayrı satır olarak verebilir; bazı numaraları hiç vermez. Bu yüzden başlıklar metinde de aranır.
- Türkçe harf karşılaştırmasında `_yalin` kullanın (`'İ'.casefold()` iki karakter döner).
- Yan çevrilmiş (90°) taramalar ve el yazısı desteklenmez.
