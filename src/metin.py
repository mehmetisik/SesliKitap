"""PDF'ten okunacak metni çıkarır: temizler, cümlelere ve parçalara ayırır, bölümleri bulur."""
import re
from collections import Counter
from dataclasses import dataclass, field
from difflib import SequenceMatcher

from PySide6.QtCore import QModelIndex
from PySide6.QtPdf import QPdfBookmarkModel, QPdfDocument

import tarama

BITIS = re.compile(r'[.!?…:]["”’\'»)\]]*$')
ICINDEKILER = re.compile(r'^(.*?)\s*(?:\.\s?){4,}\s*(\d{1,4})\s*$')
# Taramada noktalar kaybolur: "Başlık 12"
ICINDEKILER_TARAMA = re.compile(r'^(.*[^\W\d_]{2}.*?)[\s.,:;·•…_!\-]+(\d{1,4})\W*$')
KISALTMA = {'dr', 'mr', 'mrs', 'ms', 'mc', 'st', 'prof', 'doç', 'av', 'sn', 'vb', 'vs', 'bkz', 'yy', 'no',
            'cad', 'sok', 'mah', 'apt', 'op', 'müh', 'alb', 'gen', 'org', 'jr', 'hz', 'çev', 'ör', 's', 'c'}
PARCA_HEDEF, PARCA_EN_AZ, CUMLE_EN_COK = 600, 250, 1200


@dataclass
class Cumle:
    metin: str
    yerler: list            # [(sayfa, başlangıç, uzunluk)] – PDF'teki ham konumu
    paragraf: bool = False  # yeni paragrafla başlıyor

    @property
    def sayfa(self):
        return self.yerler[0][0]


@dataclass
class Parca:
    ilk: int                # ilk cümlenin sırası
    metin: str = ''
    baslar: list = field(default_factory=list)  # her cümlenin metindeki yeri


@dataclass
class Bolum:
    ad: str
    ilk: int                # ilk cümle
    son: int = 0            # son cümleden bir sonrası


@dataclass
class Kitap:
    sayfa_sayisi: int
    cumleler: list
    parcalar: list
    bolumler: list
    bolum_bulundu: bool
    taranmis: dict          # {sayfa: Taranmis} – yazısı resimden okunan sayfalar

    def parca_no(self, cumle):
        a, b = 0, len(self.parcalar) - 1
        while a < b:
            o = (a + b + 1) // 2
            if self.parcalar[o].ilk <= cumle:
                a = o
            else:
                b = o - 1
        return a

    def sayfadaki_ilk(self, sayfa):
        for i, c in enumerate(self.cumleler):
            if c.yerler[-1][0] >= sayfa:
                return i
        return len(self.cumleler) - 1


def telefon_metni(ad, sayfa_sayisi, bolumler, cumleler, zaman=None):
    """Android uygulamasının açtığı metin; biçim android/src/.../Kitap.java ile aynıdır. bolumler: [(ilk cümle, ad)]"""
    def tek(s):
        return re.sub(r'[\t\r\n]+', ' ', s)
    satir = ['SESLIKITAP1', tek(ad), str(sayfa_sayisi), str(len(bolumler))]
    satir += [f'{ilk}\t{tek(b)}' for ilk, b in bolumler]
    satir.append(str(len(cumleler)))
    satir += [f'{"+" if c.paragraf else ""}{c.sayfa}\t{tek(c.metin)}' for c in cumleler]
    if zaman is not None:       # ses kaydında her cümlenin başladığı an (ms)
        satir += ['SES', *map(str, zaman)]
    return '\n'.join(satir) + '\n'


def telefona_yaz(kitap, ad, yol):
    with open(yol, 'w', encoding='utf-8', errors='replace', newline='\n') as f:
        f.write(telefon_metni(ad, kitap.sayfa_sayisi, [(b.ilk, b.ad) for b in kitap.bolumler], kitap.cumleler))


def satirlar(ham):
    """[(başlangıç, metin)] – boş satırlar atılır, baştaki/sondaki boşluk kırpılır."""
    sonuc = []
    for m in re.finditer(r'[^\r\n]+', ham):
        s = m.group()
        kirpik = s.strip()
        if kirpik:
            sonuc.append((m.start() + len(s) - len(s.lstrip()), kirpik))
    return sonuc


def _harfler(s):
    return ''.join(h for h in s if h.isalpha())


