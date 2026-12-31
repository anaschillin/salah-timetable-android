"""Check the actual APK pair, including optimized code and packaged resources."""
from pathlib import Path
import os
import subprocess
import zipfile


def verify(apk: Path, *, preview: bool) -> None:
    package = "io.github.anaschillin.salah.offline.preview" if preview else "salah.timetable.com"
    aapt = Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0/aapt"
    def dump(mode, *files):
        return subprocess.check_output([aapt, "dump", mode, apk, *files], text=True)

    badging = dump("badging")
    assert f"package: name='{package}'" in badging, apk
    assert "sdkVersion:'26'" in badging and "targetSdkVersion:'36'" in badging, apk
    assert ("application-debuggable" in badging) == preview, apk
    manifest = dump("xmltree", "AndroidManifest.xml")
    for item in ("android.permission.REQUEST_INSTALL_PACKAGES", "android.permission.INTERNET",
                 "PreviewUpdateJob", "androidx.core.content.FileProvider", package + ".updates"):
        assert (item in manifest) == preview, (apk, item)
    with zipfile.ZipFile(apk) as archive:
        names = archive.namelist()
        dex = [archive.read(name) for name in names if name.startswith("classes") and name.endswith(".dex")]
        assert dex, apk
        for marker in (b"PreviewUpdater", b"PreviewUpdateJob", b"api.github.com"):
            assert any(marker in part for part in dex) == preview, (apk, marker)
        if not preview:
            assert not any("org/bouncycastle/pqc/" in path for path in names), apk
            assert not any(b"Lorg/bouncycastle/pqc/" in part for part in dex), apk
            assert not any("update_paths" in path or "preview_update" in path for path in names), apk
            mapping = Path("app/build/outputs/mapping/release/mapping.txt")
            assert mapping.stat().st_size > 0, "Missing R8 mapping"
            assert not any(line.startswith("org.bouncycastle.pqc.") for line in
                           mapping.read_text().splitlines()), "Unexpected PQC class mapping"
    print(f"Verified {package} minSdk=26 targetSdk=36, preview updater={preview}, {apk.stat().st_size} bytes")


if __name__ == "__main__":
    verify(Path("app/build/outputs/apk/debug/app-debug.apk"), preview=True)
    verify(Path("app/build/outputs/apk/release/app-release-unsigned.apk"), preview=False)
