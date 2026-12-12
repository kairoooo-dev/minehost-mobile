#!/usr/bin/env python3
"""Fetch Android/aarch64 OpenJDK runtimes used by MineHost.

The runtime archives are loaded from AngelAuraMC's Android (bionic) OpenJDK
builds. Each archive is verified against its published SHA-256 before we
extract libjvm.so into jniLibs. The remaining runtime is packaged as an asset
and extracted on-device because HotSpot derives java.home from libjvm's path.

Run automatically by Gradle's prepareRuntimes task.
"""
from __future__ import annotations

import hashlib
import os
import shutil
import sys
import tarfile
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "app" / "src" / "main" / "assets" / "runtimes"
JNI = ROOT / "app" / "src" / "main" / "jniLibs" / "arm64-v8a"

RUNTIMES = {
    8: (
        "https://github.com/AngelAuraMC/angelauramc-openjdk-build/releases/download/download_jre8/jre8-android-arm64.tar.xz",
        "9a59124d9791957d55c68be664ab76831f336cf2e1e1cd4414220c6fdbf0e06d",
    ),
    17: (
        "https://github.com/AngelAuraMC/angelauramc-openjdk-build/releases/download/download_jre17/jre17-android-arm64.tar.xz",
        "e162c860fe05ee4a4e4af7606437419879f6c748386a7b09fa77d10db6a64091",
    ),
    21: (
        "https://github.com/AngelAuraMC/angelauramc-openjdk-build/releases/download/download_jre21/jre21-android-arm64.tar.xz",
        "8d41ec401ee59f7722df60ed991f81ad146e130452804bfdd8a05d3436f7bbfe",
    ),
    25: (
        "https://github.com/AngelAuraMC/angelauramc-openjdk-build/releases/download/download_jre25/jre25-android-arm64.tar.xz",
        "d3eb7afe2240c26728a1bb440502c5f18ac3883e932d202dd7f0c9bcbbce4c37",
    ),
}

# JRE25 is linked against the NDK's shared libc++; it must travel in jniLibs.
NDK_VERSION = "27.2.12479018"


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def download(url: str, destination: Path, expected: str) -> None:
    if destination.exists() and sha256(destination) == expected:
        print(f"  cached {destination.name}")
        return
    destination.parent.mkdir(parents=True, exist_ok=True)
    tmp = destination.with_suffix(destination.suffix + ".part")
    print(f"  downloading {url}")
    request = urllib.request.Request(url, headers={"User-Agent": "MineHost-Build/1.0"})
    with urllib.request.urlopen(request, timeout=300) as response, tmp.open("wb") as out:
        shutil.copyfileobj(response, out, length=1 << 20)
    actual = sha256(tmp)
    if actual != expected:
        tmp.unlink(missing_ok=True)
        raise SystemExit(f"SHA-256 mismatch for {destination.name}: {actual} != {expected}")
    tmp.replace(destination)


def extract_libjvm(archive: Path, major: int, destination: Path) -> None:
    with tarfile.open(archive, "r:xz") as tar:
        member = next(
            (
                m
                for m in tar.getmembers()
                if m.name.rstrip("/").endswith("/server/libjvm.so")
                or m.name.rstrip("/").endswith("libjvm.so")
            ),
            None,
        )
        if member is None:
            raise SystemExit(f"libjvm.so not found in {archive.name}")
        source = tar.extractfile(member)
        if source is None:
            raise SystemExit(f"libjvm.so is not a regular file in {archive.name}")
        destination.parent.mkdir(parents=True, exist_ok=True)
        with destination.open("wb") as stream:
            shutil.copyfileobj(source, stream, length=1 << 20)


def find_ndk_libcxx() -> Path:
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not sdk:
        local = ROOT / "local.properties"
        if local.exists():
            for line in local.read_text(encoding="utf-8").splitlines():
                if line.startswith("sdk.dir="):
                    sdk = line.split("=", 1)[1].replace("\\\\", "\\")
    if not sdk:
        raise SystemExit("ANDROID_HOME / sdk.dir is required for libc++_shared.so")
    ndk = Path(sdk) / "ndk" / NDK_VERSION
    candidates = list(ndk.glob("toolchains/llvm/prebuilt/*/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so"))
    if not candidates:
        raise SystemExit(f"libc++_shared.so not found under {ndk}")
    return candidates[0]


def main() -> int:
    print("Preparing Android OpenJDK runtimes...")
    ASSETS.mkdir(parents=True, exist_ok=True)
    JNI.mkdir(parents=True, exist_ok=True)
    for major, (url, expected) in RUNTIMES.items():
        asset = ASSETS / f"jre{major}-android-arm64.tar.xz"
        lib = JNI / f"libjvm{major}.so"
        if asset.exists() and lib.exists() and sha256(asset) == expected:
            print(f"Java {major}: up to date")
            continue
        download(url, asset, expected)
        extract_libjvm(asset, major, lib)
        print(f"Java {major}: libjvm={lib.stat().st_size // (1 << 20)}MB")

    libcxx = JNI / "libc++_shared.so"
    shutil.copyfile(find_ndk_libcxx(), libcxx)
    print(f"libc++_shared: {libcxx.stat().st_size // (1 << 20)}MB")
    return 0


if __name__ == "__main__":
    sys.exit(main())