def _yalin(s):
    """Karşılaştırma için: yalnız harfler, büyük/küçük ve İ/I/ı farkı olmadan."""
    return _harfler(s).replace('İ', 'i').replace('I', 'i').casefold().replace('ı', 'i')


def _tutarli(ciftler, uygun):
    """En uzun tutarlı diziyi seçer; yanlış okunan tek tük sayılar dışarıda kalır."""
    boy, once = [], []
    for j, b in enumerate(ciftler):
        n, o = max(((boy[i], i) for i in range(j) if uygun(ciftler[i], b)), default=(0, -1))
        boy.append(n + 1)
        once.append(o)
    sonuc, i = [], boy.index(max(boy)) if boy else -1
    while i >= 0:
        sonuc.append(ciftler[i])
        i = once[i]
    return sonuc[::-1]


def _basili_no(s):
    m = re.match(r'^\W*(\d{1,4})\b', s) or re.search(r'(\d{1,4})\W*$', s)
    return int(m.group(1)) if m else None


def basliklari_ayikla(sayfalar):
    """Sayfa üstündeki/altındaki tekrar eden yazıları ve sayfa numaralarını siler.
    Döner: (temiz satırlar, {sayfa: kitapta basılı numara})"""
    sayac = Counter()
    for sat in sayfalar:
        for _, s in {sat[0], sat[-1]} if sat else ():
            h = _harfler(s).casefold()
            if h:
                sayac[h] += 1
    sik = [h for h, n in sayac.items() if n >= 3 and len(h) > 4]
    temiz, numaralar = [], {}
    for no, sat in enumerate(sayfalar):
        sat = list(sat)
        for uc in (0, -1):
            if not sat:
                break
            s = sat[uc][1]
            h = _harfler(s)
            basili = _basili_no(s)
            yalniz_no = not h and basili is not None and len(s) < 12
            buyuk = (len(h) > 4 and sum(x.isupper() for x in h) >= len(h) * .85
                     and basili is not None and len(sat) > 3)
            # Taramadan gelen PDF'lerde başlık her sayfada biraz farklı bozulur.
            if not buyuk and basili is not None and len(h) > 8 and len(s) < 120:
                buyuk = any(abs(len(x) - len(h)) < 8 and SequenceMatcher(None, x, h.casefold()).ratio() > .8
                            for x in sik)
            tekrar = h and sayac[h.casefold()] >= 3 and len(s) < 120
            if yalniz_no or buyuk or tekrar:
                if basili is not None:
                    numaralar.setdefault(no, basili)
                sat.pop(uc)
        temiz.append(sat)
    return temiz, numaralar


def _tarama_icindekiler(sat, basta):
    """Taranmış içindekiler sayfası: [(başlık, numara veya None)]; içindekiler değilse None."""
    eslesen = [ICINDEKILER_TARAMA.match(s) for _, s in sat]
    no = [int(m.group(2)) for m in eslesen if m]
    artan = sum(a <= b for a, b in zip(no, no[1:]))
    # Numaralar sayfa boyunca artıyorsa içindekilerdir; düz yazıda sayıyla biten satırlar artmaz.
    liste = len(no) >= 3 and len(no) >= len(sat) * .3 and artan >= (len(no) - 1) * .75
    baslikli = basta and any(_yalin(s) == 'içindekiler' for _, s in sat)
    if not (liste or baslikli):
        return None
    girdiler, bekleyen = [], ''

    def ekle(ad, n):
        # Tanıma "1." yerine "l." veya "I I." verebilir.
        m = re.match(r'^([lI|\d][lI|\d ]{0,3})\s*\.\W*', ad)
        if m:
            ad = re.sub(r'[lI|]', '1', m.group(1)).replace(' ', '') + '. ' + ad[m.end():]
        ad = re.sub(r'[\s.,:;·•…_]+$', '', ad)
        if len(_harfler(ad)) > 3:
            girdiler.append((ad, n))
    for (_, s), m in zip(sat, eslesen):
        numarali = re.match(r'^[lI|\d][lI|\d ]{0,3}\s*\.', s)
        if bekleyen and (numarali or _yalin(s).endswith('bölüm')):
            ekle(bekleyen, None)
            bekleyen = ''
        if m or re.search(r'[.…]{2,}\W*$', s):
            ekle(f'{bekleyen} {m.group(1) if m else s}'.strip(), int(m.group(2)) if m else None)
            bekleyen = ''
        elif numarali:
            bekleyen = s
        elif bekleyen:
            bekleyen += ' ' + s
    if bekleyen:
        ekle(bekleyen, None)
    return girdiler


