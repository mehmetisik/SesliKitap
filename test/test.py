"""python test/test.py [metin|arayuz|tarama|yeni|sesli|ses]  – 'ses' internete bağlanır, yalnız uydurma metin gönderir."""
import os, sys, tempfile, time, wave
os.environ.setdefault('QT_QPA_PLATFORM', 'offscreen')
os.environ.setdefault('QT_QPA_FONTDIR', 'C:/Windows/Fonts')
T = tempfile.mkdtemp(prefix='seslikitap-test-')
os.environ['SESLIKITAP_VERI'] = T
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src'))
sys.stdout.reconfigure(encoding='utf-8')
from PySide6.QtCore import QMarginsF, QPoint, Qt
from PySide6.QtGui import QFont, QPageSize, QPainter, QPdfWriter
from PySide6.QtTest import QTest
from PySide6.QtWidgets import QApplication
import shiboken6
import metin, ses, uygulama
app = QApplication([]); app.setStyle('Fusion'); app.setStyleSheet(uygulama.TEMA)

def pdf(ad, sayfalar):
    yol = os.path.join(T, ad); w = QPdfWriter(yol); w.setPageSize(QPageSize(QPageSize.A5)); w.setResolution(100)
    w.setPageMargins(QMarginsF(10, 10, 10, 10)); r = QPainter(w); r.setFont(QFont('Segoe UI', 10))
    for i, s in enumerate(sayfalar):
        if i: w.newPage()
        for j, x in enumerate(s): r.drawText(10, 30 + j * 24, x)
    r.end(); return yol

def ornek():
    s = [['İçindekiler', '1. Deniz Yolculuğu.............2', '2. Dağ Evi................4', '3. Dönüş...........5']]
    s.append(['1. Deniz Yolculuğu', 'Dr. Aylin sabah erkenden limana indi ve denizin üzerin-',
              'deki sisin dağılmasını bekledi. Saat 7.30 olmuştu. "Gidelim', 'mi?" diye sordu kaptan. Yolculuk'])
    s.append(['3 KISA ÖYKÜLER KİTABI', 'akşama kadar sürdü. Herkes çok yorulmuştu ama mutluydu.', 'Gece oldu.',
              '- Yarın görüşürüz, dedi kaptan. Sonra ışıkları söndürdü ve gitti.'])
    s.append(['2. Dağ Evi', 'Dağın eteğindeki evde yıllardır kimse yaşamıyordu artık.', 'Kapı gıcırdayarak açıldı.'])
    s.append(['5 KISA ÖYKÜLER KİTABI', '3. Dönüş', 'Ertesi gün hep birlikte şehre geri döndüler ve ayrıldılar.', 'Son.'])
    return pdf('ornek.pdf', s)

def tara(kaynak, ad, yan_yana=False, egim=.4):
    """PDF'i taranmış gibi resme çevirir: hafif eğik, gri zemin, benekli."""
    import random
    from PySide6.QtCore import QSize, QSizeF
    from PySide6.QtGui import QColor, QImage
    from PySide6.QtPdf import QPdfDocument
    random.seed(1); b = QPdfDocument(); b.load(kaynak); n = b.pageCount(); res = []
    for i in range(n):
        m = b.pagePointSize(i); r = b.render(i, QSize(1240, round(1240 * m.height() / m.width())))
        im = QImage(r.size(), QImage.Format_RGB32); im.fill(QColor('#ece8df')); p = QPainter(im)
        p.setRenderHint(QPainter.SmoothPixmapTransform); p.rotate(egim); p.drawImage(0, 0, r)
        for _ in range(400): p.fillRect(random.randrange(im.width()), random.randrange(im.height()), 2, 2, QColor('#555'))
        p.end(); res.append(im)
    if yan_yana:
        cift = []
        for i in range(0, n, 2):
            im = QImage(res[i].width() * 2, res[i].height(), QImage.Format_RGB32); im.fill(QColor('#ece8df')); p = QPainter(im)
            for j, x in enumerate(res[i:i + 2]): p.drawImage(j * res[i].width(), 0, x)
            p.end(); cift.append(im)
        res = cift
    yol = os.path.join(T, ad); w = QPdfWriter(yol); w.setResolution(200)
    w.setPageSize(QPageSize(QSizeF(res[0].width() / 200, res[0].height() / 200), QPageSize.Inch))
    w.setPageMargins(QMarginsF(0, 0, 0, 0)); p = QPainter(w)
    for i, im in enumerate(res):
        if i: w.newPage()
        p.drawImage(0, 0, im)
    p.end(); return yol

