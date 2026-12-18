#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Trusted disposable emulator runner; no raw stdout, raw files, uploads, retries of instrument."""
from enum import Enum
import hashlib
import importlib.util
from pathlib import Path
import re
import selectors
import subprocess
import sys
import time

PIN = "0f2796b93159b75cb48f09448a06dcc137018c5dfebcecdb270ab289f5183f2c"
HERE = Path(__file__).resolve().parent
PACKAGE = "com.shamelessabyss.eidolith.syntheticlayer"
TARGET = PACKAGE + "/com.shamelessabyss.vesperwake.eidolith.ExactSameRootFixtureInstrumentation"
PASS = "PASS_SAME_ROOT_ORDERED_COMPOSITOR"
NONPASS = {
    "NONPASS_ISOLATED_DEVICE", "NONPASS_UI_UNAVAILABLE", "NONPASS_ROOT_REVOKED",
    "NONPASS_ALREADY_ATTEMPTED", "NONPASS_ROOT_FOCUS_GEOMETRY",
    "NONPASS_PREPARATION_ROOT_REVOKED", "NONPASS_NO_UI_OR_BUFFER_RECEIPT",
    "NONPASS_PLATFORM_OR_BUFFER_RECEIPT", "NONPASS_PUBLIC_CAPABILITY",
    "NONPASS_WRONG_DISPLAY", "NONPASS_ROOT_READINESS", "NONPASS_PINNED_CANVAS_FIXTURE",
    "NONPASS_IMMUTABLE_INPUTS", "NONPASS_SIBLING_ADMISSION", "NONPASS_SCOPE_CHANGED",
    "NONPASS_GROUP_SUBMISSION", "NONPASS_CONTROL_SUBMISSION", "NONPASS_GROUP_CONCEAL",
    "NONPASS_FALLBACK_UNDERLAY_UNOBSERVED", "NONPASS_ROOT_COPY_INDEPENDENCE",
    "NONPASS_SEQUENCE", "NONPASS_PUBLIC_PLATFORM",
} | {"NONPASS_COMPOSITED_" + x for x in ("A0","B","WITHOUT_LATE","WITHOUT_BACKGROUND","RESTORED","A1")}


class Probe(str, Enum):
    PIN = "PIN"
    SERIAL = "SERIAL"
    SDK = "SDK"
    HARDWARE = "HARDWARE"
    QEMU = "QEMU"
    ABI = "ABI"
    USER = "USER"
    INPUT_INVENTORY = "INPUT_INVENTORY"
    INSTALLED_INSTRUMENTATION = "INSTALLED_INSTRUMENTATION"
    HOME_TRANSPORT = "HOME_TRANSPORT"
    INSTRUMENTATION = "INSTRUMENTATION"


class Cause(str, Enum):
    DIGEST = "DIGEST"
    CAP = "CAP"
    EXIT_NONZERO = "EXIT_NONZERO"
    DEADLINE = "DEADLINE"
    ENCODING = "ENCODING"
    IO = "IO"
    UNCLASSIFIED = "UNCLASSIFIED"


class ReadFailure(ValueError):
    def __init__(self, code):
        self.code = code


class TransportNonpass(Exception):
    def __init__(self, probe, cause):
        self.probe = probe
        self.cause = cause


def at(probe, call):
    try:
        return call()
    except ReadFailure as e:
        raise TransportNonpass(probe, e.code) from None
    except (TimeoutError, subprocess.TimeoutExpired):
        raise TransportNonpass(probe, Cause.DEADLINE) from None
    except UnicodeError:
        raise TransportNonpass(probe, Cause.ENCODING) from None
    except OSError:
        raise TransportNonpass(probe, Cause.IO) from None
    except (ValueError, subprocess.SubprocessError):
        raise TransportNonpass(probe, Cause.UNCLASSIFIED) from None


def parser():
    path = HERE / "check_eidolith_home_focus.py"
    source = path.read_bytes()
    if hashlib.sha256(source).hexdigest() != PIN:
        raise ReadFailure(Cause.DIGEST)
    s = importlib.util.spec_from_loader("pinned_eid_home", loader=None)
    module = importlib.util.module_from_spec(s)
    exec(compile(source, str(path), "exec"), module.__dict__)  # only bytes just checked against exact source pin
    return module


def bounded(argv, deadline, cap=2_097_152):
    if time.monotonic() >= deadline:
        raise TimeoutError()
    output = bytearray()
    with subprocess.Popen(argv, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL) as p:
        try:
            with selectors.DefaultSelector() as sel:
                sel.register(p.stdout, selectors.EVENT_READ)
                while True:
                    remaining = deadline-time.monotonic()
                    if remaining<=0 or not sel.select(remaining):
                        raise TimeoutError()
                    chunk = p.stdout.read1(min(65_536,cap+1-len(output)))
                    if not chunk:
                        break
                    output.extend(chunk)
                    if len(output)>cap:
                        raise ReadFailure(Cause.CAP)
            if p.wait(timeout=max(0, deadline-time.monotonic())) != 0:
                raise ReadFailure(Cause.EXIT_NONZERO)
            return output.decode("utf-8", errors="strict")
        finally:
            if p.poll() is None:
                p.kill()
                p.wait()


