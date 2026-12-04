#!/usr/bin/env python3
"""Package verified standalone APKs and Rust libraries from a signed universal APK."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import subprocess
import sys
from tempfile import TemporaryDirectory
from zipfile import ZIP_DEFLATED, ZIP_STORED, ZipFile

from verify_packaging import verify_packaging

ROOT = Path(__file__).resolve().parents[1]
ABIS = ("arm64-v8a", "armeabi-v7a", "x86_64")


def is_jar_signature(name):
    return name.startswith("META-INF/") and (
        name.endswith((".RSA", ".DSA", ".EC", ".SF"))
        or name == "META-INF/MANIFEST.MF"
    )


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("universal_apk", type=Path)
    parser.add_argument("--out-dir", type=Path, default=Path("dist"))
    parser.add_argument("--build-tools", type=Path)
    args = parser.parse_args()
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not args.build_tools and not sdk:
        parser.error("Set ANDROID_HOME or supply --build-tools.")
    tools = args.build_tools or Path(sdk) / "build-tools/35.0.0"
    for name in ("CINEJOY_KEYSTORE", "CINEJOY_STORE_PASSWORD", "CINEJOY_KEY_ALIAS", "CINEJOY_KEY_PASSWORD"):
        if not os.environ.get(name):
            parser.error(f"Set {name} before signing.")

    windows = os.name == "nt"

    def run(name, *arguments):
        suffix = (".bat" if name == "apksigner" else ".exe") if windows else ""
        return subprocess.check_output([str(tools / (name + suffix)), *map(str, arguments)], text=True)

    def certificates(apk):
        text = run("apksigner", "verify", "--print-certs", apk)
        return re.findall(r"Signer #\d+ certificate SHA-256 digest: (\w+)", text)

    original = args.universal_apk
    certs = certificates(original)
    if len(certs) != 1:
        parser.error("Expected a single signer on the universal APK.")
    verify_packaging(original)
    badging = run("aapt", "dump", "badging", original)
    package = next(line for line in badging.splitlines() if line.startswith("package:"))
    version = re.search(r"versionName='([0-9]+\.[0-9]+\.[0-9]+)'", package)
    if not version:
        parser.error("The universal APK must have a release version such as 3.0.6.")
    version = version[1]
    subprocess.run(
        [sys.executable, ROOT / "tools/verify_native.py", original], check=True
    )

    args.out_dir.mkdir(parents=True, exist_ok=True)
    with ZipFile(original) as base, TemporaryDirectory() as temp:
        temp = Path(temp)
        outputs = []
        for abi in ABIS:
            library = f"lib/{abi}/libcinejoy_core.so"
            with ZipFile(temp / "unsigned.apk", "w") as dst:
                for item in base.infolist():
                    if is_jar_signature(item.filename):
                        continue
                    if item.filename.startswith("lib/") and item.filename != library:
                        continue
                    dst.writestr(item.filename, base.read(item), compress_type=item.compress_type)
            run("zipalign", "-f", "-P", 16, 4, temp / "unsigned.apk", temp / "aligned.apk")
            apk = temp / f"CineJoy-{version}-{abi}.apk"
            run("apksigner", "sign", "--v4-signing-enabled", "false",
                "--ks", os.environ["CINEJOY_KEYSTORE"],
                "--ks-key-alias", os.environ["CINEJOY_KEY_ALIAS"],
                "--ks-pass", "env:CINEJOY_STORE_PASSWORD",
                "--key-pass", "env:CINEJOY_KEY_PASSWORD",
                "--out", apk, temp / "aligned.apk")
            run("zipalign", "-c", "-P", 16, 4, apk)
            verify_packaging(apk)
            assert certificates(apk) == certs, f"{abi}: signing identity changed"
            split_badging = run("aapt", "dump", "badging", apk).splitlines()
            assert package == split_badging[0] and f"native-code: '{abi}'" in split_badging
            with ZipFile(apk) as filtered:
                assert filtered.testzip() is None
                assert {n for n in filtered.namelist() if n.startswith("lib/")} == {library}
                expected_payload = {
                    n for n in base.namelist()
                    if not is_jar_signature(n) and (not n.startswith("lib/") or n == library)
                }
                assert {n for n in filtered.namelist() if not is_jar_signature(n)} == expected_payload
                for name in expected_payload:
                    assert filtered.read(name) == base.read(name), f"{abi}: payload changed at {name}"
            native = temp / f"CineJoy-{version}-native-{abi}.zip"
            with ZipFile(native, "w", ZIP_DEFLATED) as dst:
                dst.writestr(library, base.read(library), compress_type=ZIP_STORED)
                dst.write(ROOT / "LICENSE", "LICENSE")
                dst.write(ROOT / "THIRD_PARTY_NOTICES.md", "THIRD_PARTY_NOTICES.md")
                for name in sorted(base.namelist()):
                    if name.startswith("assets/rust-licenses/") and not name.endswith("/"):
                        dst.writestr(name.removeprefix("assets/"), base.read(name))
                dst.writestr("README.txt", f"CineJoy {version} Rust JNI library for {abi}.\n"
                             "This archive is for Android app developers. Install the APK to use the app.\n")
            with ZipFile(native) as archive:
                assert archive.testzip() is None and archive.read(library) == base.read(library)
            outputs.extend((apk, native))
            print(f"Verified {abi} APK and Rust library archive")

        checksums = []
        for file in outputs:
            data = file.read_bytes()
            (args.out_dir / file.name).write_bytes(data)
            checksums.append(f"{hashlib.sha256(data).hexdigest()}  {file.name}")
        (args.out_dir / "SHA256SUMS.txt").write_text("\n".join(checksums) + "\n")


if __name__ == "__main__":
    main()