def test_tarama():
    import tarama
    asil = [c.metin for c in metin.kitap_oku(ornek()).cumleler]
    for ad, cift in (('tek.pdf', False), ('cift.pdf', True)):
        yol, depo, adim = tara(ornek(), ad, cift), os.path.join(T, ad + '.json'), []
        k = metin.kitap_oku(yol, lambda *a: adim.append(a), None, depo)
        print(ad, *[c.metin for c in k.cumleler], sep='\n  '); print([(b.ad, b.ilk) for b in k.bolumler])
        a, b = ' '.join(asil).split(), ' '.join(c.metin for c in k.cumleler).split()
        import difflib
        oran = difflib.SequenceMatcher(None, a, b, False).ratio(); print('benzerlik', oran)
        assert oran > .85 and any(x[2] for x in adim)
        for c in k.cumleler: assert all(k.taranmis[s].bolgeler(i, u) for s, i, u in c.yerler)
        # ikinci açılış saklanan yazıyı kullanır
        assert [b.ad for b in k.bolumler] == ['1. Deniz Yolculuğu', '2. Dağ Evi', '3. Dönüş']
        m, tarama._motor = tarama._motor, None
        assert [c.metin for c in metin.kitap_oku(yol, None, None, depo).cumleler] == [c.metin for c in k.cumleler]
        tarama._motor = m
    # telefona aktarma: ad ve satırlar tek satır kalır, taranmış kitap da yazılır
    from PySide6.QtWidgets import QFileDialog, QMessageBox
    w = uygulama.Pencere(); w.ac(yol); bekle(lambda: w.kitap); cik = os.path.join(T, 'aktarilan')
    eski = QFileDialog.getSaveFileName, QMessageBox.information; soz = []
    QFileDialog.getSaveFileName = lambda *a: (cik, ''); QMessageBox.information = lambda *a: soz.append(a[2])
    w.telefona_yazi(); QFileDialog.getSaveFileName = lambda *a: ('', ''); w.telefona_yazi()
    QFileDialog.getSaveFileName, QMessageBox.information = eski; w.grab().save(os.path.join(T, 'telefon.png')); w.close()
    s = open(cik + '.skitap', encoding='utf-8', newline='').read().split('\n')
    assert s[:4] == ['SESLIKITAP1', 'cift', '3', '3'] and s[7] == str(len(k.cumleler)) and len(s) == 9 + len(k.cumleler) and len(soz) == 1
    assert s[8].endswith('1. Deniz Yolculuğu')
    os.remove(w._tarama_dosyasi(uygulama.kitap_kimligi(yol)))   # aşağıda şerit yeniden görünsün
    # yarıda kesilince tanınan sayfalar kalır; bozuk depo sorun çıkarmaz
    d2, say = os.path.join(T, 'yarim.json'), [0]
    def ilerle(i, n, t): say[0] += t
    assert metin.kitap_oku(yol, ilerle, lambda: say[0] >= 1, d2) is None and len(tarama.Depo(d2).sayfalar) == 1
    open(d2, 'w').write('{"surum":1}'); assert tarama.Depo(d2).sayfalar == {}
    # arayüz: şerit, okuma, boyama
    kayit, eski = [], ses.seslendir; ses.seslendir = sahte_ses(kayit, [False])
    w = uygulama.Pencere(); w.cikis.setVolume(0); w.show(); gor = []
    w.okunuyor.connect(lambda *a: gor.append(w.tarama_serit.isVisible())); w.ac(yol); bekle(lambda: w.kitap)
    assert any(gor) and not w.tarama_serit.isVisible()
    w.git(5); bekle(lambda: w.yuklu); app.processEvents(); w.grab().save(os.path.join(T, 'tarama.png')); w.close(); ses.seslendir = eski

def bekle(kosul, sn=20):
    t = time.time()
    while not kosul():
        assert time.time() - t < sn, 'zaman aşımı'
        app.processEvents(); time.sleep(.01)

