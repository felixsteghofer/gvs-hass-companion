#!/usr/bin/env python3
"""Build the dependency-light Java/GLES APK with an isolated Android toolchain.

Set NEXTFLOOR_WORKDIR to move the ignored build workspace. The supplied plan export
is packaged into the private APK; never publish that APK as a generic release.
"""
from pathlib import Path
import hashlib
import json
import os
import shutil
import subprocess
import sys
import zipfile

SOURCE = Path(__file__).resolve().parent
ROOT = SOURCE.parents[1]
WORK = Path(os.environ.get("NEXTFLOOR_WORKDIR", ROOT / ".local/rea-gvs-s7"))
TOOLS = WORK / "toolchain"
BUILD = WORK / "native-build"
JDK = Path(os.environ.get("NEXTFLOOR_JDK", "/opt/homebrew/opt/openjdk@21"))


def run(*args):
    subprocess.run([str(a) for a in args], check=True)


def main():
    if len(sys.argv) != 2:
        raise SystemExit("Usage: build.py NEXTFLOOR_PLAN_JSON")
    for name, digest in {
        "build-tools.zip": "93ab8ce91230e067b5add4bfa79919c52b27f072",
        "platform.zip": "0bb560a90a7a2cbd0dd8348224d518b638fe7949",
    }.items():
        if hashlib.sha1((TOOLS / name).read_bytes()).hexdigest() != digest:
            raise SystemExit(f"Official Android repository checksum mismatch: {name}")
    for name, digest in {
        "okhttp.jar": "2570fab55515cbf881d7a4ceef49fc515490bc027057e666776a2832465aeca0",
        "okio.jar": "f80ce42d2ffac47ad4c47e1d6f980d604d247ceb1a886705cf4581ab0c9fe2b8",
    }.items():
        if hashlib.sha256((TOOLS / name).read_bytes()).hexdigest() != digest:
            raise SystemExit(f"Dependency checksum mismatch: {name}")
    bt = next((TOOLS / "build-tools").glob("*/aapt2")).parent
    android = next((TOOLS / "platform").glob("*/android.jar"))
    for filename in ["aapt2", "zipalign"]:
        (bt / filename).chmod(0o755)
    BUILD.mkdir(parents=True, exist_ok=True)
    for directory in ["classes", "dex", "assets"]:
        path = BUILD / directory
        if path.exists():
            shutil.rmtree(path)
        path.mkdir()
    data = json.loads(Path(sys.argv[1]).read_text())
    building = data.get("data", data).get("building", data)
    if not building.get("floors"):
        raise SystemExit("Expected NextFloor building with at least one floor")
    (BUILD / "assets/building.json").write_text(json.dumps(building, ensure_ascii=False))
    shutil.copytree(SOURCE / "licenses", BUILD / "assets/licenses")
    with zipfile.ZipFile(TOOLS / "okhttp.jar") as jar:
        (BUILD / "assets/licenses/publicsuffix-NOTICE").write_bytes(jar.read("okhttp3/internal/publicsuffix/NOTICE"))
    cp = os.pathsep.join(str(p) for p in [android, TOOLS / "okhttp.jar", TOOLS / "okio.jar"])
    run(JDK / "bin/javac", "-encoding", "UTF-8", "--release", "8",
        "-classpath", cp, "-d", BUILD / "classes", *sorted(SOURCE.glob("src/**/*.java")))
    with zipfile.ZipFile(BUILD / "classes.jar", "w") as jar:
        for p in sorted((BUILD / "classes").rglob("*.class")):
            jar.write(p, p.relative_to(BUILD / "classes"))
    run(JDK / "bin/java", "-cp", bt / "lib/d8.jar", "com.android.tools.r8.D8", "--min-api", "26", "--lib", android,
        "--output", BUILD / "dex", BUILD / "classes.jar", TOOLS / "okhttp.jar", TOOLS / "okio.jar")
    run(bt / "aapt2", "link", "-I", android, "--manifest", SOURCE / "AndroidManifest.xml", "-A", BUILD / "assets",
        "-o", BUILD / "unsigned.apk", "--version-code", "3", "--version-name", "0.3.0")
    with zipfile.ZipFile(BUILD / "unsigned.apk", "a", zipfile.ZIP_DEFLATED) as apk:
        for p in sorted((BUILD / "dex").glob("*.dex")):
            apk.write(p, p.name)
    run(bt / "zipalign", "-f", "4", BUILD / "unsigned.apk", BUILD / "aligned.apk")
    key = WORK / "native-debug.keystore"
    if not key.exists():
        raise SystemExit("Retained signing keystore is missing; restore it before building")
    if not os.environ.get("NEXTFLOOR_KEYSTORE_PASSWORD"):
        raise SystemExit("Set NEXTFLOOR_KEYSTORE_PASSWORD in your local environment")
    os.environ.setdefault("NEXTFLOOR_KEY_PASSWORD", os.environ["NEXTFLOOR_KEYSTORE_PASSWORD"])
    apk = BUILD / "nextfloor-native.apk"
    run(JDK / "bin/java", "-jar", bt / "lib/apksigner.jar", "sign", "--ks", key, "--ks-pass", "env:NEXTFLOOR_KEYSTORE_PASSWORD",
        "--key-pass", "env:NEXTFLOOR_KEY_PASSWORD", "--out", apk, BUILD / "aligned.apk")
    run(JDK / "bin/java", "-jar", bt / "lib/apksigner.jar", "verify", "--verbose", apk)
    print(f"Built {apk} ({apk.stat().st_size:,} bytes)")


if __name__ == "__main__":
    main()
