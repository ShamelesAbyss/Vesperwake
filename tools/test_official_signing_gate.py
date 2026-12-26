#!/usr/bin/env python3
"""Credential-free local checks of the exact reviewed signing wrapper. No APK or key is real."""
import base64
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import zipfile

PIN="4a7206a2417cbe0369b512351d5523f12bd4766003e2646587770a4438b3b47f"
PROJECT="com.shamelessabyss.vesperwake"
APK="Vesperwake-v0.0.1-android.apk"
DUMMY=b"VESPER-SIGNING-TEST-ONLY-NOT-A-KEY"
ENV_KEYS=("VESPERWAKE_KEYSTORE_BASE64","VESPERWAKE_STORE_PASSWORD",
          "VESPERWAKE_KEY_PASSWORD","VESPERWAKE_KEY_ALIAS")

MOCK=r'''#!/usr/bin/env python3
import os,sys
from pathlib import Path
import shutil
tool=Path(sys.argv[0]).name
args=sys.argv[1:]
case=os.environ["SIGNING_TEST_CASE"]
with open(os.environ["SIGNING_TEST_CALLS"],"a") as log:
    print(tool+":"+args[0],file=log)  # do not record arguments or password values
if tool=="zipalign":
    if args[0]=="-f": shutil.copyfile(args[-2],args[-1])
    elif args[0]=="-c": assert Path(args[-1]).is_file()
    else: sys.exit(98)
elif tool=="apksigner":
    if args[0]=="sign":
        assert args[args.index("--ks-type")+1]=="PKCS12"
        assert args[args.index("--ks-key-alias")+1]=="vesperwake-release"
        assert args[args.index("--ks-pass")+1]=="env:VESPERWAKE_STORE_PASSWORD"
        assert args[args.index("--key-pass")+1]=="env:VESPERWAKE_KEY_PASSWORD"
        assert os.environ["VESPERWAKE_STORE_PASSWORD"]=="dummy-store-test-only"
        assert os.environ["VESPERWAKE_KEY_PASSWORD"]=="dummy-key-test-only"
        assert "VESPERWAKE_KEYSTORE_BASE64" not in os.environ
        assert Path(args[args.index("--ks")+1]).read_bytes()==b"VESPER-SIGNING-TEST-ONLY-NOT-A-KEY"
        if case=="signer_failure": sys.exit(5)
        shutil.copyfile(args[-1],args[args.index("--out")+1])
    elif args[0]=="verify":
        assert all(key not in os.environ for key in ["VESPERWAKE_KEYSTORE_BASE64","VESPERWAKE_STORE_PASSWORD",
                                                    "VESPERWAKE_KEY_PASSWORD","VESPERWAKE_KEY_ALIAS"])
        assert "-certs" not in args
        assert "--print-certs" in args
        prefix="Android Debug" if case=="debug_identity" else "Synthetic test certificate"
        digest="7"*64 if case=="wrong_pin" else "4a7206a2417cbe0369b512351d5523f12bd4766003e2646587770a4438b3b47f"
        if case=="superseded_pin": digest="229a11de29138dc68d5f974153c34fdc4ab8f7e6b6f71baf88cef7acd1a187e0"
        print("Signer #1 certificate DN: CN="+prefix)
        print("Signer #1 certificate SHA-256 digest: "+digest)
    else: sys.exit(98)
elif tool=="aapt":
    assert args[0]=="dump" and args[1] in ("badging","xmltree")
    if args[1]=="badging":
        version="0.0.16" if case=="wrong_version" else "0.0.1"
        code="2" if case=="wrong_code" else "1"
        print(f"package: name='com.shamelessabyss.vesperwake' versionCode='{code}' versionName='{version}'")
    else:
        print("\n".join(['  E: manifest (line=2)', '    E: application (line=17)', '      E: activity (line=26)', '        A: android:name(0x01010003)="com.shamelessabyss.vesperwake.MainActivity"', '        A: android:exported(0x01010010)=(type 0x12)0xffffffff', '        E: intent-filter (line=31)', '          E: action (line=32)', '            A: android:name(0x01010003)="android.intent.action.MAIN"', '          E: category (line=34)', '            A: android:name(0x01010003)="android.intent.category.LAUNCHER"']))
else: sys.exit(97)
'''