def test_metin():
    k = metin.kitap_oku(ornek()); c = [x.metin for x in k.cumleler]
    print(*c, sep='\n'); print([(b.ad, b.ilk, b.son) for b in k.bolumler])
    assert 'Dr. Aylin sabah erkenden limana indi ve denizin üzerindeki sisin dağılmasını bekledi.' in c
    assert 'Yolculuk akşama kadar sürdü.' in c and 'Saat 7.30 olmuştu.' in c
    assert not any('KISA ÖYKÜLER' in x or '....' in x for x in c)
    assert [b.ad for b in k.bolumler] == ['1. Deniz Yolculuğu', '2. Dağ Evi', '3. Dönüş']
    assert [c[b.ilk] for b in k.bolumler] == ['1. Deniz Yolculuğu', '2. Dağ Evi', '3. Dönüş']
    for x in ('Tek kelime ' * 400, 'a' * 3000):
        assert ''.join(y.metin for y in metin.cumlelere_ayir([[(0, x.strip())]])).replace(' ', '') == x.replace(' ', '')
    for ad, s in (('bos.pdf', [[]]),):
        try: metin.kitap_oku(pdf(ad, s)); assert 0
        except ValueError as h: assert 'bulunamadı' in str(h)
    open(os.path.join(T, 'bozuk.pdf'), 'w').write('x')
    try: metin.kitap_oku(os.path.join(T, 'bozuk.pdf')); assert 0
    except ValueError: pass
    assert ses.cumle_zamanlari('Bir iki. Üç dört.', [0, 9], [(100, 'Bir'), (300, 'iki'), (900, 'Üç'), (1200, 'dört')]) == [0, 900]

def sahte_ses(kayit, hata):
    import io
    def f(m, s, h=0, iptal=None, deneme=3):
        kayit.append((m, s, h))
        if hata[0]: raise OSError('yok')
        b = io.BytesIO(); w = wave.open(b, 'wb'); w.setnchannels(1); w.setsampwidth(2); w.setframerate(8000)
        n = len(m.split()); w.writeframes(b'\0\0' * (800 * n)); w.close()
        return b.getvalue(), [(i * 100, k) for i, k in enumerate(m.split())]
    return f

def test_arayuz():
    kayit, hata, asil = [], [False], ses.seslendir
    ses.seslendir = sahte_ses(kayit, hata)
    yol = ornek(); w = uygulama.Pencere(); w.cikis.setVolume(0); w.show(); w.ac(yol); bekle(lambda: w.kitap)
    son = len(w.kitap.cumleler) - 1
    app.processEvents(); w.grab().save(os.path.join(T, 'ana.png'))
    # baştan sona okur, geri sıçramaz, sonunda durur
    gorulen = []; w.oku_durdur()
    def bitti(): gorulen.append(w.cumle); return not w.caliyor
    bekle(bitti, 60)
    assert max(gorulen) == son and w.cumle == 0, (max(gorulen), son, w.cumle)
    assert {x[0] for x in kayit} == {p.metin for p in w.kitap.parcalar}
    # cümleye tıklama
    hedef = 4; w._goster(True); w._sayfayi_ciz(w.kitap.cumleler[hedef].sayfa)
    m = w.sayfa._cokgenler(hedef)[0].center() * w.sayfa._olcek()
    QTest.mouseClick(w.sayfa, Qt.LeftButton, pos=m.toPoint()); assert w.cumle == hedef and w.caliyor
    bekle(lambda: w.yuklu); w.grab().save(os.path.join(T, 'okuyor.png'))
    # duraklat, hız değiştir, sürdür: yeni hızla sesi yeniden ister
    w.oku_durdur(); yer = w.cumle; assert not w.caliyor
    w.hiz.setValue(3); QTest.qWait(700); assert not w.caliyor
    w.oku_durdur(); bekle(lambda: w.yuklu); assert w.yuklu[3] == 30 and w.cumle >= yer
    # internet yok
    w.duraklat(); w._ses_sifirla(); hata[0] = True; w.oku_durdur(); bekle(lambda: not w.caliyor)
    assert 'İnternet' in w.durum.text(); hata[0] = False
    # kaldığı yer, dosyanın adı değişse de
    w.git(6); w.duraklat(); w.close(); shiboken6.delete(w.belge); yeni = yol[:-4] + '2.pdf'; os.rename(yol, yeni)
    w2 = uygulama.Pencere(); w2.cikis.setVolume(0); w2.show(); w2.ac(yeni); bekle(lambda: w2.kitap)
    assert w2.cumle >= 6 and w2.hiz.value() == 3
    # MP3: yazar, ikinci seferde atlar, hata olunca yarım dosya bırakmaz
    kl = os.path.join(T, 'mp3'); d = uygulama.Mp3Penceresi(w2, w2.kitap, kl, 0); d.show(); app.processEvents()
    d.grab().save(os.path.join(T, 'mp3.png')); assert d.secilen() == [0, 1, 2]; d.close()
    w2.mp3_baslat([0, 1], kl); bekle(lambda: w2.mp3_iptal is None)
    assert sorted(os.listdir(kl)) == ['01 - Deniz Yolculuğu.mp3', '02 - Dağ Evi.mp3'], os.listdir(kl)
    hata[0] = True; w2.mp3_baslat([0, 1, 2], kl); bekle(lambda: w2.mp3_iptal is None)
    print(w2.serit_yazi.text()); assert len(os.listdir(kl)) == 2 and 'yarım' in w2.serit_yazi.text()
    app.processEvents(); w2.grab().save(os.path.join(T, 'serit.png'))
    # bozuk PDF açık kitabı bozmaz
    open(os.path.join(T, 'b.pdf'), 'w').write('x'); w2.ac(os.path.join(T, 'b.pdf'))
    bekle(lambda: 'açılamadı' in w2.durum.text()); hata[0] = False
    w2.oku_durdur(); bekle(lambda: w2.yuklu); w2.close(); ses.seslendir = asil

