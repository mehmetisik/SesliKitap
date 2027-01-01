"""Uygulamayı Android 14 ve 8 çerçevesinde bilgisayarda sınar (telefon gerekmez; önce derle.py).
python test\\sina.py <robolectric klasörü> [ekran görüntüsü klasörü]   SDKLAR=35,34 ortam değişkeni yalnız o sürümleri sınar (iki parça aynı anda koşabilir); YALNIZ=sesliOkuma,resim yalnız o testleri; SKITAP=dosya gerçek bir sesli .skitap dosyasını da okur.
Klasör: jar\\ (robolectric_indir.py ile) ve sdk\\ (android-all-instrumented jar'ları)"""
import os, shutil, subprocess, sys, tempfile
from pathlib import Path
K = Path(__file__).resolve().parent.parent; R = Path(sys.argv[1]); T = Path(tempfile.mkdtemp(prefix='sk-robo-')); J = Path(r'C:\Araclar\jdk\bin')
jars = [*(R / 'jar').glob('*.jar'), *(K / 'lib').glob('*.jar')]; s = T / 'sinif'; (s / 'com/android/tools').mkdir(parents=True)
shutil.copy(K / 'cikti' / 'ham.apk', T / 'app.apk')
(s / 'com/android/tools/test_config.properties').write_text(f'android_merged_manifest={(K / "AndroidManifest.xml").as_posix()}\nandroid_resource_apk={(T / "app.apk").as_posix()}\nandroid_custom_package=tr.seslikitap\n')
kaynak = [*(K / 'src').rglob('*.java'), *(K / 'cikti' / 'r').rglob('*.java'), K / 'test' / 'UygulamaSinama.java']
r = subprocess.run([J / 'javac', '-encoding', 'UTF-8', '-nowarn', '-cp', ';'.join(map(str, [r'C:\Araclar\android-sdk\platforms\android-35\android.jar', *jars])), '-d', s, *kaynak], capture_output=True, text=True, encoding='utf-8', errors='replace')
if r.returncode: sys.exit(r.stderr)
(T / 'arg').write_text('-cp\n"' + ';'.join(x.as_posix() for x in [s, *jars, Path(r'C:\Araclar\android-sdk\platforms\android-35\android.jar')]) + '"\n')
r = subprocess.run([J / 'java', '-Xmx900m', '-Duser.language=en', '-Duser.country=US', '-Dfile.encoding=UTF-8', '-Dstdout.encoding=UTF-8', '-Drobolectric.offline=true', *([f'-Dskitap={os.environ["SKITAP"]}'] if os.environ.get('SKITAP') else []), *([f'-Drobolectric.enabledSdks={os.environ["SDKLAR"]}'] if os.environ.get('SDKLAR') else []), *([f'-Dresim={sys.argv[2]}'] if len(sys.argv) > 2 else []), f'-Drobolectric.dependency.dir={R / "sdk"}', f'@{T / "arg"}', *(['tr.seslikitap.UygulamaSinama', os.environ['YALNIZ']] if os.environ.get('YALNIZ') else ['org.junit.runner.JUnitCore', 'tr.seslikitap.UygulamaSinama'])], capture_output=True, text=True, encoding='utf-8', errors='replace', creationflags=subprocess.BELOW_NORMAL_PRIORITY_CLASS)
cik = r.stdout + r.stderr
print('\n'.join(x[:300] for x in cik.splitlines() if not x.lstrip().startswith('at ') or 'seslikitap' in x)[-7000:]); sys.exit(r.returncode)
