#!/usr/bin/env python3
"""Run host geometry checks against synthetic shapes and a private plan export."""
from pathlib import Path
import os
import subprocess
import sys

HERE=Path(__file__).resolve().parent
WORK=Path(os.environ.get("NEXTFLOOR_WORKDIR",HERE.parents[1]/".local/rea-gvs-s7"))
JDK=Path(os.environ.get("NEXTFLOOR_JDK","/opt/homebrew/opt/openjdk@21"))
TOOLS=WORK/"toolchain"
OUT=WORK/"native-tests"
OUT.mkdir(exist_ok=True)
ANDROID=next((TOOLS/"platform").glob("*/android.jar"))
CLASSES=WORK/"native-build/classes"
cp=os.pathsep.join(map(str,[TOOLS/"json.jar",ANDROID,CLASSES]))
subprocess.run([str(JDK/"bin/javac"),"--release","8","-classpath",cp,"-d",str(OUT),*map(str,(HERE/"tests").rglob("*.java"))],check=True)
cp=os.pathsep.join(map(str,[OUT,TOOLS/"json.jar",CLASSES,ANDROID]))
subprocess.run([str(JDK/"bin/java"),"-cp",cp,"org.example.nextfloor.GeometryTest",sys.argv[1]],check=True)