def test_yeni():
    from duzelt import Duzeltici, DuzeltPenceresi
    from kitaplik import KitaplikPenceresi, durum_yaz
    from PySide6.QtWidgets import QFrame, QMessageBox
    K = lambda y, d, e=False, k=None: {'yanlis': y, 'dogru': d, 'ekli': e, 'kitap': k}
    z = Duzeltici([K('Carnegie', 'karnegi'), K('tanışma', 'tartışma', True), K('New York', 'nüyork'), K('new', 'niv'),
                   K('ışık', 'x'), K('İNEK', 'inek'), K('C++', 'si artı')])
    for a, b in (("Carnegie'nin", "Karnegi'nin"), ('Carnegies', 'Carnegies'), ('Tanışmalarda', 'Tartışmalarda'),
                 ('new york new', 'nüyork niv'), ('IŞIK işik', 'X işik'), ('inek İnek', 'inek İnek'), ('C++ dili', 'Si artı dili')):
        assert z.metin(a) == b, (a, z.metin(a))
    assert Duzeltici([]).metin('a') == 'a' and Duzeltici([K('a', 'b'), K('b', 'c')]).metin('a b') == 'b c'
    p = metin.Parca(0, 'Carnegie geldi. New York uzak.\nSon.', [0, 16, 31]); y = z.parca(p)
    assert [y.metin[i:i + 3] for i in y.baslar] == ['Kar', 'Nüy', 'Son'] and p.metin.startswith('Carnegie')

    kayit, eski = [], ses.seslendir; ses.seslendir = sahte_ses(kayit, [False]); yol = ornek()
    # 1.1'den kalan kayıt: yolu ve yüzdesi yok, yeri korunmalı
    kim = uygulama.kitap_kimligi(yol)
    uygulama.ayar_yaz({'kitaplar': {kim: {'ad': 'ornek.pdf', 'cumle': 4}, 'yok': {'ad': 'Eski.pdf', 'cumle': 1}}, 'son': yol})
    w = uygulama.Pencere(); w.cikis.setVolume(0); w.show(); w.ac(yol); bekle(lambda: w.kitap); assert w.cumle == 4 and not w.caliyor
    # sağ tık kelimeyi getirir (yazılı ve taranmış sayfada)
    gelen = []; w.sayfa.kelime_secildi.disconnect(); w.sayfa.kelime_secildi.connect(gelen.append)
    def sag_tik(p, aranan):
        i = next(i for i, c in enumerate(p.kitap.cumleler) if aranan in c.metin); p._sayfayi_ciz(p.kitap.cumleler[i].sayfa)
        t = p.kitap.taranmis.get(p.sayfa.no); ham = t.metin if t else p.belge.getAllText(p.sayfa.no).text(); b = ham.index(aranan)
        k = t.bolgeler(b, len(aranan))[0] if t else p.belge.getSelectionAtIndex(p.sayfa.no, b, len(aranan)).bounds()[0].boundingRect()
        QTest.mouseClick(p.sayfa, Qt.RightButton, pos=(k.center() * p.sayfa._olcek()).toPoint())
    sag_tik(w, 'kaptan'); assert gelen == ['kaptan'] and not w.caliyor, gelen
    # düzeltme sese gider, sayfadaki yazı değişmez
    w.git(4); bekle(lambda: w.yuklu); n = len(kayit); w.duraklat()
    w.ayar['duzeltmeler'] = [K('kaptan', 'KAPTAN', True, kim), K('gece', 'gündüz', False, 'baska')]; w._duzeltmeleri_kur()
    w.git(3); bekle(lambda: w.yuklu); bekle(lambda: len(kayit) > n)
    assert 'KAPTAN' in kayit[n][0] and 'Gece' in ' '.join(x[0] for x in kayit[n:]) and 'kaptan' in w.kitap.cumleler[3].metin
    # pencere: ekle, aynısını değiştir, sil; başka kitabın kuralı görünmez ama korunur
    d = DuzeltPenceresi(w, w.ayar['duzeltmeler'], kim, False, 'x', 'liman'); d.show(); assert d.liste.count() == 1
    d.dogru.setText('Liiman'); d.ekle(); d.yanlis.setText('Kaptan'); d.dogru.setText('q'); d.ekle(); app.processEvents()
    d.grab().save(os.path.join(T, 'duzelt.png')); assert d.liste.count() == 2 and len(d.kurallar) == 3
    d.liste.setCurrentRow(0); d.sil(); assert [k['yanlis'] for k in d.kurallar] == ['gece', 'Kaptan']; d.done(0)
    # uyku: süre dolunca kısılır, durur, ses düzeyi geri gelir
    w.duraklat(); w.cikis.setVolume(.01); w.git(0); bekle(lambda: w.yuklu)
    w.uyku_sec.setCurrentIndex(1); assert w.uyku_kalan == 900 and w.uyku_sayac.isActive() and 'uyku: 15 dk' in w.durum.text()
    w.grab().save(os.path.join(T, 'uyku.png'))
    w.uyku_kalan = 4; bekle(lambda: w.cikis.volume() < .005); w.oku_durdur(); assert not w.uyku_sayac.isActive() and w.cikis.volume() > .009
    w.oku_durdur(); bekle(lambda: not w.caliyor)
    assert 'Uyku' in w.durum.text() and w.uyku_sec.currentData() == 0 and w.cikis.volume() > .009
    # uyku: bölüm bitince, sonraki bölümün başında durur
    w.cikis.setVolume(0); w.git(w.kitap.bolumler[1].ilk); w.uyku_sec.setCurrentIndex(len(uygulama.UYKU) - 1)
    bekle(lambda: not w.caliyor); assert w.cumle == w.kitap.bolumler[2].ilk and w.uyku_sec.currentData() == 0
    QTest.qWait(500); assert not w.caliyor
    # kitaplık
    v = uygulama.ayar_oku()['kitaplar'][kim]; assert v['yol'] == os.path.normpath(yol) and 50 < v['yuzde'] < 100 and not v['bitti']
    w.git(len(w.kitap.cumleler) - 1); bekle(lambda: not w.caliyor); assert uygulama.ayar_oku()['kitaplar'][kim]['bitti']
    t = tara(yol, 'tek.pdf'); w.ac(t); bekle(lambda: w.kimlik != kim and w.durum.text().startswith('Oku')); tk = w.kimlik
    sag_tik(w, 'sabah'); assert gelen[-1] == 'sabah', gelen
    b = KitaplikPenceresi(w, w.ayar['kitaplar'], tk); b.show(); app.processEvents(); b.grab().save(os.path.join(T, 'kitaplik.png'))
    assert list(b.satirlar)[-1] == 'yok' and not b.satirlar[tk][1].isEnabled() and 'Bitti' in durum_yaz(w.ayar['kitaplar'][kim])
    soru, QMessageBox.question = QMessageBox.question, lambda *a: QMessageBox.Yes
    b.satirlar['yok'][1].click(); QMessageBox.question = soru; assert 'yok' not in w.ayar['kitaplar'] and b.cikarilan == ['yok']
    b.satirlar[kim][0].click(); assert b.secilen == kim
    w.kitaptan_oku(kim); bekle(lambda: w.kimlik == kim and w.yuklu); assert w.caliyor and not w.bitti
    w.ac(t); bekle(lambda: w.kimlik == tk); QTest.qWait(200); assert not w.caliyor   # PDF aç kendiliğinden okumaz
    w.close(); ses.seslendir = eski

