"""Build a separate, user-signed bwdacc in a private Linux/Colab CPU runtime."""
import getpass
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import urllib.request
import zipfile


ROOT = Path(__file__).resolve().parents[2]
SDK = {
    "platform-36_r02.zip": ("android-36", "37607369a28c5b640b3a7998868d45898ebcb777565a0e85f9acf36f29631d2e"),
    "build-tools_r36_linux.zip": ("android-16", "5d9ac77fb6ff43d9da518a337b4fcf8f9097113df531d99ccefe80ef7ce8250b"),
}


def run(*args, **kwargs):
    return subprocess.run(args, check=True, **kwargs)


def android_tools(folder):
    for filename, (name, digest) in SDK.items():
        with tempfile.TemporaryDirectory(dir=folder) as tmp:
            path = Path(tmp) / filename
            urllib.request.urlretrieve("https://dl.google.com/android/repository/" + filename, path)
            if hashlib.sha256(path.read_bytes()).hexdigest() != digest:
                raise RuntimeError("O SDK baixado está incompleto. Tente novamente.")
            with zipfile.ZipFile(path) as archive:
                archive.extractall(folder)
    tools = folder / "android-16"
    for exe in ("aapt2", "d8", "apksigner", "zipalign"):
        (tools / exe).chmod(0o755)
    return tools, folder / "android-36/android.jar"


def identity(key, password):
    env = dict(os.environ, BWDACC_KEY_PASS=password)
    params = ["-alias", "pessoal", "-keystore", key, "-storepass:env", "BWDACC_KEY_PASS"]
    if not key.exists():
        run("keytool", "-genkeypair", *params, "-storetype", "PKCS12", "-keyalg", "RSA",
            "-keysize", "3072", "-validity", "10000", "-dname", "CN=bwdacc pessoal", env=env)
        key.chmod(0o600)
    certificate = run("keytool", "-exportcert", *params, env=env, stdout=subprocess.PIPE).stdout
    package = "com.bwdacc.pessoal.p" + hashlib.sha256(certificate).hexdigest()[:16]
    return package, hashlib.sha1(certificate).digest().hex(":").upper()