def icindekiler_ayikla(sayfalar, taranmis=()):
    """Noktalı "Başlık.....12" satırlarını toplar; içindekiler sayfalarını okumadan çıkarır."""
    girdiler, temiz = [], []
    for no, sat in enumerate(sayfalar):
        eslesen = [ICINDEKILER.match(s) for _, s in sat]
        if no in taranmis:
            liste = _tarama_icindekiler(sat, no < 20)
            if liste is not None:
                girdiler += liste
                temiz.append([])
                continue
        if sum(1 for m in eslesen if m) < 3:
            temiz.append(sat)
            continue
        bekleyen = ''
        for (_, s), m in zip(sat, eslesen):
            if m:
                ad = m.group(1).strip()
                if bekleyen and not re.match(r'^\d+\s*\.', ad):
                    ad = f'{bekleyen} {ad}'
                if ad:
                    girdiler.append((re.sub(r'^(\d+\.)(?=\S)', r'\1 ', ad), int(m.group(2))))
                bekleyen = ''
            elif re.match(r'^\d+\s*\.', s):
                bekleyen = s
            elif bekleyen:
                bekleyen += ' ' + s
        temiz.append([])
    return girdiler, temiz


def cumlelere_ayir(sayfalar):
    harf, yer, paragraflar = [], [], {0}
    onceki, onceki_kisa = None, False
    for no, sat in enumerate(sayfalar):
        if not sat:
            continue
        boylar = sorted(len(s) for _, s in sat)
        genis = boylar[int(len(boylar) * .75)]
        for bas, s in sat:
            if onceki is not None:
                kucuk = s[0].islower()
                if onceki[-1] in '\ufffe\u00ad' or (
                        onceki[-1] in '-‐' and len(onceki) > 1 and onceki[-2].isalpha() and kucuk):
                    harf.pop(), yer.pop()
                else:
                    bitti = bool(BITIS.search(onceki))
                    yeni = not kucuk and ((bitti and (onceki_kisa or s[0] in '-–—•')) or (not bitti and onceki_kisa
                                          and onceki[-1] not in ',;' and (len(s) >= genis * .8 or s[0].isdigit())))
                    harf.append(' '), yer.append(None)
                    if yeni:
                        paragraflar.add(len(harf))
            for i, h in enumerate(s):
                if h in '\ufffe\u00ad' and i < len(s) - 1:
                    continue
                harf.append(' ' if h.isspace() else h)
                yer.append((no, bas + i))
            onceki, onceki_kisa = s, len(s) < genis * .8
    if harf and harf[-1] in '\ufffe\u00ad':
        harf.pop(), yer.pop()
    metin = ''.join(harf)

    kesikler = set(paragraflar)
    for m in re.finditer(r'[.!?…]+["”’\'»)\]]*\s+(?=["“‘\'«(\[\-–—•]*\s*[^\W_])', metin):
        sonraki = re.match(r'\W*(\w)', metin[m.end():m.end() + 8])
        if sonraki and sonraki.group(1).islower():
            continue
        if m.group().strip() == '.':
            kelime = re.search(r'([^\W_]+)$', metin[max(0, m.start() - 20):m.start()])
            k = kelime.group(1) if kelime else ''
            if k.casefold() in KISALTMA or (len(k) == 1 and k.isalpha()) or (k.isdigit() and len(k) < 3):
                continue
        kesikler.add(m.end())
    sirali = sorted(kesikler) + [len(metin)]

    cumleler = []
    for a, b in zip(sirali, sirali[1:]):
        paragraf = a in paragraflar
        while a < b:
            c = b
            if c - a > CUMLE_EN_COK:
                c = metin.rfind(' ', a, a + CUMLE_EN_COK) + 1 or a + CUMLE_EN_COK
                c = c if c > a else a + CUMLE_EN_COK
            duz = re.sub(r'\s+', ' ', metin[a:c]).strip()
            if any(h.isalnum() for h in duz):
                sinir = {}
                for y in yer[a:c]:
                    if y:
                        ilk, _ = sinir.get(y[0], (y[1], 0))
                        sinir[y[0]] = (ilk, y[1])
                cumleler.append(Cumle(duz, [(s, i, j - i + 1) for s, (i, j) in sinir.items()], paragraf))
                paragraf = False
            a = c
    return cumleler


