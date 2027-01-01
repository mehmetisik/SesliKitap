"""Kelime düzeltme listesi: yanlış okunan kelimelerin ses servisine nasıl yazılacağı."""
import re
import threading
from dataclasses import replace

from PySide6.QtCore import QBuffer, QByteArray, QIODevice, QUrl, Signal
from PySide6.QtMultimedia import QAudioOutput, QMediaPlayer
from PySide6.QtWidgets import (QCheckBox, QDialog, QGridLayout, QHBoxLayout, QLabel, QLineEdit, QListWidget,
                               QPushButton, QVBoxLayout)

import ses


def _desen(s):
    parcalar = []
    for h in ' '.join(s.split()):
        if h == ' ':
            parcalar.append(r'\s+')
        elif h in 'iİ':
            parcalar.append('[iİ]')
        elif h in 'ıI':
            parcalar.append('[ıI]')
        elif h.isalpha() and len(h.lower()) == len(h.upper()) == 1:
            parcalar.append(f'[{h.lower()}{h.upper()}]')
        else:
            parcalar.append(re.escape(h))
    return ''.join(parcalar)


def _buyut(s):
    return ('İ' if s[0] == 'i' else s[0].upper()) + s[1:]


class Duzeltici:
    """Kuralları tek geçişte uygular; bir düzeltmenin sonucu yeniden düzeltilmez."""
    def __init__(self, kurallar):
        # Uzun olan önce: "New York" kuralı "New" kuralından önce denensin.
        self.kurallar = sorted((k for k in kurallar if k['yanlis'].strip() and k['dogru'].strip()),
                               key=lambda k: -len(k['yanlis']))
        self.re = re.compile('|'.join(
            rf'((?<!\w){_desen(k["yanlis"])}{"" if k.get("ekli") else r"(?!\w)"})' for k in self.kurallar)
        ) if self.kurallar else None

    def metin(self, s):
        def degis(m):
            yeni = self.kurallar[m.lastindex - 1]['dogru']
            return _buyut(yeni) if m.group()[0].isupper() else yeni
        return self.re.sub(degis, s) if self.re else s

    def parca(self, p):
        """Cümle başlarının yeri kaymasın diye cümle cümle düzeltir."""
        if not self.re:
            return p
        metin, baslar = '', []
        for a, b in zip(p.baslar, p.baslar[1:] + [len(p.metin)]):
            baslar.append(len(metin))
            metin += self.metin(p.metin[a:b])
        return replace(p, metin=metin, baslar=baslar)