def run(script:Path,case:str):
    verifier=Path(__file__).with_name("verify_apk.py")
    with tempfile.TemporaryDirectory(prefix="vw-signer-test-") as directory:
        root=Path(directory)
        sdk_tools=root/"sdk"/"build-tools"/"35.0.0"
        repo_tools=root/"fixture-repo"/"tools"
        output=root/"output"
        runner=root/"runner"
        for folder in (sdk_tools,repo_tools,runner,output):
            folder.mkdir(parents=True)
        for name in ("zipalign","aapt","apksigner"):
            shim=sdk_tools/name
            shim.write_text(MOCK)
            shim.chmod(0o700)
        signing=repo_tools/"sign_official_apk.sh"
        shutil.copyfile(script,signing)
        shutil.copyfile(verifier,repo_tools/verifier.name)

        source=root/"not-an-android-apk.zip"
        with zipfile.ZipFile(source,"w") as archive:
            archive.writestr("AndroidManifest.xml","not an Android manifest")
            archive.writestr("classes.dex","not Android code")
        input_digest=hashlib.sha256(source.read_bytes()).hexdigest()
        env={
            "PATH":"/usr/local/bin:/usr/bin:/bin",
            "ANDROID_HOME":str(root/"sdk"),
            "RUNNER_TEMP":str(runner),
            "HOME":str(root),
            "GITHUB_REPOSITORY":"ShamelesAbyss/Vesperwake",
            "GITHUB_REF":"refs/heads/main",
            "GITHUB_EVENT_NAME":"workflow_dispatch",
            "VESPERWAKE_KEYSTORE_BASE64":base64.b64encode(DUMMY).decode("ascii"),
            "VESPERWAKE_STORE_PASSWORD":"dummy-store-test-only",
            "VESPERWAKE_KEY_PASSWORD":"dummy-key-test-only",
            "VESPERWAKE_KEY_ALIAS":"vesperwake-release",
            "SIGNING_TEST_CASE":case,
            "SIGNING_TEST_CALLS":str(root/"calls"),
        }
        if case=="wrong_repo": env["GITHUB_REPOSITORY"]="other/fixture"
        if case=="wrong_ref": env["GITHUB_REF"]="refs/heads/review"
        if case=="wrong_event": env["GITHUB_EVENT_NAME"]="pull_request"
        if case=="missing_secret": del env["VESPERWAKE_STORE_PASSWORD"]
        if case=="wrong_alias": env["VESPERWAKE_KEY_ALIAS"]="test-only-wrong-alias"
        if case=="bad_encoding": env["VESPERWAKE_KEYSTORE_BASE64"]="###not-base64###"
        key="VESPERWAKE_KEYSTORE_BASE64"
        if case=="windows_outer_bom": env[key]="\ufeff"+env[key]+"\ufeff\r\n"
        if case=="wrapped_base64": env[key]=" \t"+env[key][:12]+"\r\n"+env[key][12:]+"\n"
        if case=="interior_bom": env[key]=env[key][:12]+"\ufeff"+env[key][12:]
        if case=="excess_padding": env[key]+="="
        if case=="whitespace_only": env[key]=" \t\r\n"
        report=subprocess.run(["/usr/bin/bash",signing,source,output],env=env,check=False,
            text=True,capture_output=True,timeout=10)
        called=(root/"calls").read_text().splitlines() if (root/"calls").exists() else []
        combined=report.stdout+report.stderr
        assert not list(runner.iterdir()), (case,"fixture signing residue")
        assert hashlib.sha256(source.read_bytes()).hexdigest()==input_digest
        assert all(value not in combined for value in
            (DUMMY.decode("ascii"),base64.b64encode(DUMMY).decode("ascii"),
             "dummy-store-test-only","dummy-key-test-only")), (case,"dummy key or password logged")
        if case in ("expected","windows_outer_bom","wrapped_base64"):
            assert report.returncode==0,(report.returncode,combined)
            qualification=json.loads((output/"APK-QUALIFICATION.json").read_text())
            assert qualification["certificate_sha256"]==PIN and qualification["version_name"]=="0.0.1"
            assert qualification["installation_verified_by_this_check"] is False
            assert qualification["package"]==PROJECT and qualification["distribution"]=="release"
            assert (output/APK).read_bytes()==source.read_bytes()  # mock signer made no real Android APK
            sums=(output/"SHA256SUMS.txt").read_text().splitlines()
            assert sums==[f"{hashlib.sha256((output/name).read_bytes()).hexdigest()}  {name}"
                         for name in (APK,"APK-QUALIFICATION.json")]
        else:
            assert report.returncode!=0,(case,combined)
            assert not (output/"SHA256SUMS.txt").exists()
            if case in ("wrong_repo","wrong_ref","wrong_event","missing_secret","wrong_alias","bad_encoding",
                        "interior_bom","excess_padding","whitespace_only"):
                assert not called and not list(output.iterdir()),(case,called)
            else:
                assert "apksigner:sign" in called,(case,called)
        print(f"mock {case}: expected decision; private temporary files cleaned")


def main():
    if len(sys.argv)!=2:
        raise SystemExit("Usage: test_official_signing_gate.py PATH_TO_REVIEWED_SIGNING_SCRIPT")
    script=Path(sys.argv[1]).resolve(strict=True)
    cases=("wrong_repo","wrong_ref","wrong_event","missing_secret","wrong_alias","bad_encoding",
           "interior_bom","excess_padding","whitespace_only","windows_outer_bom","wrapped_base64",
           "signer_failure","wrong_pin","superseded_pin","debug_identity","wrong_version","wrong_code","expected")
    for case in cases:
        run(script,case)
    print(f"OFFICIAL_SIGNING_MOCK_PASS: {len(cases)} isolated checks, synthetic only; no owner key, actual signing, device, or release")


if __name__=="__main__":
    main()
