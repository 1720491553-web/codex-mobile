"""Build a validated unsigned AAB from the local unsigned release APK."""
import argparse
import hashlib
from pathlib import Path
import subprocess
import tempfile
import zipfile

parser = argparse.ArgumentParser()
parser.add_argument("apk", type=Path)
parser.add_argument("--bundletool", type=Path, required=True)
parser.add_argument("--java", default="java")
parser.add_argument("--aapt2", default="aapt2")
parser.add_argument("--output", type=Path, required=True)
args = parser.parse_args()
digest = hashlib.sha256(args.bundletool.read_bytes()).hexdigest()
if digest != "a099cfa1543f55593bc2ed16a70a7c67fe54b1747bb7301f37fdfd6d91028e29":
    raise SystemExit("Use Google's bundletool-all-1.18.3.jar")
tool = [args.java, "-jar", args.bundletool]
args.output.parent.mkdir(parents=True, exist_ok=True)
with tempfile.TemporaryDirectory(dir=args.output.parent) as tmp:
    folder = Path(tmp)
    proto = folder / "proto.apk"
    module = folder / "base.zip"
    result = folder / "release.aab"
    subprocess.run([args.aapt2,"convert","--output-format","proto","-o",proto,args.apk],check=True)
    with zipfile.ZipFile(proto) as src, zipfile.ZipFile(module, "w", zipfile.ZIP_DEFLATED) as dst:
        for name in src.namelist():
            if name.endswith("/"):
                continue
            if name == "AndroidManifest.xml":
                dest = "manifest/" + name
            elif name.endswith(".dex"):
                dest = "dex/" + name
            elif name == "resources.pb" or name.startswith(("res/", "lib/", "assets/")):
                dest = name
            else:
                raise SystemExit("Unexpected file in unsigned APK: " + name)
            dst.writestr(dest,src.read(name))
    subprocess.run([*tool,"build-bundle",f"--modules={module}",f"--output={result}"],check=True)
    subprocess.run([*tool,"validate",f"--bundle={result}"],check=True)
    with zipfile.ZipFile(result) as z:
        for n in ("base/dex/classes.dex", "base/assets/licenses/LICENSE", "base/assets/licenses/v1.8.0-MIT.txt"):
            if n not in z.namelist():
                raise SystemExit("Missing " + n)
    result.replace(args.output)
print(args.output)