def sahte_mp3(kayit, hata):
    """Servisin biçiminde sessiz ses: kelime başına 240 ms, sabit 144 baytlık çerçeveler."""
    def f(m, s, h=0, iptal=None, deneme=3):
        if iptal and iptal(): raise ses.Iptal
        if hata[0] and len(kayit) >= hata[0]: raise OSError('yok')
        kayit.append((m, s, h)); k = m.split()
        return (ses_cerceve * 10) * len(k), [(i * 240, x) for i, x in enumerate(k)]
    ses_cerceve = b'\xff\xf3\x64' + b'\0' * 141
    return f

def sesli_oku(yol):
    b = open(yol, 'rb').read(); s1, s2, kalan = b.split(b'\n', 2); a, c = map(int, s2.split())
    assert s1 == b'SESLIKITAP2' and len(kalan) == a + c
    s = kalan[:a].decode().split('\n'); n = int(s[3]); m = int(s[4 + n]); i = 5 + n
    assert s[i + m] == 'SES' and s[-1] == '' and len(s) == i + 2 * m + 2
    return s[1], [x.split('\t') for x in s[4:4 + n]], [x.split('\t')[1] for x in s[i:i + m]], [int(x) for x in s[i + m + 1:-1]], kalan[a:]

def test_sesli():
    from PySide6.QtWidgets import QFileDialog, QMessageBox
    kayit, hata, eski, kaydet = [], [0], ses.seslendir, QFileDialog.getSaveFileName; ses.seslendir = sahte_mp3(kayit, hata)
    w = uygulama.Pencere(); w.show(); w.ac(ornek()); bekle(lambda: w.kitap); cik = [os.path.join(T, 'kitap')]
    QFileDialog.getSaveFileName = lambda *a: (cik[0], '')
    c = [x.metin for x in w.kitap.cumleler]; kok = w._birikim(w.kimlik); son = lambda: w.mp3_iptal is None
    d = uygulama.SesliPenceresi(w, w.kitap, 'Emel'); d.show(); app.processEvents(); d.grab().save(os.path.join(T, 'sesli.png'))
    d.deneme.setChecked(True); assert 'Deneme' in d.ozet.text() and d.secilen() == [0, 1, 2]; d.close()
    # internet yarıda kopar: dosya oluşmaz, alınan ses saklanır; sonraki sefer yalnız eksikler istenir
    hata[0] = 1; w.telefona_sesli([0, 1, 2], False); assert not w.telefon_dugme.isEnabled() and w.serit.isVisible(); bekle(son)
    assert 'yarım' in w.serit_yazi.text() and not os.path.exists(cik[0] + '.skitap') and os.path.getsize(kok + '.mp3') > 0
    open(kok + '.mp3', 'ab').write(b'xx'); open(kok + '.txt', 'a').write('["yar')        # yazarken kapanmış gibi
    hata[0] = 0; w.telefona_sesli([0, 1, 2], False); bekle(son); assert 'Hazır' in w.serit_yazi.text(), w.serit_yazi.text()
    assert len(kayit) == len(w.kitap.parcalar) and {x[2] for x in kayit} == {0} and not os.path.exists(kok + '.mp3')
    ad, bol, cum, zam, sesi = sesli_oku(cik[0] + '.skitap')
    assert ad == w.baslik.text() and cum == c and [int(x[0]) for x in bol] == [b.ilk for b in w.kitap.bolumler]
    assert zam == sorted(zam) and zam[0] == 0 and zam[-1] < len(sesi) / 6 and all(sesi[i] == 255 for i in range(0, len(sesi), 144))
    # her cümlenin zamanı, ondan önceki kelimelerin süresidir (120 ms pay ile)
    for i in range(len(c)):
        beklenen = 240 * sum(len(x.split()) for x in c[:i]); assert beklenen - 120 <= zam[i] <= beklenen, (i, zam[i], beklenen)
    # tek bölüm ve deneme
    cik[0] = os.path.join(T, 'bir.skitap'); w.telefona_sesli([1], False); bekle(son); ad, bol, cum, zam, sesi = sesli_oku(cik[0])
    b = w.kitap.bolumler[1]; assert cum == c[b.ilk:b.son] and bol == [['0', b.ad]] and zam[0] == 0 and os.path.exists(kok + '.mp3')
    n = len(kayit); w.telefona_sesli([1], True); bekle(son); assert len(kayit) == n
    import sesli
    P = metin.Parca; assert len(sesli.kisalt([P(i, 'a' * 1000) for i in range(9)])) == 3
    # servis ses biçimini değiştirirse kayık dosya yerine hata; durdurma
    ses.seslendir = lambda *a, **k: (b'\xff\xfb\x90' + b'\0' * 141, [(0, 'x')]); w.telefona_sesli([0], False); bekle(son)
    assert 'biçimi' in w.serit_yazi.text(), w.serit_yazi.text()
    def yavas(m, s, h=0, iptal=None, deneme=3):
        while not iptal(): time.sleep(.01)
        raise ses.Iptal
    ses.seslendir = yavas; w.telefona_sesli([2], False); app.processEvents(); w._serit_kapat(); bekle(son); assert 'durduruldu' in w.serit_yazi.text()
    app.processEvents(); w.grab().save(os.path.join(T, 'sesli2.png')); w.close(); QFileDialog.getSaveFileName = kaydet; ses.seslendir = eski

