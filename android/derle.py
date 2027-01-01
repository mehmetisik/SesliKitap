"""SesliKitap APK derleyici. Kullanım: python derle.py   (Gradle / Android Studio gerekmez)"""
import os, secrets, shutil, subprocess, sys, zipfile
from pathlib import Path

SURUM_KODU = 7          # her yeni sürümde 1 artır
SURUM = "1.6"
EN_AZ, HEDEF = 23, 34

K = Path(__file__).resolve().parent
JDK = Path(r"C:\Araclar\jdk")
SDK = Path(r"C:\Araclar\android-sdk")
BT = SDK / "build-tools" / "35.0.0"
JAR = SDK / "platforms" / "android-35" / "android.jar"
B = K / "cikti"
ORTAM = {**os.environ, "JAVA_HOME": str(JDK), "PATH": f"{JDK / 'bin'};{os.environ['PATH']}"}


def cal(*a, **k):
    r = subprocess.run([str(x) for x in a], env={**ORTAM, **k}, capture_output=True, text=True,
                       encoding="utf-8", errors="replace",
                       creationflags=subprocess.BELOW_NORMAL_PRIORITY_CLASS)
    if r.returncode:
        sys.exit(f"HATA: {Path(str(a[0])).name}\n{r.stdout}\n{r.stderr}")
    return r.stdout + r.stderr


def java(jar, *a, **k):
    return cal(JDK / "bin" / "java.exe", "-Xmx512m", *a_sinif(jar), *a, **k)


def a_sinif(x):
    return x if isinstance(x, (list, tuple)) else ("-jar", x)


def main():
    if B.exists():
        shutil.rmtree(B)
    (B / "sinif").mkdir(parents=True)
    (B / "dex").mkdir()
    libs = sorted((K / "lib").glob("*.jar"))
    cal(BT / "aapt2.exe", "compile", "--dir", K / "res", "-o", B / "res.zip")
    ham = B / "ham.apk"
    cal(BT / "aapt2.exe", "link", "-o", ham, "-I", JAR, "--manifest", K / "AndroidManifest.xml",
        "--min-sdk-version", EN_AZ, "--target-sdk-version", HEDEF,
        "--version-code", SURUM_KODU, "--version-name", SURUM, B / "res.zip")
    cal(BT / "aapt2.exe", "link", "-o", B / "bos.apk", "-I", JAR, "--manifest", K / "AndroidManifest.xml",
        "--java", B / "r", B / "res.zip")
    print(cal(JDK / "bin" / "javac.exe", "-encoding", "UTF-8", "--release", "11", "-Xlint:-options", "-nowarn",
              "-cp", ";".join(map(str, [JAR, *libs])), "-d", B / "sinif", *(K / "src").rglob("*.java"), *(B / "r").rglob("*.java")).strip())
    java(("-cp", BT / "lib" / "d8.jar"), "com.android.tools.r8.R8", "--release", "--min-api", EN_AZ,
         "--lib", JAR, "--output", B / "dex", "--pg-conf", K / "koru.pro",
         *(B / "sinif").rglob("*.class"), *libs)
    with zipfile.ZipFile(ham, "a", zipfile.ZIP_DEFLATED) as z:
        for d in sorted((B / "dex").glob("*.dex")):
            z.write(d, d.name)
        for d in sorted((K / "jni").rglob("*.so")):
            z.write(d, f"lib/{d.parent.name}/{d.name}")
    hizali = B / "hizali.apk"
    cal(BT / "zipalign.exe", "-f", "4", ham, hizali)

    anahtar, parola = K / "seslikitap.keystore", K / "anahtar-parola.txt"
    if not anahtar.exists():
        parola.write_text(secrets.token_urlsafe(24), encoding="ascii")
        cal(JDK / "bin" / "keytool.exe", "-genkeypair", "-keystore", anahtar, "-alias", "seslikitap",
            "-keyalg", "RSA", "-keysize", "3072", "-validity", "12000", "-dname", "CN=SesliKitap",
            "-storepass:env", "SP", SP=parola.read_text())
    son = K / f"SesliKitap-Android-{SURUM}.apk"
    java(BT / "lib" / "apksigner.jar", "sign", "--ks", anahtar, "--ks-key-alias", "seslikitap",
         "--ks-pass", "env:SP", "--v4-signing-enabled", "false", "--out", son, hizali, SP=parola.read_text())
    print(java(BT / "lib" / "apksigner.jar", "verify", "--verbose", "--min-sdk-version", EN_AZ, son).strip())
    print(cal(BT / "aapt2.exe", "dump", "badging", son).strip())
    print(f"TAMAM: {son} ({son.stat().st_size / 1024:.0f} KB)")


main()
