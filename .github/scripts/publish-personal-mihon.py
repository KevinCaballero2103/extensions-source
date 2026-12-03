"""Build a three-extension protobuf index from verified, signed release outputs."""
import gzip
import hashlib
import json
import os
import re
import shutil
import subprocess
from pathlib import Path

import index_pb2
from google.protobuf import json_format

root = Path.cwd()
out = root / "personal-output"
assets = out / "assets"
assets.mkdir(parents=True, exist_ok=True)
repo = os.environ["GITHUB_REPOSITORY"]
sha = os.environ["GITHUB_SHA"]
release = f"https://github.com/{repo}/releases/download/mihon-{sha}"
sdk = Path(os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"])
signers = sorted(sdk.glob("build-tools/*/apksigner"), key=lambda p: tuple(int(n) for n in re.findall(r"\d+", p.parent.name)))
assert signers, "No Android apksigner"
# Compare with the actual keystore certificate, not just the APKs with each other.
certificate = subprocess.check_output([
    "keytool", "-exportcert", "-keystore", str(root / "signingkey.jks"),
    "-alias", os.environ["ALIAS"], "-storepass:env", "KEY_STORE_PASSWORD",
])
expected_fingerprint = hashlib.sha256(certificate).hexdigest()
signatures = set()
extensions = []
for slug in ("mangamx", "mangasin", "tmohentaiunoriginal"):
    build = root / "src/es" / slug / "build"
    info = json.loads((build / "keiyoushi-source-info.json").read_text())
    apks = list((build / "outputs/apk/release").glob("*.apk"))
    jars = list((build / "outputs/jar/release").glob("*.jar"))
    assert len(apks) == 1 and len(jars) == 1, f"Unexpected release outputs: {slug}"
    apk, jar = apks[0], jars[0]
    verified = subprocess.check_output([str(signers[-1]), "verify", "--print-certs", str(apk)], text=True)
    # Build-tools 37 prints e.g. "V2 Signer: certificate SHA-256 digest:".
    # Older releases use "Signer #1 certificate SHA-256 digest:".
    # Multiple schemes may repeat the same certificate; reject any different key.
    fingerprints = {
        value.replace(":", "").lower()
        for value in re.findall(
            r"^[^\r\n]*\bSigner\b[^\r\n]*?\bcertificate SHA-256 digest:[ \t]*([0-9a-fA-F:]+)[ \t]*$",
            verified, re.MULTILINE | re.IGNORECASE,
        )
    }
    if fingerprints != {expected_fingerprint}:
        print(verified)
        raise ValueError(f"Unexpected APK signer for {slug}: {sorted(fingerprints)}; expected {expected_fingerprint}")
    signatures.update(fingerprints)
    print(f"{slug}: signature verified against the configured signing certificate")
    for file in (apk, jar):
        assert not (assets / file.name).exists(), f"Duplicate asset: {file.name}"
        shutil.copy2(file, assets / file.name)
    icon_path = f"src/es/{slug}/res/mipmap-xhdpi/ic_launcher.png"
    if not (root / icon_path).exists():
        theme_path = f"lib-multisrc/{info.get('theme')}/res/mipmap-xhdpi/ic_launcher.png"
        icon_path = theme_path if (root / theme_path).exists() else "core/src/main/res/mipmap-xhdpi/ic_launcher.png"
    extensions.append(index_pb2.Extension(
        name=info["name"],
        packageName=info["packageName"],
        resources=index_pb2.Resources(apkUrl=f"{release}/{apk.name}", jarUrl=f"{release}/{jar.name}", iconUrl=f"https://raw.githubusercontent.com/{repo}/{sha}/{icon_path}"),
        extensionLib=info["extensionLib"], versionCode=info["versionCode"], versionName=info["versionName"],
        contentWarning=info["contentWarning"],
        sources=[index_pb2.Source(id=int(s["id"]), name=s["name"], language=s["lang"], homeUrl=s["baseUrl"], mirrorUrls=s.get("mirrorUrls", [])) for s in info["sources"]],
    ))
assert len(signatures) == 1, "The three APKs must use the same key"
assert len({e.packageName for e in extensions}) == 3
index = index_pb2.Index(name="Filtros avanzados", badgeLabel="FILT", signingKey=signatures.pop(),
    contact=index_pb2.Contact(website=f"https://github.com/{repo}"),
    extensionList=index_pb2.ExtensionList(extensions=extensions))
(out / "index.json").write_text(json_format.MessageToJson(index, preserving_proto_field_name=True), encoding="utf-8")
data = index.SerializeToString(deterministic=True)
(out / "index.pb").write_bytes(gzip.compress(data, mtime=0))
assert index_pb2.Index.FromString(gzip.decompress((out / "index.pb").read_bytes())) == index
print("Verified three signed APKs and protobuf index.")