def build(folder, key, password, web_client):
    if not re.fullmatch(r"[0-9]+-[a-zA-Z0-9_-]+\.apps\.googleusercontent\.com", web_client):
        raise ValueError("Cole apenas o ID público do cliente Web que termina em .apps.googleusercontent.com.")
    if not key.is_file():
        raise ValueError("Prepare a assinatura no primeiro passo.")
    package, sha1 = identity(key, password)
    src = ROOT / "app/src/main"
    kit = folder / "meu-bwdacc.zip"
    with tempfile.TemporaryDirectory(dir=folder) as working:
        work = Path(working)
        print("Preparando Android 36…", flush=True)
        tools, android = android_tools(work)
        libs = []
        for entry in json.loads((ROOT / "libs/dependencies.json").read_text()):
            jar = ROOT / "libs" / entry["file"]
            if hashlib.sha256(jar.read_bytes()).hexdigest() != entry["sha256"]:
                raise RuntimeError("Dependência Android divergente: " + jar.name)
            libs.append(jar)
        print("Compilando o aplicativo…", flush=True)
        classes, dex = work / "classes", work / "dex"
        classes.mkdir()
        dex.mkdir()
        run("javac", "-encoding", "UTF-8", "-source", "8", "-target", "8", "-classpath",
            os.pathsep.join(map(str, [android, *libs])), "-d", classes, *sorted((src / "java").rglob("*.java")))
        run("jar", "cf", work / "classes.jar", "-C", classes, ".")
        run(tools / "d8", "--lib", android, "--min-api", "26", "--output", dex, work / "classes.jar", *libs)
        manifest = (src / "AndroidManifest.xml").read_text().replace(
            'package="com.leal.bwdacc.commercial"', f'package="{package}"').replace(
            'android:label="bwdacc dev"', 'android:label="bwdacc pessoal"')
        if f'package="{package}"' not in manifest:
            raise RuntimeError("Confira a versão do assistente.")
        (work / "AndroidManifest.xml").write_text(manifest)
        unsigned, aligned = work / "app.apk", work / "aligned.apk"
        run(tools / "aapt2", "compile", "--dir", src / "res", "-o", work / "res.zip")
        run(tools / "aapt2", "link", "--manifest", work / "AndroidManifest.xml", "-I", android, work / "res.zip",
            "--min-sdk-version", "26", "--target-sdk-version", "36", "--version-code", "37",
            "--version-name", "0.20.0-dev", "-o", unsigned)
        with zipfile.ZipFile(unsigned, "a", compression=zipfile.ZIP_DEFLATED) as z:
            for path in sorted(dex.glob("classes*.dex")):
                z.write(path, path.name)
            for path in sorted((src / "assets").rglob("*")):
                if path.is_file():
                    z.write(path, path.relative_to(src).as_posix())
        run(tools / "zipalign", "-f", "4", unsigned, aligned)
        apk = work / "bwdacc-pessoal.apk"
        run(tools / "apksigner", "sign", "--ks", key, "--ks-key-alias", "pessoal",
            "--ks-pass", "env:BWDACC_KEY_PASS", "--out", apk, aligned, env=dict(os.environ, BWDACC_KEY_PASS=password))
        signatures = run(tools / "apksigner", "verify", "--print-certs", apk, stdout=subprocess.PIPE, text=True)
        if sha1.replace(":", "").lower() not in signatures.stdout.lower():
            raise RuntimeError("A assinatura do APK não corresponde ao certificado.")
        book = work / "meu-bwdacc.ipynb"
        run(sys.executable, ROOT / "desktop/colab/build_notebook.py", "--output", book, "--web-client", web_client)
        with zipfile.ZipFile(work / kit.name, "w") as z:
            z.write(apk, apk.name)
            z.write(book, book.name)
        (work / kit.name).replace(kit)
    return kit


def wizard():
    from google.colab import files
    folder = Path("/content/bwdacc-particular")
    folder.mkdir(mode=0o700, exist_ok=True)
    key = folder / "minha-assinatura.p12"
    if not shutil.which("javac") or not shutil.which("jar"):
        run("apt-get", "-qq", "update")
        run("apt-get", "-qq", "install", "-y", "openjdk-17-jdk-headless")
    if not key.exists() and input("Já tem uma assinatura .p12 deste assistente? [s/N] ").lower().strip() in ("sim", "s"):
        print("Escolha sua assinatura anterior para atualizar a mesma instalação.")
        with tempfile.TemporaryDirectory() as tmp:
            chosen = files.upload(target_dir=tmp)
            if len(chosen) != 1:
                raise ValueError("Escolha apenas um arquivo .p12.")
            key.write_bytes(next(iter(chosen.values())))
            key.chmod(0o600)
    password = getpass.getpass("Senha da sua assinatura Android (guarde essa senha, use 12 ou mais caracteres ASCII): ")
    if len(password) < 12 or not password.isascii() or not password.isprintable():
        raise ValueError("Use 12 ou mais caracteres, sem acentos.")
    if not key.exists() and password != getpass.getpass("Repita a senha: "):
        raise ValueError("As senhas diferem. Rode de novo.")
    package, fingerprint = identity(key, password)
    print("Salve a assinatura em local privado para futuras atualizações. Use estes dados no cliente Android:")
    print("Pacote:", package, "\nSHA-1:", fingerprint, flush=True)
    files.download(str(key))
    print("No mesmo projeto, crie o cliente Web. Origem JavaScript: https://lealcc.github.io")
    client = input("Cole o ID público do cliente Web (.apps.googleusercontent.com): ").strip()
    kit = build(folder, key, password, client)
    print("Extraia meu-bwdacc.zip. Instale o APK e abra meu-bwdacc.ipynb no Colab com GPU.")
    files.download(str(kit))
