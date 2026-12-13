"""Build HomeStream as a standalone Windows app, its installer, or install it here.

    uv run python packaging/build.py              build into dist/HomeMediaServer/
    uv run python packaging/build.py --installer  build, then make the installer
                                                  dist/HomeStream-Setup-<version>.exe
                                                  (needs Inno Setup 6)
    uv run python packaging/build.py --install    build, copy to %LOCALAPPDATA%\\Programs,
                                                  and add Desktop + Start menu shortcuts
    uv run python packaging/build.py --uninstall  remove what --install added

The result needs neither uv nor Python: PyInstaller bundles the interpreter.
Settings in %APPDATA%\\HomeMediaServer are kept on uninstall.
"""

from __future__ import annotations

import argparse
import os
import shutil
import subprocess
import sys
from pathlib import Path

import psutil

ROOT = Path(__file__).resolve().parent.parent
BUILD_DIR = ROOT / "build"
DIST_DIR = ROOT / "dist"
APP_NAME = "HomeStream"
# The app was first called Home Media Server. The program file and its folders keep that name,
# so an installed copy, "Start with Windows" and the firewall rule carry over when it updates.
EXE_NAME = "HomeMediaServer"
OLD_SHORTCUT = "Home Media Server.lnk"
INSTALL_DIR = Path(os.environ.get("LOCALAPPDATA", Path.home())) / "Programs" / EXE_NAME
SHORTCUT = f"{APP_NAME}.lnk"
INSTALLER_SCRIPT = ROOT / "packaging" / "installer.iss"


def make_ico() -> Path:
    from mediaserver.icon import save_ico

    BUILD_DIR.mkdir(exist_ok=True)
    path = BUILD_DIR / "app.ico"
    save_ico(path)
    return path


def make_version_file() -> Path:
    """What Windows shows for the program file: its name in Task Manager and the firewall prompt."""
    from mediaserver import __version__

    numbers = tuple(int(n) for n in (__version__.split(".") + ["0"] * 4)[:4])
    strings = {"FileDescription": APP_NAME, "ProductName": APP_NAME, "FileVersion": __version__,
               "ProductVersion": __version__, "InternalName": EXE_NAME, "OriginalFilename": f"{EXE_NAME}.exe"}
    table = ", ".join(f"StringStruct({k!r}, {v!r})" for k, v in strings.items())
    path = BUILD_DIR / "version.txt"
    path.write_text(
        f"VSVersionInfo(ffi=FixedFileInfo(filevers={numbers}, prodvers={numbers}, mask=0x3f, flags=0x0, "
        "OS=0x40004, fileType=0x1, subtype=0x0, date=(0, 0)), "
        f"kids=[StringFileInfo([StringTable('040904B0', [{table}])]), "
        "VarFileInfo([VarStruct('Translation', [1033, 1200])])])\n", encoding="utf-8")
    return path


def build() -> Path:
    import PyInstaller.__main__

    icon = make_ico()
    web = ROOT / "src" / "mediaserver" / "web"
    PyInstaller.__main__.run([
        str(ROOT / "packaging" / "launcher.py"),
        "--name", EXE_NAME,
        "--windowed",            # no console window
        "--noconfirm", "--clean",
        "--icon", str(icon),
        "--version-file", str(make_version_file()),
        "--add-data", f"{web}{os.pathsep}mediaserver/web",
        "--collect-submodules", "mediaserver",
        "--hidden-import", "pystray._win32",
        "--distpath", str(DIST_DIR),
        "--workpath", str(BUILD_DIR / "pyinstaller"),
        "--specpath", str(BUILD_DIR),
    ])
    out = DIST_DIR / EXE_NAME
    print(f"\nBuilt {out / (EXE_NAME + '.exe')}")
    return out


def find_iscc() -> Path | None:
    """Inno Setup's compiler: on PATH, or where its installer puts it."""
    if found := shutil.which("ISCC"):
        return Path(found)
    places = [(os.environ.get("LOCALAPPDATA"), "Programs"), (os.environ.get("ProgramFiles(x86)"), ""),
              (os.environ.get("ProgramFiles"), "")]
    for base, sub in places:
        if base and (path := Path(base) / sub / "Inno Setup 6" / "ISCC.exe").is_file():
            return path
    return None


def make_installer(built: Path) -> Path:
    from mediaserver import __version__

    iscc = find_iscc()
    if iscc is None:
        raise SystemExit("--installer needs Inno Setup 6 (https://jrsoftware.org/isinfo.php), "
                         "for example: winget install JRSoftware.InnoSetup")
    subprocess.run([str(iscc), "/Q",
                    f"/DAppVersion={__version__}",
                    f"/DAppFiles={built}",
                    f"/DIconFile={BUILD_DIR / 'app.ico'}",
                    f"/DOutputDir={DIST_DIR}",
                    str(INSTALLER_SCRIPT)], check=True)
    out = DIST_DIR / f"{APP_NAME}-Setup-{__version__}.exe"
    print(f"Built {out}")
    return out


