#!/usr/bin/env python3
"""Download pinned Android build tools and Java dependencies into the ignored workspace."""
from pathlib import Path
import hashlib
import os
import subprocess
import zipfile

HERE=Path(__file__).resolve().parent
WORK=Path(os.environ.get("NEXTFLOOR_WORKDIR",HERE.parents[1]/".local/rea-gvs-s7"))
TOOLS=WORK/"toolchain"
TOOLS.mkdir(parents=True,exist_ok=True)
FILES={
    "build-tools.zip":("https://dl.google.com/android/repository/build-tools_r35_macosx.zip","sha1","93ab8ce91230e067b5add4bfa79919c52b27f072"),
    "platform.zip":("https://dl.google.com/android/repository/platform-35_r02.zip","sha1","0bb560a90a7a2cbd0dd8348224d518b638fe7949"),
    "okhttp.jar":("https://repo.maven.apache.org/maven2/com/squareup/okhttp3/okhttp/3.14.9/okhttp-3.14.9.jar","sha256","2570fab55515cbf881d7a4ceef49fc515490bc027057e666776a2832465aeca0"),
    "okio.jar":("https://repo.maven.apache.org/maven2/com/squareup/okio/okio/1.17.2/okio-1.17.2.jar","sha256","f80ce42d2ffac47ad4c47e1d6f980d604d247ceb1a886705cf4581ab0c9fe2b8"),
    "json.jar":("https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar","sha256","3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed"),
}
for name,(url,algorithm,expected) in FILES.items():
    path=TOOLS/name
    if not path.exists():
        subprocess.run(["curl","-fLsS","--max-time","180","-o",str(path),url],check=True)
    if hashlib.new(algorithm,path.read_bytes()).hexdigest()!=expected:
        raise SystemExit(f"Checksum mismatch: {path}")
    if name.endswith(".zip"):
        folder=TOOLS/name.removesuffix(".zip")
        if not folder.exists():
            with zipfile.ZipFile(path) as z:z.extractall(folder)
print(f"Verified toolchain ready in {TOOLS}")