def snapshot(p, run, deadline):
    args = (
        ("cmd","package","resolve-activity","--brief","--user","0","-a","android.intent.action.MAIN",
         "-c","android.intent.category.HOME"),
        ("dumpsys","power"),
        ("dumpsys","window","displays"),
    )
    start = time.monotonic()
    resolved,power,window=(run(a,min(start+2,deadline)).replace("\r\n","\n") for a in args)
    if time.monotonic()>deadline or not p.ready(resolved,power,window):
        return None
    d=p.default_display(window)
    return (p.STOCK_HOME,tuple(p.values(d,"mCurrentFocus")),tuple(p.values(d,"mFocusedApp")))


def two_fresh(p, run, deadline):
    prev=None
    previous_at=0.0
    while time.monotonic()<deadline:
        try:
            current=snapshot(p,run,deadline)
        except (TimeoutError,subprocess.SubprocessError,ValueError):
            current=None
        if current is not None and current==prev and time.monotonic()-previous_at<=2.5:
            return True
        prev=current
        previous_at=time.monotonic()
        time.sleep(.15)
    return False


def result(out):
    markers=re.findall(r"^EIDOLITH_SAME_ROOT: ([A-Z0-9_]+)\r?$",out,re.M)
    codes=re.findall(r"^INSTRUMENTATION_CODE: (-?\d+)\r?$",out,re.M)
    if markers==[PASS] and codes==["-1"]:
        return PASS
    if len(markers)==1 and markers[0] in NONPASS and codes==["0"]:
        return markers[0]
    return "NONPASS_MALFORMED_RESULT"


def qualify(run_initial=bounded):
    p=at(Probe.PIN,parser)
    serials=at(Probe.SERIAL,lambda:run_initial(["adb","devices"],time.monotonic()+2,4096)).strip().splitlines()
    if (len(serials)!=2 or serials[0]!="List of devices attached" or
            not re.fullmatch(r"emulator-5554\s+device",serials[1])):
        return "NONPASS_ISOLATED_SERIAL"
    endpoint=serials[1].split()[0]
    def run(args, deadline, cap=2_097_152):
        return run_initial(["adb","-s",endpoint,"shell",*args],deadline,cap)
    def probe(phase,*args):
        return at(phase,lambda:run(args,time.monotonic()+2,4096)).strip()
    if any(probe(phase,*args)!=value for phase,args,value in (
        (Probe.SDK,("getprop","ro.build.version.sdk"),"35"),
        (Probe.HARDWARE,("getprop","ro.hardware"),"ranchu"),
        (Probe.QEMU,("getprop","ro.boot.qemu"),"1"),
        (Probe.ABI,("getprop","ro.product.cpu.abi"),"x86_64"),
        (Probe.USER,("am","get-current-user"),"0"),
    )):
        return "NONPASS_ISOLATED_CONFIGURATION"
    # Absolute read-only cat, not shell input or dumpsys input; never emit this payload.
    inventory=at(Probe.INPUT_INVENTORY,lambda:run(("/system/bin/cat","/proc/bus/input/devices"),time.monotonic()+2,65_536))
    if not re.search(r"(?m)^I: Bus=[0-9a-fA-F]{4} ",inventory):
        return "NONPASS_INPUT_INVENTORY"
    installed=probe(Probe.INSTALLED_INSTRUMENTATION,"pm","list","instrumentation",PACKAGE)
    if installed!=f"instrumentation:{TARGET} (target={PACKAGE})":
        return "NONPASS_PRIVATE_TEST_SCOPE"
    if not at(Probe.HOME_TRANSPORT,lambda:two_fresh(p,run,time.monotonic()+35)):
        return "HOME_NONPASS"
    print("HOME_READY",flush=True)
    # One explicit package/class, user 0, zero supplied claims/arguments; never retry.
    return result(at(Probe.INSTRUMENTATION,lambda:run(("am","instrument","--user","0","-w","-r",TARGET),time.monotonic()+35,65_536)))


def main():
    try:
        status=qualify()
    except TransportNonpass as e:
        # Only closed enum tokens, never original command, stderr, return output or exception details.
        print(f"EIDOLITH_SAME_ROOT_HOST_PROBE: phase={e.probe.value} cause={e.cause.value}")
        status="NONPASS_HOST_TRANSPORT_OR_PIN"
    print("EIDOLITH_SAME_ROOT:",status)
    return 0 if status==PASS else 1


if __name__=="__main__":
    sys.exit(main())