def running_from(folder: Path) -> list[psutil.Process]:
    found = []
    for proc in psutil.process_iter(["exe"]):
        exe = proc.info.get("exe")
        if exe and Path(exe).resolve().is_relative_to(folder.resolve()):
            found.append(proc)
    return found


def stop_running_copy() -> None:
    """End an installed copy so its files can be replaced (a hard stop, like Task Manager)."""
    procs = running_from(INSTALL_DIR)
    if not procs:
        return
    print(f"Stopping the running {APP_NAME}...")
    for proc in procs:
        proc.kill()
    psutil.wait_procs(procs, timeout=10)


def _powershell(script: str) -> None:
    result = subprocess.run(["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script],
                            check=True, capture_output=True, text=True,
                            creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
    if result.stdout.strip():
        print(result.stdout.strip())


def _ps_quote(value: str | Path) -> str:
    return "'" + str(value).replace("'", "''") + "'"


def create_shortcuts(exe: Path) -> None:
    # GetFolderPath follows a Desktop that OneDrive has moved.
    _powershell(f"""
        $shell = New-Object -ComObject WScript.Shell
        foreach ($dir in @([Environment]::GetFolderPath('Desktop'), [Environment]::GetFolderPath('Programs'))) {{
            Remove-Item -LiteralPath (Join-Path $dir {_ps_quote(OLD_SHORTCUT)}) -ErrorAction SilentlyContinue
            $lnk = $shell.CreateShortcut((Join-Path $dir {_ps_quote(SHORTCUT)}))
            $lnk.TargetPath = {_ps_quote(exe)}
            $lnk.WorkingDirectory = {_ps_quote(exe.parent)}
            $lnk.IconLocation = {_ps_quote(str(exe) + ",0")}
            $lnk.Description = 'Share folders with VLC, Nova or Kodi on your TV'
            $lnk.Save()
            Write-Output "Shortcut: $(Join-Path $dir {_ps_quote(SHORTCUT)})"
        }}
    """)


def remove_shortcuts() -> None:
    _powershell(f"""
        foreach ($dir in @([Environment]::GetFolderPath('Desktop'), [Environment]::GetFolderPath('Programs'))) {{
            Remove-Item -LiteralPath (Join-Path $dir {_ps_quote(SHORTCUT)}) -ErrorAction SilentlyContinue
            Remove-Item -LiteralPath (Join-Path $dir {_ps_quote(OLD_SHORTCUT)}) -ErrorAction SilentlyContinue
        }}
    """)


def install(built: Path) -> None:
    stop_running_copy()
    if INSTALL_DIR.exists():
        shutil.rmtree(INSTALL_DIR)
    shutil.copytree(built, INSTALL_DIR)
    exe = INSTALL_DIR / f"{EXE_NAME}.exe"
    create_shortcuts(exe)
    print(f"Installed {exe}")


def uninstall() -> None:
    from mediaserver import autostart

    stop_running_copy()
    remove_shortcuts()
    if _run_key_points_into(INSTALL_DIR):  # "Start with Windows" was on for this copy
        autostart.set_enabled(False)
    shutil.rmtree(INSTALL_DIR, ignore_errors=True)
    print(f"Removed {INSTALL_DIR} and its shortcuts. Settings in %APPDATA%\\HomeMediaServer were kept.")


def _run_key_points_into(folder: Path) -> bool:
    import winreg

    from mediaserver import APP_ID
    from mediaserver.autostart import RUN_KEY

    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY) as key:
            value = winreg.QueryValueEx(key, APP_ID)[0]
    except OSError:
        return False
    return str(folder).lower() in str(value).lower()


def main() -> int:
    if sys.platform != "win32":
        print("This builds a Windows app; run it on Windows.")
        return 1
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    group = parser.add_mutually_exclusive_group()
    group.add_argument("--install", action="store_true", help="build, install and add shortcuts")
    group.add_argument("--uninstall", action="store_true", help="remove what --install added")
    group.add_argument("--installer", action="store_true",
                       help="build, then make dist/HomeStream-Setup-<version>.exe (needs Inno Setup 6)")
    args = parser.parse_args()
    if args.uninstall:
        uninstall()
        return 0
    built = build()
    if args.install:
        install(built)
    elif args.installer:
        make_installer(built)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
