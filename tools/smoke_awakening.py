#!/usr/bin/env python3
"""Black-box opening checks using the real launcher and Android media decoder."""
import re
import time

PKG = "com.shamelessabyss.vesperwake"

def run(qa):
    adb, wait_id, tap_id, png, need = (qa[k] for k in ("adb","wait_id","tap_id","png","need"))
    def launch():
        text = adb("shell", "am", "start", "-W", "-a", "android.intent.action.MAIN",
                   "-c", "android.intent.category.LAUNCHER", "-n", PKG+"/.AwakeningActivity", limit=35)
        need("Status: ok" in text and "Error:" not in text, text)
    def stop():
        adb("shell", "am", "force-stop", PKG)
    def media():
        return adb("logcat", "-d", "-s", "VesperAwakening:I")
    def observed(marker, start=0, seconds=45, different=None):
        until = time.monotonic() + seconds
        while time.monotonic() < until:
            lines = media().splitlines()
            for line in lines[start:]:
                if marker in line and (different is None or different not in line):
                    return line
            time.sleep(.4)
        raise RuntimeError(f"Cinematic event missing: {marker}")

    def letterbox(line):
        match = re.search(r"fit width=(\d+) height=(\d+)",line)
        need(match is not None,"Missing actual movie bounds")
        width,height=map(int,match.groups())
        need(width>0 and height>0 and width*9==height*16,"Opening was stretched")
        return [width,height]

    start = len(media().splitlines())
    launch()
    wait_id("awakening_skip")
    observed("rendered first frame", start)
    compact = letterbox(observed("fit width=", start))
    time.sleep(24)
    capture = png("signed-opening.png")
    observed("completed position_ms=", start, seconds=48)
    wait_id("awakening_menu")

    start = len(media().splitlines())
    tap_id("awakening_replay")
    wait_id("awakening_skip")
    observed("rendered first frame", start)
    dimensions = f"width={compact[0]} height={compact[1]}"
    resize_start = len(media().splitlines())
    try:
        adb("shell","wm","size","1280x960")
        expanded = letterbox(observed("fit width=", resize_start, seconds=12, different=dimensions))
        adb("shell", "input", "keyevent", "KEYCODE_HOME")
        suspended = observed("suspend position_ms=", start)
        resume_start = len(media().splitlines())
        launch()
        prepared = observed("prepared resume_ms=", resume_start)
        observed("rendered first frame", resume_start)
        saved, resumed = (int(v.rsplit("=",1)[1]) for v in (suspended,prepared))
        need(saved>0 and abs(saved-resumed)<=500,"Playback position did not survive background/resume")
        tap_id("awakening_skip")
        wait_id("awakening_menu")
    finally:
        adb("shell","wm","size","reset")
    tap_id("awakening_autoplay")
    stop()
    launch()
    wait_id("awakening_menu", seconds=12)
    need(not any("fallback reason=" in row for row in media().splitlines()[start:]),
         "Opening reached menu through an unexpected playback failure")
    return dict(complete=True, replay=True, skipped=True, setting_persisted=True,
                backgrounded=True, compact_video_px=compact, expanded_video_px=expanded,
                suspended_ms=saved, resumed_ms=resumed, capture=capture, launch=launch)