def test_ses():
    k = metin.kitap_oku(ornek()); p = k.parcalar[0]; t = time.time()
    mp3, kel = ses.seslendir(p.metin, 'tr-TR-AhmetNeural', 20); print('süre', time.time() - t, len(p.metin), len(mp3))
    z = ses.cumle_zamanlari(p.metin, p.baslar, kel); print(z); assert len(set(z)) == len(z)
    yol = os.path.join(T, 'Öykü.mp3')
    ses.mp3_yaz(yol, k.parcalar, 'Öykü', 'Kitap', 1, 'tr-TR-EmelNeural', 0, lambda: False, lambda n: None)
    from PySide6.QtCore import QUrl
    from PySide6.QtMultimedia import QMediaPlayer, QMediaMetaData
    o = QMediaPlayer(); o.setSource(QUrl.fromLocalFile(yol)); bekle(lambda: o.mediaStatus() == QMediaPlayer.LoadedMedia)
    print('mp3 ms', o.duration(), o.metaData().stringValue(QMediaMetaData.Title)); assert o.duration() > 15000
    # telefon için sesli dosya: gerçek servisin biçimi uyuyor mu
    import sesli
    b = sesli.Birikim(os.path.join(T, 'sesli', 'x')); sesli.hazirla(k.parcalar, 'tr-TR-EmelNeural', b, lambda: False, lambda n: None)
    sk = os.path.join(T, 'emel.skitap'); sesli.yaz(sk, k, 'Örnek', k.parcalar, 'tr-TR-EmelNeural', b)
    _, _, cum, zam, sesi = sesli_oku(sk); print(list(zip(zam, cum))); ham = os.path.join(T, 'emel.mp3'); open(ham, 'wb').write(sesi)
    o.setSource(QUrl.fromLocalFile(ham)); bekle(lambda: o.mediaStatus() == QMediaPlayer.LoadedMedia); print('sesli ms', o.duration(), len(sesi) / 6)
    assert abs(o.duration() - len(sesi) / 6) < 100 and len(set(zam)) == len(zam)
    # gerçek sesle uçtan uca
    w = uygulama.Pencere(); w.cikis.setVolume(0); w.show(); w.ac(ornek()); bekle(lambda: w.kitap)
    t = time.time(); w.oku_durdur(); bekle(lambda: w.yuklu, 30); print('ilk ses sn', time.time() - t)
    bekle(lambda: w.cumle >= 3, 40); w.close()

ad = sys.argv[1] if len(sys.argv) > 1 else None
for n, f in (('metin', test_metin), ('arayuz', test_arayuz), ('tarama', test_tarama), ('yeni', test_yeni), ('sesli', test_sesli), ('ses', test_ses)):
    if ad in (None, n): f(); print('TAMAM', n)
print(T); sys.stdout.flush(); os._exit(0)