def parcalara_ayir(cumleler, zorunlu=()):
    """Seslendirme için ardışık cümleleri birleştirir (tek tek göndermek tonlamayı bozar)."""
    parcalar, zorunlu = [], set(zorunlu)
    for i, c in enumerate(cumleler):
        p = parcalar[-1] if parcalar else None
        if (p is None or i in zorunlu or len(p.metin) + len(c.metin) > PARCA_HEDEF
                or (c.paragraf and len(p.metin) >= PARCA_EN_AZ)):
            p = Parca(i)
            parcalar.append(p)
        else:
            # Noktasız başlık bir sonraki cümleye yapışmasın.
            p.metin += '\n' if c.paragraf else ' '
        p.baslar.append(len(p.metin))
        p.metin += c.metin
    return parcalar


def _yer_imleri(belge):
    model = QPdfBookmarkModel()
    model.setDocument(belge)

    def oku(ust):
        for i in range(model.rowCount(ust)):
            ix = model.index(i, 0, ust)
            yield (str(model.data(ix, int(QPdfBookmarkModel.Role.Title)) or '').strip(),
                   model.data(ix, int(QPdfBookmarkModel.Role.Page)), ix)
    kok = list(oku(QModelIndex()))
    if len(kok) == 1:
        kok = list(oku(kok[0][2])) or kok
    return [(ad, s) for ad, s, _ in kok if ad and s is not None and s >= 0]


def _basilidan_sayfa(hedef, numaralar, toplam):
    """Kitapta basılı numarayı PDF sayfasına çevirir (kapak, eksik sayfa olabilir)."""
    onceki = None
    for sayfa in sorted(numaralar):
        n = numaralar[sayfa]
        if n == hedef:
            return sayfa
        if n > hedef:
            tahmin = sayfa - (n - hedef)
            return max(tahmin, 0 if onceki is None else onceki + 1)
        onceki = sayfa
    if onceki is None:
        return max(0, min(hedef - 1, toplam - 1))
    return min(onceki + hedef - numaralar[onceki], toplam - 1)


def bolumleri_bul(belge, girdiler, cumleler, toplam, taranmis):
    # Yer imleri çoğu kitapta eksik; hangisi daha ayrıntılıysa o kullanılır.
    adaylar = _yer_imleri(belge)
    if len(girdiler) > len(adaylar):
        adaylar = girdiler
    sayfada = {}
    for i, c in enumerate(cumleler):
        sayfada.setdefault(c.sayfa, []).append(i)

    def ara(ad, sayfalar):
        aranan = _yalin(ad)[:14]
        if len(aranan) < 5:
            return None
        for s in sayfalar:
            for i in sayfada.get(s, ()):
                bas = _yalin(cumleler[i].metin[:40])[:len(aranan)]
                if bas == aranan or (taranmis and SequenceMatcher(None, bas, aranan).ratio() > .85):
                    return i
        return None
    baslar = {}
    for n, (ad, sayfa) in enumerate(adaylar):
        if sayfa is None:   # numarası okunamadı: komşu bölümlerin arasında başlığı ara
            once = max((s for _, s in adaylar[:n] if s is not None), default=0)
            sonra = min((s for _, s in adaylar[n + 1:] if s is not None), default=toplam - 1)
            yer = ara(ad, range(once, sonra + 1))
        else:
            yakin = (0, 1, -1, 2, -2, 3, -3) if taranmis else (0, 1, -1)
            yer = ara(ad, [sayfa + x for x in yakin])
            if yer is None:
                yer = next((sayfada[s][0] for s in range(sayfa, toplam) if s in sayfada), None)
        if yer is not None:
            baslar.setdefault(yer, ad)
    return [Bolum(baslar[i], i) for i in sorted(baslar)]


