#!/usr/bin/env python3
"""Build the isolated extension PoC with the retained SDK and signing identity."""
from pathlib import Path
import os,subprocess,shutil,zipfile
HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[1]
WORK=Path(os.environ.get('NEXTFLOOR_WORKDIR',ROOT/'.local/rea-gvs-s7'))
OUT=ROOT/'.local/extension-poc/build'
JDK=Path(os.environ.get('NEXTFLOOR_JDK','/opt/homebrew/opt/openjdk@21'))
def run(*args):subprocess.run(list(map(str,args)),check=True)
def main():
 tools=WORK/'toolchain';bt=next((tools/'build-tools').glob('*/aapt2')).parent;android=next((tools/'platform').glob('*/android.jar'))
 for name in ['classes','tests','dex']:
  p=OUT/name
  if p.exists():shutil.rmtree(p)
  p.mkdir(parents=True)
 shared=ROOT/'apps/dahoam-native/src/org/example/dahoam'
 sources=[shared/(name+'.java') for name in ['Widgets','Icons','Protocol']]+sorted(HERE.glob('src/**/*.java'))
 run(JDK/'bin/javac','--release','8','-encoding','UTF-8','-classpath',android,'-d',OUT/'classes',*sources)
 run(JDK/'bin/javac','--release','8','-classpath',os.pathsep.join(map(str,[OUT/'classes',tools/'json.jar'])),'-d',OUT/'tests',*HERE.glob('tests/*.java'))
 run(JDK/'bin/java','-cp',os.pathsep.join(map(str,[OUT/'classes',OUT/'tests',tools/'json.jar'])),'org.example.dahoam.ExtensionTest')
 with zipfile.ZipFile(OUT/'classes.jar','w') as z:
  for p in (OUT/'classes').rglob('*.class'):z.write(p,p.relative_to(OUT/'classes'))
 run(JDK/'bin/java','-cp',bt/'lib/d8.jar','com.android.tools.r8.D8','--min-api','26','--lib',android,'--output',OUT/'dex',OUT/'classes.jar')
 run(bt/'aapt2','compile','--dir',HERE/'res','-o',OUT/'res.zip')
 run(bt/'aapt2','link',OUT/'res.zip','-I',android,'--manifest',HERE/'AndroidManifest.xml','-o',OUT/'unsigned.apk','--version-code','1','--version-name','0.1.0')
 with zipfile.ZipFile(OUT/'unsigned.apk','a',zipfile.ZIP_DEFLATED) as z:
  for p in (OUT/'dex').glob('*.dex'):z.write(p,p.name)
 run(bt/'zipalign','-f','4',OUT/'unsigned.apk',OUT/'aligned.apk')
 key=WORK/'native-debug.keystore'
 if not key.is_file() or not os.environ.get('NEXTFLOOR_KEYSTORE_PASSWORD'):raise SystemExit('Restore retained key and set NEXTFLOOR_KEYSTORE_PASSWORD; no key is generated')
 os.environ.setdefault('NEXTFLOOR_KEY_PASSWORD',os.environ['NEXTFLOOR_KEYSTORE_PASSWORD'])
 run(JDK/'bin/java','-jar',bt/'lib/apksigner.jar','sign','--ks',key,'--ks-pass','env:NEXTFLOOR_KEYSTORE_PASSWORD','--key-pass','env:NEXTFLOOR_KEY_PASSWORD','--out',OUT/'extension-poc.apk',OUT/'aligned.apk')
 run(JDK/'bin/java','-jar',bt/'lib/apksigner.jar','verify',OUT/'extension-poc.apk')
 print('Built extension PoC under ignored .local/extension-poc/build/')
if __name__=='__main__':main()