class DuzeltPenceresi(QDialog):
    dinlendi = Signal(object)

    def __init__(self, ust, kurallar, kimlik, yalniz_kitap, ses_kodu, kelime=''):
        super().__init__(ust)
        self.setWindowTitle('Kelime düzelt')
        self.resize(620, 560)
        self.kurallar, self.kimlik, self.ses_kodu = list(kurallar), kimlik, ses_kodu
        d = QVBoxLayout(self)
        d.setContentsMargins(18, 18, 18, 18)
        d.setSpacing(12)
        d.addWidget(QLabel('Yanlış okunan kelimeyi düzelt', objectName='baslik'))
        a = QLabel('Sayfadaki yazı değişmez, yalnızca okunuşu değişir. Kelimeyi duymak istediğiniz gibi yazın, '
                   'örneğin Carnegie için Karnegi. Sayfada bir kelimeye sağ tıklayınca buraya kendisi gelir.',
                   objectName='soluk')
        a.setWordWrap(True)
        d.addWidget(a)
        g = QGridLayout()
        g.setSpacing(8)
        self.yanlis, self.dogru = QLineEdit(kelime), QLineEdit()
        for n, (ad, k) in enumerate((('Kitapta yazan', self.yanlis), ('Okunacak hali', self.dogru))):
            k.setAccessibleName(ad)
            k.textChanged.connect(self._denetle)
            g.addWidget(QLabel(ad), n, 0)
            g.addWidget(k, n, 1)
        self.dinle = QPushButton('Dinle')
        self.dinle.setAutoDefault(False)
        self.dinle.clicked.connect(self._dinle)
        g.addWidget(self.dinle, 1, 2)
        d.addLayout(g)
        self.ekli = QCheckBox('Ekli hallerini de düzelt (tanışma → tanışmalarda)')
        self.yalniz = QCheckBox('Yalnızca bu kitapta')
        self.yalniz.setChecked(yalniz_kitap)
        d.addWidget(self.ekli)
        d.addWidget(self.yalniz)
        s = QHBoxLayout()
        self.bilgi = QLabel(objectName='soluk')
        self.bilgi.setWordWrap(True)
        s.addWidget(self.bilgi, 1)
        self.ekle_dugme = QPushButton('Listeye ekle', objectName='ana')
        self.ekle_dugme.clicked.connect(self.ekle)
        s.addWidget(self.ekle_dugme)
        d.addLayout(s)
        self.liste = QListWidget()
        self.liste.currentRowChanged.connect(lambda n: self.sil_dugme.setEnabled(n >= 0))
        d.addWidget(self.liste, 1)
        s = QHBoxLayout()
        self.sil_dugme = QPushButton('Seçileni sil', enabled=False)
        self.sil_dugme.setAutoDefault(False)
        self.sil_dugme.clicked.connect(self.sil)
        s.addWidget(self.sil_dugme)
        s.addStretch()
        t = QPushButton('Kapat')
        t.setAutoDefault(False)
        t.clicked.connect(self.accept)
        s.addWidget(t)
        d.addLayout(s)
        self.cikis = QAudioOutput(self)
        self.oynatici = QMediaPlayer(self)
        self.oynatici.setAudioOutput(self.cikis)
        self.tampon = None
        self.dinlendi.connect(self._cal)
        self._doldur()
        self._denetle()
        (self.dogru if kelime else self.yanlis).setFocus()

    def _denetle(self):
        self.dinle.setEnabled(bool(self.dogru.text().strip()))
        self.ekle_dugme.setEnabled(bool(self.yanlis.text().strip() and self.dogru.text().strip()))

    def _gorunen(self):
        return [k for k in self.kurallar if k.get('kitap') in (None, self.kimlik)]

    def _doldur(self):
        self.liste.clear()
        for k in self._gorunen():
            self.liste.addItem(f'{k["yanlis"]}  →  {k["dogru"]}   ·   '
                               + ('bu kitapta' if k.get('kitap') else 'bütün kitaplarda')
                               + (', ekleriyle' if k.get('ekli') else ''))
        self.sil_dugme.setEnabled(False)

    def ekle(self):
        yeni = {'yanlis': ' '.join(self.yanlis.text().split()), 'dogru': ' '.join(self.dogru.text().split()),
                'ekli': self.ekli.isChecked(), 'kitap': self.kimlik if self.yalniz.isChecked() else None}
        ayni = re.compile(_desen(yeni['yanlis']))
        self.kurallar = [k for k in self.kurallar if k.get('kitap') not in (None, self.kimlik)
                         or not ayni.fullmatch(k['yanlis'])] + [yeni]
        self._doldur()
        self.bilgi.setText(f'"{yeni["yanlis"]}" eklendi.')
        self.yanlis.clear()
        self.dogru.clear()
        self.yanlis.setFocus()

    def sil(self):
        n = self.liste.currentRow()
        if n >= 0:
            k = self._gorunen()[n]
            self.kurallar = [x for x in self.kurallar if x is not k]
            self._doldur()

    def _dinle(self):
        yazi = self.dogru.text().strip()
        self.dinle.setEnabled(False)
        self.bilgi.setText('Ses hazırlanıyor…')

        def is_():
            try:
                sonuc = ses.seslendir(yazi, self.ses_kodu, 0, deneme=1)[0]
            except Exception:
                sonuc = None
            try:
                self.dinlendi.emit(sonuc)
            except RuntimeError:    # pencere bu arada kapandı
                pass
        threading.Thread(target=is_, daemon=True).start()

    def _cal(self, mp3):
        self._denetle()
        if not self.isVisible():
            return
        if mp3 is None:
            self.bilgi.setText('Ses alınamadı. İnternet bağlantınızı kontrol edin.')
            return
        self.bilgi.setText('')
        self.oynatici.setSource(QUrl())
        self.tampon = QBuffer(self)
        self.tampon.setData(QByteArray(mp3))
        self.tampon.open(QIODevice.ReadOnly)
        self.oynatici.setSourceDevice(self.tampon, QUrl('kelime.mp3'))
        self.oynatici.play()

    def done(self, r):
        self.oynatici.stop()
        super().done(r)
