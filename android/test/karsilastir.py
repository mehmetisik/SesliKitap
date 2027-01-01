"""Android'in metin çözücüsünü bilgisayardakiyle karşılaştırır (internetsiz).
..\\.venv\\Scripts\\python test\\karsilastir.py kitap.pdf [...]"""
import os, subprocess, sys, tempfile
K = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(K, '..', 'src')); sys.stdout.reconfigure(encoding='utf-8')
from PySide6.QtCore import QCoreApplication
from PySide6.QtPdf import QPdfDocument
app = QCoreApplication([])
import metin
metin._taranmislari_oku = lambda *a: {}     # telefonda resimden okuma yok
T = tempfile.mkdtemp(prefix='sk-android-'); J = r'C:\Araclar\jdk\bin'; arg = []
for n, yol in enumerate(sys.argv[1:]):
    d = QPdfDocument()
    if d.load(yol) != QPdfDocument.Error.None_: continue
    h, s = os.path.join(T, f'{n}.ham'), os.path.join(T, f'{n}.kitap')
    yer = '\2'.join(f'{p}\t{a}' for a, p in metin._yer_imleri(d))
    open(h, 'w', encoding='utf-8', newline='', errors='replace').write('\1'.join([yer] + [d.getAllText(i).text() for i in range(d.pageCount())]))
    arg += [(yol, h, s)]
kaynak = [os.path.join(K, 'src', 'tr', 'seslikitap', x) for x in ('Metin.java', 'Kitap.java', 'Duzeltici.java')]
subprocess.run([J + r'\javac', '-encoding', 'UTF-8', '--release', '11', '-d', T, *kaynak, os.path.join(K, 'test', 'Sinama.java')], check=True)
subprocess.run([J + r'\java', '-Xmx256m', '-Dfile.encoding=UTF-8', '-Dstdout.encoding=UTF-8', '-cp', T, 'tr.seslikitap.Sinama', *[x for a in arg for x in a[1:]]], check=True)
hata = 0
for yol, _, s in arg:
    satir = open(s, encoding='utf-8', newline='').read().split('\n')
    try: k = metin.kitap_oku(yol)
    except ValueError: k = None
    if k is None or not satir[0]: ayni = k is None and not satir[0]; fark = [('yazı yok', k is None, not satir[0])]
    else:
        # bilgisayarın telefon dosyası, telefonun kendi yazdığıyla bayt bayt aynı olmalı
        metin.telefona_yaz(k, 'ad ', s + '.pc')
        if open(s, 'rb').read() != open(s + '.pc', 'rb').read(): hata += 1; print('DOSYA FARKLI', yol)
        b = int(satir[3]); bol = satir[4:4 + b]; cum = satir[5 + b:-1]
        a1 = [f'{x.ilk}\t{x.ad}' for x in k.bolumler]; a2 = [f'{"+" if c.paragraf else ""}{c.sayfa}\t{c.metin}' for c in k.cumleler]
        ayni = a1 == bol and a2 == cum; fark = [x for x in zip(a2 + a1, cum + bol) if x[0] != x[1]][:3]
    hata += not ayni; print('AYNI ' if ayni else 'FARKLI', os.path.basename(yol)[:60], '' if ayni else fark)
sys.exit(hata > 0)
