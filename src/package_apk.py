import hashlib
import tarfile
import zipfile
from pathlib import Path, PurePosixPath


ROOT = Path(__file__).resolve().parents[1]
WORK = ROOT / "work"
STORED = zipfile.ZIP_STORED
COMPRESSED = zipfile.ZIP_DEFLATED


def add_models(output):
    for name in ("vosk-model-small-en-us-0.15", "vosk-model-small-uz-0.22"):
        model = WORK / (name + ".zip")
        with model.open("rb") as stream:
            uuid = hashlib.file_digest(stream, "sha256").hexdigest().encode("ascii")
        with zipfile.ZipFile(model) as archive:
            for entry in archive.infolist():
                path = PurePosixPath(entry.filename)
                if entry.is_dir() or path.parts[0] != name or ".." in path.parts or path.name == "uuid":
                    continue
                output.writestr("assets/" + path.as_posix(), archive.read(entry), COMPRESSED)
        output.writestr("assets/" + name + "/uuid", uuid, COMPRESSED)


def add_libraries(output):
    for package, library in (("jna-5.18.1", "libjnidispatch.so"), ("vosk-android-0.3.75", "libvosk.so")):
        with zipfile.ZipFile(WORK / (package + ".aar")) as archive:
            for abi in ("arm64-v8a", "armeabi-v7a", "x86", "x86_64"):
                entry = f"{abi}/{library}"
                output.writestr("lib/" + entry, archive.read("jni/" + entry), STORED)


def add_uzbek_recognizer(output):
    model = WORK / "uz-zipformer"
    for name in ("encoder.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt"):
        output.write(model / name, "assets/sofi-uz-zipformer/" + name, COMPRESSED)
    with zipfile.ZipFile(WORK / "sherpa-onnx.aar") as library:
        for entry in library.infolist():
            if entry.filename.startswith("jni/") and entry.filename.endswith(".so"):
                output.writestr("lib/" + entry.filename[4:], library.read(entry), STORED)
    output.writestr("assets/licenses/uzbek-zipformer.txt", (
        "Vosk Uzbek Speech Recognition Model 0.60 by Alpha Cephei Inc.\n"
        "https://huggingface.co/alphacep/vosk-model-small-streaming-uz/tree/e0417ca\n"
        "sherpa-onnx 2.0.3 by k2-fsa contributors.\n"
        "https://github.com/k2-fsa/sherpa-onnx/tree/v2.0.3\n"
        "Both are distributed under Apache License 2.0 (see Apache-2.0.txt).\n"
    ), COMPRESSED)


def add_answer_renderer(output):
    for path in sorted((ROOT / "src" / "answer").iterdir()):
        output.write(path, "assets/sofi-answer/" + path.name, COMPRESSED)
    for name in ("markdown-it", "katex"):
        with tarfile.open(WORK / (name + ".tgz"), "r:gz") as package:
            for entry in package:
                path = PurePosixPath(entry.name)
                if not entry.isfile() or ".." in path.parts:
                    continue
                target = None
                if path.parts == ("package", "LICENSE"):
                    target = f"assets/licenses/{name}.txt"
                elif path.parts[0:2] == ("package", "dist"):
                    if path.name in ("markdown-it.min.js", "katex.min.js", "katex.min.css") or (
                        path.parts[2:3] == ("fonts",) and path.suffix in (".woff", ".woff2")
                    ):
                        target = "assets/sofi-answer/" + "/".join(path.parts[2:])
                if target:
                    with package.extractfile(entry) as content:
                        output.writestr(target, content.read(), COMPRESSED)


with (
    zipfile.ZipFile(WORK / "Sofi-1.17-original.apk") as original,
    zipfile.ZipFile(WORK / "rebuilt-code.apk") as patched,
    zipfile.ZipFile(WORK / "manifest.apk") as manifest,
    zipfile.ZipFile(WORK / "Sofi-1.19-unsigned.apk", "w", compression=COMPRESSED, compresslevel=5) as output
):
    for entry in original.infolist():
        name = entry.filename
        if name in ("AndroidManifest.xml", "resources.arsc") or name.startswith("res/"):
            continue
        elif name in ("classes.dex", "classes3.dex"):
            data = patched.read(name)
        elif name.startswith("lib/") or name.endswith((".SF", ".RSA", ".DSA", ".EC")):
            continue
        else:
            data = original.read(name)
        output.writestr(name, data, entry.compress_type)
    for entry in manifest.infolist():
        output.writestr(entry.filename, manifest.read(entry), entry.compress_type)
    output.write(WORK / "new-dex" / "classes.dex", "classes4.dex", COMPRESSED)
    add_models(output)
    add_libraries(output)
    add_uzbek_recognizer(output)
    add_answer_renderer(output)
    for portrait in sorted((ROOT / "src" / "mascot").glob("*.webp")):
        output.write(portrait, "assets/sofi-mascot/" + portrait.name, STORED)
    for font in sorted((ROOT / "src" / "fonts").glob("*")):
        target = ("assets/sofi-fonts/" if font.suffix == ".ttf" else "assets/licenses/") + font.name
        output.write(font, target, COMPRESSED)
    output.write(WORK / "sofi-language-v2.db", "assets/sofi-language-v2.db", COMPRESSED)
    output.write(ROOT / "src" / "lexicon_attribution.txt", "assets/licenses/sofi-language.txt", COMPRESSED)