def _taranmislari_oku(belge, ham, depo_yolu, ilerleme, iptal):
    """Yazısı olmayan sayfaları resimden okur: {sayfa: Taranmis}; iptal edilirse None."""
    # "CamScanner" gibi tek satırlık damgalar sayfayı yazılı saydırmasın.
    eksik = [i for i, s in enumerate(ham) if len(_harfler(s)) < 60]
    if not eksik:
        return {}
    depo, motor, sonuc = tarama.Depo(depo_yolu), None, {}
    try:
        for n, i in enumerate(eksik):
            if iptal and iptal():
                return None
            if i not in depo.sayfalar:
                if motor is None:
                    try:
                        motor = tarama._motor()
                    except tarama.DilYok:
                        if len(eksik) > len(ham) / 2:
                            raise
                        return {}   # kitabın çoğu zaten yazı; birkaç resimli sayfa atlanır
                depo.ekle(i, tarama.sayfa_tani(motor, belge, i))
                if ilerleme:
                    ilerleme(n + 1, len(eksik), True)
            if len(_harfler(depo.sayfalar[i].metin)) > len(_harfler(ham[i])):
                sonuc[i] = depo.sayfalar[i]
    finally:
        depo.yaz()
    return sonuc


def kitap_oku(yol, ilerleme=None, iptal=None, depo_yolu=None):
    """ilerleme(sayfa, toplam, taranmış mı)"""
    belge = QPdfDocument()
    hata = belge.load(yol)
    if hata == QPdfDocument.Error.IncorrectPassword:
        raise ValueError('Bu PDF şifreli, açılamıyor.')
    if hata != QPdfDocument.Error.None_:
        raise ValueError('Bu PDF açılamadı. Dosya bozuk olabilir.')
    toplam = belge.pageCount()
    ham = []
    for i in range(toplam):
        if iptal and iptal():
            return None
        ham.append(belge.getAllText(i).text())
        if ilerleme:
            ilerleme(i + 1, toplam, False)
    taranmis = _taranmislari_oku(belge, ham, depo_yolu, ilerleme, iptal)
    if taranmis is None:
        return None

    # Yan yana taranmış iki kitap sayfası ayrı yaprak sayılır; başlık ve numaralar yaprak başınadır.
    yapraklar, sahip = [], []
    for i in range(toplam):
        t = taranmis.get(i)
        sat = satirlar(t.metin if t else ham[i])
        sag = t.sag if t else None
        for y in ([sat] if sag is None else [[x for x in sat if x[0] < sag], [x for x in sat if x[0] >= sag]]):
            yapraklar.append(y)
            sahip.append(i)
    temiz, numaralar = basliklari_ayikla(yapraklar)
    girdiler, temiz = icindekiler_ayikla(temiz, {n for n, i in enumerate(sahip) if i in taranmis})
    if taranmis:
        numaralar = dict(_tutarli(sorted(numaralar.items()), lambda a, b: b[1] > a[1] and abs(
            (b[1] - a[1]) - (b[0] - a[0])) <= 2 + (b[0] - a[0]) * .2))
        saglam = {i for i, _ in _tutarli([(i, n) for i, (_, n) in enumerate(girdiler) if n is not None],
                                         lambda a, b: b[1] >= a[1])}
        girdiler = [(ad, n if i in saglam else None) for i, (ad, n) in enumerate(girdiler)]
    girdiler = [(ad, None if n is None else sahip[_basilidan_sayfa(n, numaralar, len(sahip))])
                for ad, n in girdiler]
    sayfalar = [[] for _ in range(toplam)]
    for i, y in zip(sahip, temiz):
        sayfalar[i] += y
    cumleler = cumlelere_ayir(sayfalar)
    if sum(len(c.metin) for c in cumleler) < 20 * max(1, min(toplam, 10)):
        raise ValueError('Bu PDF\'te okunacak yazı bulunamadı.')
    bolumler = bolumleri_bul(belge, girdiler, cumleler, toplam, taranmis)
    bulundu = len(bolumler) >= 2
    if bulundu:
        if bolumler[0].ilk > 0:
            bolumler.insert(0, Bolum('Giriş', 0))
    else:
        bolumler, onceki = [], None
        for i, c in enumerate(cumleler):
            grup = c.sayfa // 20
            if grup != onceki:
                bolumler.append(Bolum(f'Sayfa {grup * 20 + 1}–{min(toplam, grup * 20 + 20)}', i))
                onceki = grup
    for b, s in zip(bolumler, bolumler[1:] + [None]):
        b.son = s.ilk if s else len(cumleler)
    return Kitap(toplam, cumleler, parcalara_ayir(cumleler, [b.ilk for b in bolumler]), bolumler, bulundu,
                 taranmis)
