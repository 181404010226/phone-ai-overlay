"""Zero-Gradle native Android APK builder for Phone AI Overlay.

Auto-discovers JDK 17 (via JAVA_HOME / PATH) and Android SDK (via ANDROID_SDK_ROOT / ANDROID_HOME),
generates a local debug keystore on first run (never committed to git), compiles, dexes, zipaligns,
and signs the APK with V2+V3 schemes.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

ROOT_DIR = Path(__file__).resolve().parent.parent
APP_DIR = ROOT_DIR / "android"
GATEWAY_DIR = ROOT_DIR / "gateway"
BUILD_DIR = ROOT_DIR / "build_apk"
DIST_DIR = ROOT_DIR / "dist"

VERSION_CODE = 7
VERSION_NAME = "1.4.2"


def find_jdk_bin(explicit: str | None = None) -> Path:
    candidates: list[Path] = []
    if explicit:
        candidates.append(Path(explicit))
    for env_key in ("JAVA_HOME", "JDK_HOME"):
        val = os.environ.get(env_key, "").strip()
        if val:
            candidates.append(Path(val) / "bin")
    javac_path = shutil.which("javac")
    if javac_path:
        candidates.append(Path(javac_path).resolve().parent)
    candidates.extend([
        Path(r"D:\Java\MicrosoftJDK17\bin"),
        Path(r"C:\Program Files\Microsoft\jdk-17\bin"),
        Path(r"C:\Program Files\Eclipse Adoptium\jdk-17\bin"),
    ])
    for c in candidates:
        if (c / "javac.exe").is_file() or (c / "javac").is_file():
            return c
    raise SystemExit("JDK 17+ not found. Set JAVA_HOME or pass --jdk-bin <path>.")


def find_android_sdk(explicit: str | None = None) -> Path:
    candidates: list[Path] = []
    if explicit:
        candidates.append(Path(explicit))
    for env_key in ("ANDROID_SDK_ROOT", "ANDROID_HOME"):
        val = os.environ.get(env_key, "").strip()
        if val:
            candidates.append(Path(val))
    local_app = os.environ.get("LOCALAPPDATA", "")
    if local_app:
        candidates.append(Path(local_app) / "Android" / "Sdk")
    candidates.extend([
        Path.home() / "Android" / "Sdk",
        Path(r"D:\Android\Sdk"),
        Path(r"C:\Android\Sdk"),
    ])
    for c in candidates:
        if (c / "platforms").is_dir() and (c / "build-tools").is_dir():
            return c
    raise SystemExit("Android SDK not found. Set ANDROID_SDK_ROOT or pass --android-sdk <path>.")


def pick_latest_subdir(parent: Path, prefix: str = "") -> Path:
    dirs = [d for d in parent.iterdir() if d.is_dir() and d.name.startswith(prefix)]
    if not dirs:
        raise SystemExit(f"No matching directory in {parent} (prefix={prefix!r})")
    return sorted(dirs, key=lambda p: p.name)[-1]


def run(cmd: list[str], jdk_bin: Path, cwd: Path | None = None) -> None:
    print(">>", " ".join(str(x) for x in cmd), flush=True)
    env = os.environ.copy()
    env["JAVA_HOME"] = str(jdk_bin.parent)
    env["PATH"] = f"{jdk_bin}{os.pathsep}{env.get('PATH', '')}"
    proc = subprocess.run(
        cmd,
        cwd=str(cwd or APP_DIR),
        env=env,
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
    )
    if proc.stdout:
        print(proc.stdout.strip())
    if proc.returncode != 0:
        if proc.stderr:
            print("STDERR:", proc.stderr.strip(), file=sys.stderr)
        raise SystemExit(f"Command failed (rc={proc.returncode}): {cmd[0]}")


def tool_exe(directory: Path, name: str) -> str:
    if os.name == "nt":
        for ext in (".exe", ".bat", ".cmd", ""):
            p = directory / f"{name}{ext}"
            if p.is_file():
                return str(p)
    p = directory / name
    if p.is_file():
        return str(p)
    raise SystemExit(f"Required tool {name!r} not found in {directory}")


def main() -> None:
    parser = argparse.ArgumentParser(description="Zero-Gradle APK builder for Phone AI Overlay")
    parser.add_argument("--jdk-bin", default=None, help="Path to JDK bin directory")
    parser.add_argument("--android-sdk", default=None, help="Path to Android SDK directory")
    parser.add_argument("--keystore", default=str(BUILD_DIR / "local_debug.jks"), help="Signing keystore path")
    parser.add_argument("--store-pass", default=os.environ.get("APK_STORE_PASS", "phoneaioverlay"))
    args = parser.parse_args()

    jdk_bin = find_jdk_bin(args.jdk_bin)
    sdk_dir = find_android_sdk(args.android_sdk)
    bt_dir = pick_latest_subdir(sdk_dir / "build-tools")
    plat_dir = pick_latest_subdir(sdk_dir / "platforms", prefix="android-")
    android_jar = plat_dir / "android.jar"
    if not android_jar.is_file():
        raise SystemExit(f"android.jar missing in {plat_dir}")

    keystore = Path(args.keystore)
    out_apk = DIST_DIR / f"PhoneAIOverlay-v{VERSION_NAME}.apk"
    latest_apk = GATEWAY_DIR / "PhoneAIOverlay-latest.apk"
    version_json = GATEWAY_DIR / "apk_version.json"

    for sub in ("res_flat", "gen", "classes", "dex"):
        d = BUILD_DIR / sub
        if d.exists():
            shutil.rmtree(d)
        d.mkdir(parents=True, exist_ok=True)
    DIST_DIR.mkdir(parents=True, exist_ok=True)

    aapt2 = tool_exe(bt_dir, "aapt2")
    javac = tool_exe(jdk_bin, "javac")
    keytool = tool_exe(jdk_bin, "keytool")
    d8 = tool_exe(bt_dir, "d8")
    zipalign = tool_exe(bt_dir, "zipalign")
    apksigner = tool_exe(bt_dir, "apksigner")

    # 1. Compile resources
    res_dir = APP_DIR / "res"
    flat_files: list[str] = []
    if res_dir.is_dir():
        for f in sorted(res_dir.rglob("*")):
            if f.is_file():
                run([aapt2, "compile", str(f), "-o", str(BUILD_DIR / "res_flat")], jdk_bin)
        flat_files = [str(p) for p in sorted((BUILD_DIR / "res_flat").glob("*.flat"))]

    # 2. Link resources + manifest + optional assets
    unaligned_apk = BUILD_DIR / "base_unaligned.apk"
    link_cmd = [
        aapt2, "link",
        "-I", str(android_jar),
        "--manifest", str(APP_DIR / "AndroidManifest.xml"),
        "--java", str(BUILD_DIR / "gen"),
        "-o", str(unaligned_apk),
        "--min-sdk-version", "26",
        "--target-sdk-version", "34",
        "--version-code", str(VERSION_CODE),
        "--version-name", VERSION_NAME,
    ]
    if (APP_DIR / "assets").is_dir():
        link_cmd.extend(["-A", str(APP_DIR / "assets")])
    link_cmd.extend(flat_files)
    run(link_cmd, jdk_bin)

    # 3. Compile Java sources
    java_files = [str(p) for p in sorted((APP_DIR / "src").rglob("*.java"))]
    gen_files = [str(p) for p in sorted((BUILD_DIR / "gen").rglob("*.java"))]
    run([
        javac,
        "-encoding", "UTF-8",
        "-source", "11", "-target", "11",
        "-classpath", str(android_jar),
        "-d", str(BUILD_DIR / "classes"),
        *(java_files + gen_files),
    ], jdk_bin)

    # 4. Dex with d8
    class_files = [str(p) for p in sorted((BUILD_DIR / "classes").rglob("*.class"))]
    d8_cmd = ["cmd.exe", "/c", d8] if (os.name == "nt" and d8.lower().endswith(".bat")) else [d8]
    run([
        *d8_cmd,
        "--min-api", "26",
        "--lib", str(android_jar),
        "--output", str(BUILD_DIR / "dex"),
        *class_files,
    ], jdk_bin)

    # 5. Pack classes.dex into APK
    dex_path = BUILD_DIR / "dex" / "classes.dex"
    assert dex_path.is_file(), "classes.dex missing!"
    with zipfile.ZipFile(unaligned_apk, "a", compression=zipfile.ZIP_DEFLATED) as zf:
        zf.write(dex_path, "classes.dex")

    # 6. Zipalign
    aligned_apk = BUILD_DIR / "aligned.apk"
    run([zipalign, "-f", "-p", "4", str(unaligned_apk), str(aligned_apk)], jdk_bin)

    # 7. Ensure local signing keystore exists
    keystore.parent.mkdir(parents=True, exist_ok=True)
    if not keystore.is_file():
        run([
            keytool, "-genkeypair", "-v",
            "-keystore", str(keystore),
            "-storepass", args.store_pass,
            "-keypass", args.store_pass,
            "-alias", "overlaykey",
            "-keyalg", "RSA", "-keysize", "2048", "-validity", "3650",
            "-dname", "CN=PhoneAIOverlay, OU=OpenSource, O=Community, L=Internet, S=Net, C=CN",
        ], jdk_bin)

    # 8. Sign & verify APK
    sign_cmd = ["cmd.exe", "/c", apksigner] if (os.name == "nt" and apksigner.lower().endswith(".bat")) else [apksigner]
    run([
        *sign_cmd, "sign",
        "--ks", str(keystore),
        "--ks-pass", f"pass:{args.store_pass}",
        "--key-pass", f"pass:{args.store_pass}",
        "--ks-key-alias", "overlaykey",
        "--out", str(out_apk),
        str(aligned_apk),
    ], jdk_bin)
    run([*sign_cmd, "verify", "--verbose", str(out_apk)], jdk_bin)

    # Copy to gateway for LAN hot-update + generate SHA256SUMS.txt
    shutil.copy2(out_apk, latest_apk)
    sha256 = hashlib.sha256(out_apk.read_bytes()).hexdigest()
    (DIST_DIR / "SHA256SUMS.txt").write_text(f"{sha256}  {out_apk.name}\n", encoding="utf-8")
    version_json.write_text(json.dumps({
        "version_code": VERSION_CODE,
        "version_name": VERSION_NAME,
        "apk_available": True,
        "apk_size": latest_apk.stat().st_size,
        "sha256": sha256,
        "changelog": "v1.4.2: Zero-timeout async job queue, auto-reconnect polling, dual general/game mode, and custom dynamic piece/synergy recommendations",
    }, ensure_ascii=False, indent=2), encoding="utf-8")

    # Sync optional icons if present
    src_icons = APP_DIR / "assets" / "icons"
    gw_icons = GATEWAY_DIR / "assets" / "icons"
    if src_icons.is_dir():
        if gw_icons.exists():
            shutil.rmtree(gw_icons)
        shutil.copytree(src_icons, gw_icons)

    print(f"APK_BUILT_OK: {out_apk} ({out_apk.stat().st_size / 1024:.1f} KB) sha256={sha256}")


if __name__ == "__main__":
    main()
