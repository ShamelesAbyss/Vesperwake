#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Fail closed on emulator boot snapshots; this is not rendering evidence."""
import argparse
from pathlib import Path
import re

COMPONENT = r"([A-Za-z0-9_]+(?:\.[A-Za-z0-9_]+)+)/([A-Za-z_.$][A-Za-z0-9_.$]*)"
STOCK_HOME = "com.android.launcher3/com.android.launcher3.uioverrides.QuickstepLauncher"
DISPLAY = re.compile(r"^[ \t]*Display: mDisplayId=(0|[1-9][0-9]*)(?: \(organized\))?[ \t]*$", re.MULTILINE)
FOCUS = re.compile(r"Window\{[0-9a-f]+ u0 " + COMPONENT + r"\}")
APP = re.compile(r"ActivityRecord\{[0-9a-f]+ u0 " + COMPONENT + r" t[0-9]+\}")


def values(contents, key):
    pattern = re.compile(r"^[ \t]*" + re.escape(key) + r"=(.*)$", re.MULTILINE)
    return [part.strip() for part in pattern.findall(contents)]


def expanded(groups):
    package, activity = groups
    return package + "/" + (package + activity if activity.startswith(".") else activity)


def default_display(windows):
    # Android 15 RootWindowContainer prints one DisplayContent dump per child.
    # Multiple display focus tags are legitimate only for idle companions.
    headings = list(DISPLAY.finditer(windows))
    display_ids = [heading.group(1) for heading in headings]
    if display_ids.count("0") != 1 or len(set(display_ids)) != len(display_ids):
        return None
    main = None
    for i, heading in enumerate(headings):
        end = headings[i + 1].start() if i + 1 < len(headings) else len(windows)
        block = windows[heading.end():end]
        if heading.group(1) == "0":
            main = block
        elif values(block, "mCurrentFocus") != ["null"] or values(block, "mFocusedApp") != ["null"]:
            # Per-display focus cannot establish which active display is the top focus.
            return None
    return main


def ready(resolved, power, windows):
    home = [match for line in resolved.splitlines()
            if (match := re.fullmatch(COMPONENT, line.strip()))]
    if len(home) != 1 or expanded(home[0].groups()) != STOCK_HOME:
        return False
    if values(power, "mWakefulness") != ["Awake"] or values(power, "mWakefulnessChanging") != ["false"]:
        return False
    # If the API35 build emits these transition flags, the display must be idle.
    if any(state != "APP_STATE_IDLE" for state in values(windows, "mAppTransitionState")):
        return False
    if any(state != "TRANSIT_NONE" for state in values(windows, "mNextAppTransition")):
        return False
    primary = default_display(windows)
    if primary is None:
        return False
    focus, app = values(primary, "mCurrentFocus"), values(primary, "mFocusedApp")
    if len(focus) != 1 or len(app) != 1:
        return False
    focused, activity = FOCUS.fullmatch(focus[0]), APP.fullmatch(app[0])
    return bool(focused and activity and expanded(focused.groups()) ==
                expanded(activity.groups()) == expanded(home[0].groups()))


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("resolved", type=Path)
    p.add_argument("power", type=Path)
    p.add_argument("windows", type=Path)
    args = p.parse_args()
    return 0 if ready(*(file.read_text(errors="replace") for file in
                       (args.resolved, args.power, args.windows))) else 1


if __name__ == "__main__":
    raise SystemExit(main())
