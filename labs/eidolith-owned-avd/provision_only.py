# SPDX-License-Identifier: Apache-2.0
"""Non-booting test of the OEM avdmanager with a private staging SDK."""
import json
import os
from pathlib import Path
import secrets
import shutil
import subprocess
import sys
from tempfile import TemporaryDirectory

from stage_sdk import stage_archive
from installed_inventory import verify_installed

IMAGE="official-api35-default-x86_64-r02.zip"
CLI="official-commandlinetools-linux-15859902.zip"
EMULATOR="official-emulator-linux_x64-16970787.zip"


def read_ini(p):
    if not p.is_file() or p.is_symlink() or p.stat().st_size >= 16384:
        raise ValueError("ini shape")
    result={}
    for line in p.read_text().splitlines():
        if not line or line.startswith("#"):
            continue
        k,v=line.split("=",1)
        k=k.strip(); v=v.strip()
        if k in result:
            raise ValueError("duplicate ini key")
        result[k]=v
    return result


def provision(src, root, registered):
    with TemporaryDirectory(prefix="eid-avd-local-provision.", dir=root) as t:
        parent=Path(t)
        for n in ("sdk","home","prefs","tmp","unpack"):
            (parent/n).mkdir(mode=0o700)
        sdk=parent/"sdk"
        avds=parent/"prefs/avd"
        avds.mkdir(mode=0o700)
        packages=sdk/"system-images/android-35/default"
        packages.mkdir(mode=0o700,parents=True)
        # Real local package, exact zip. No fabricated package.xml or userdata.img.
        assert stage_archive(src/IMAGE,packages,IMAGE)==24
        unpack=parent/"unpack"
        assert stage_archive(src/CLI,unpack,CLI)==141
        cli_dir=sdk/"cmdline-tools"
        cli_dir.mkdir(mode=0o700)
        (unpack/"cmdline-tools").rename(cli_dir/"22.0")
        manager=cli_dir/"22.0/bin/avdmanager"
        assert manager.resolve()==manager and manager.is_file() and os.access(manager,os.X_OK)
        # A separate registered installation has already been verified against
        # Google's sealed download. Never synthesize or edit package.xml here.
        before=verify_installed(registered,src/EMULATOR)
        if before!=((37,3,10),398):
            raise ValueError("installed package receipt")
        print("AVD_STOCK_SDK_PAYLOAD_PASS",before[1],flush=True)
        shutil.copytree(registered,sdk/"emulator",symlinks=True)
        if verify_installed(sdk/"emulator",src/EMULATOR)!=before:
            raise ValueError("private package differs")
        print("AVD_PRIVATE_SDK_PAYLOAD_PASS",before[1],flush=True)
        assert not (sdk/"platform-tools/adb").exists()
        name="eidolith-"+secrets.token_hex(12)
        avd=avds/(name+".avd")
        env={"PATH":"/usr/bin:/bin","LC_ALL":"C","HOME":str(parent/"home"),
             "ANDROID_HOME":str(sdk),"ANDROID_SDK_ROOT":str(sdk),
             "ANDROID_USER_HOME":str(parent/"prefs"),
             "ANDROID_EMULATOR_HOME":str(parent/"prefs"),"ANDROID_AVD_HOME":str(avds),
             "TMPDIR":str(parent/"tmp")}
        cmd=(str(manager),"create","avd","-n",name,"-k","system-images;android-35;default;x86_64","-d","pixel_7","-p",str(avd))
        try:
            run=subprocess.run(cmd,cwd=parent,env=env,input=b"no\n",capture_output=True,timeout=45)
        except subprocess.TimeoutExpired:
            raise SystemExit("AVD_PROVISION_TIMEOUT: no emulator or ADB")
        print("AVDMANAGER_RC",run.returncode)
        if run.returncode:
            detail=run.stderr+run.stdout
            category="EMULATOR_DEPENDENCY" if b'"emulator" package must be installed' in detail else (
                "IMAGE_METADATA" if b'Could not load devices' in detail else "CLI_NONPASS")
            raise SystemExit("AVD_PROVISION_"+category)
        ini=read_ini(avds/(name+".ini"))
        cfg=read_ini(avd/"config.ini")
        assert avd.resolve()==avd and ini.get("path")==str(avd),ini
        relative=ini.get("path.rel")
        if relative is not None:
            assert relative=="avd/"+avd.name and (parent/"prefs"/relative).resolve()==avd
        assert ini.get("target")=="android-35",ini
        assert cfg.get("abi.type")=="x86_64" and cfg.get("hw.cpu.arch")=="x86_64" and cfg.get("tag.id")=="default",cfg
        images=cfg.get("image.sysdir.1")
        assert images and not Path(images).is_absolute() and ".." not in Path(images).parts,cfg
        assert (sdk/images).resolve()==packages/"x86_64"
        keys=("abi.type","hw.cpu.arch","tag.id","image.sysdir.1","hw.device.name","hw.lcd.width","hw.lcd.height","hw.lcd.density")
        summary={"tool":"cmdline-tools 22.0 build 15859902","target":ini["target"],
                 "official_local_avd":True,"path_rel":relative is not None,
                 "config":{k:cfg.get(k) for k in keys},"emulator_booted":False,"adb_started":False}
        print(json.dumps(summary,sort_keys=True))


if __name__=="__main__":
    if not __debug__ or len(sys.argv)!=4:
        raise SystemExit("expected archives, private temp parent, and registered package")
    src,root,registered=(Path(arg).resolve(strict=True) for arg in sys.argv[1:])
    if registered != Path("/usr/local/lib/android/sdk/emulator"):
        raise SystemExit("expected standard GitHub-hosted SDK")
    if not src.is_dir() or not root.is_dir() or root.stat().st_uid!=os.getuid() or (root.stat().st_mode&0o777)!=0o700:
        raise SystemExit("unexpected work directories")
    try:
        provision(src,root,registered)
    except (OSError,ValueError,AssertionError):
        raise SystemExit("AVD_PROVISION_SCOPE_OR_ARCHIVE_NONPASS")
