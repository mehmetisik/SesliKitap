"""Microsoft Edge'in doğal sesleriyle seslendirme (edge-tts, internet ister) ve MP3 kaydı."""
import asyncio
import os
import re
import struct
import time

import edge_tts

SESLER = [('Emel (kadın)', 'tr-TR-EmelNeural'), ('Ahmet (erkek)', 'tr-TR-AhmetNeural')]
SURE_SINIRI = 60


class Iptal(Exception):
    pass


async def _al(metin, ses, hiz, iptal):
    veri, kelimeler = bytearray(), []
    async for p in edge_tts.Communicate(metin, ses, rate=f'{hiz:+d}%', boundary='WordBoundary').stream():
        if iptal and iptal():
            raise Iptal
        if p['type'] == 'audio':
            veri += p['data']
        else:
            kelimeler.append((p['offset'] // 10000, p['text']))
    if not veri:
        raise OSError('boş ses')
    return bytes(veri), kelimeler


def seslendir(metin, ses, hiz=0, iptal=None, deneme=3):
    """Döner: (mp3, [(ms, kelime)]). İnternet koparsa birkaç kez dener."""
    for n in range(deneme):
        if iptal and iptal():
            raise Iptal
        try:
            return asyncio.run(asyncio.wait_for(_al(metin, ses, hiz, iptal), SURE_SINIRI))
        except Iptal:
            raise
        except Exception:
            if n == deneme - 1:
                raise
            bitis = time.monotonic() + 2 * (n + 1)
            while time.monotonic() < bitis:
                if iptal and iptal():
                    raise Iptal
                time.sleep(.1)


def cumle_zamanlari(metin, baslar, kelimeler):
    """Her cümlenin ses içinde başladığı an (ms)."""
    yerler, konum = [], 0
    for ms, k in kelimeler:
        i = metin.find(k, konum)
        if i >= 0:
            yerler.append((i, ms))
            konum = i + len(k)
    sonuc = []
    for b in baslar:
        sonuc.append(next((ms for i, ms in yerler if i >= b), sonuc[-1] if sonuc else 0))
    if sonuc:
        sonuc[0] = 0
    return sonuc


def _id3(ad, album, sira):
    def kare(kod, s):
        v = b'\x01' + s.encode('utf-16')
        return kod + struct.pack('>IH', len(v), 0) + v
    g = kare(b'TIT2', ad) + kare(b'TALB', album) + kare(b'TRCK', str(sira))
    n = len(g)
    return b'ID3\x03\x00\x00' + bytes([n >> 21 & 127, n >> 14 & 127, n >> 7 & 127, n & 127]) + g


def dosya_adi(s, en_cok=80):
    s = re.sub(r'[<>:"/\\|?*\x00-\x1f]', ' ', s)
    return re.sub(r'\s+', ' ', s).strip()[:en_cok].strip(' .') or 'Adsız'


def mp3_yaz(yol, parcalar, ad, album, sira, ses, hiz, iptal, ilerleme):
    """Parçaları tek MP3'e yazar. Yarım kalan dosya .yarim adıyla durmaz, silinir."""
    gecici = yol + '.yarim'
    try:
        with open(gecici, 'wb') as f:
            f.write(_id3(ad, album, sira))
            for p in parcalar:
                f.write(seslendir(p.metin, ses, hiz, iptal, deneme=5)[0])
                ilerleme(len(p.metin))
        os.replace(gecici, yol)
    finally:
        if os.path.exists(gecici):
            os.remove(gecici)
