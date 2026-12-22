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
    def score_log():
        return adb("logcat","-d","-s","VesperScore:I").splitlines()
    def confirm_score(track,start):
        deadline=time.monotonic()+10
        while time.monotonic()<deadline:
            for line in score_log()[start:]:
                match=re.search(r"playing "+re.escape(track)+r" at_ms=(\d+) picture_ms=(\d+|null)",line)
                if not match: continue
                audio,picture=match.groups()
                if track=="well-of-stars.ogg":
                    need(picture!="null" and abs(int(audio)-int(picture))<=350,
                         "Cinematic audio did not start near the displayed frame")
                print("SIGNED_ANDROID_STAGE: "+match[0],flush=True)
                return match[0]
            time.sleep(.25)
        raise RuntimeError("Missing title music playback: "+track)
    def observed(marker, start=0, seconds=45, different=None, last=False):
        until = time.monotonic() + seconds
        while time.monotonic() < until:
            lines = media().splitlines()
            for line in (reversed(lines[start:]) if last else lines[start:]):
                if marker in line and (different is None or different not in line):
                    return line
            time.sleep(.4)
        raise RuntimeError(f"Cinematic event missing: {marker}")

    def skip_after(start):
        # UIAutomator requires an idle window to dump the hierarchy; continuous video
        # frames are not idle. The real view reports its screen-space center after layout.
        line = observed("skip_center ",start,seconds=15,last=True)
        point = re.search(r"skip_center x=(\d+) y=(\d+)",line)
        need(point is not None,"Skip button has no real laid-out target")
        adb("shell","input","tap",*point.groups())
        wait_id("awakening_menu")

    def launch_upgrade():
        marker = len(media().splitlines())
        launch()
        observed("rendered first frame",marker)
        skip_after(marker)

    def letterbox(line):
        match = re.search(r"fit width=(\d+) height=(\d+)",line)
        need(match is not None,"Missing actual movie bounds")
        width,height=map(int,match.groups())
        need(width>0 and height>0 and width*9==height*16,"Opening was stretched")
        return [width,height]

    adb("shell","wm","user-rotation","lock","0")
    try:
        start = len(media().splitlines())
        soundtrack_start=len(score_log())
        launch()
        observed("rendered first frame", start)
        first_frame = time.monotonic()
        compact = letterbox(observed("fit width=", start))
        film_audio=confirm_score("well-of-stars.ogg",soundtrack_start)
        time.sleep(5)
        rotation_start = len(media().splitlines())
        adb("shell","wm","user-rotation","lock","1")
        landscape = letterbox(observed("fit width=",rotation_start,seconds=12,
                             different=f"width={compact[0]} height={compact[1]}"))
        if (remaining := 26-(time.monotonic()-first_frame)) > 0:
            time.sleep(remaining)
        capture = png("signed-opening.png")
        need(capture["width"] > capture["height"],"Opening screenshot did not follow landscape rotation")
        completion = observed("completed duration_ms=", start, seconds=48)
        duration = int(completion.rsplit("=",1)[1])
        need(abs(duration-30160)<=100,"Android played an unexpected cinematic duration")
        after_rotation = media().splitlines()[rotation_start:]
        restarts = [int(row.rsplit("=",1)[1]) for row in after_rotation if "prepared resume_ms=" in row]
        need(all(pos>=3000 for pos in restarts),"Landscape rotation restarted the opening")
    finally:
        adb("shell","wm","user-rotation","free")
    wait_id("awakening_menu")
    menu_audio=confirm_score("house-at-the-rainline.ogg",soundtrack_start)

    start = len(media().splitlines())
    tap_id("awakening_settings")
    tap_id("awakening_replay")
    observed("rendered first frame", start)
    dimensions = f"width={compact[0]} height={compact[1]}"
    resize_start = len(media().splitlines())
    try:
        adb("shell","wm","size","1280x960")
        expanded = letterbox(observed("fit width=", resize_start, seconds=12, different=dimensions))
        adb("shell", "input", "keyevent", "KEYCODE_HOME")
        suspended = observed("suspend position_ms=", start)
        resume_start = len(media().splitlines())
        sound_resume=len(score_log())
        launch()
        prepared = observed("prepared resume_ms=", resume_start)
        observed("rendered first frame", resume_start)
        resumed_audio=confirm_score("well-of-stars.ogg",sound_resume)
        saved, resumed = (int(v.rsplit("=",1)[1]) for v in (suspended,prepared))
        need(saved>0 and abs(saved-resumed)<=500,"Playback position did not survive background/resume")
        skip_after(resize_start)
    finally:
        adb("shell","wm","size","reset")
    # Fit was exercised above. Fill must be explicitly enabled and preserve the master ratio.
    fill_toggle = "awakening_fill"
    tap_id("awakening_settings")
    need(wait_id(fill_toggle).get("checked") == "false", "Opening must default to Fit")
    tap_id(fill_toggle)
    need(wait_id(fill_toggle).get("checked") == "true", "Fill could not be selected")
    fill_start = len(media().splitlines())
    tap_id("awakening_replay")
    observed("rendered first frame",fill_start)
    fill_line = observed("fill width=",fill_start,seconds=15)
    match = re.search(r"fill width=(\d+) height=(\d+) pane=(\d+)x(\d+)",fill_line)
    need(match is not None,"Fill bounds were not observed")
    fw,fh,pw,ph = map(int,match.groups())
    need(fw*9 == fh*16 and fw >= pw and fh >= ph and pw > 0 and ph > 0,
         "Fill stretched the movie or left a border")
    skip_after(fill_start)
    tap_id("awakening_settings")
    need(wait_id(fill_toggle).get("checked") == "true","Fill preference was lost during replay")
    tap_id(fill_toggle)
    need(wait_id(fill_toggle).get("checked") == "false","Could not restore Fit")
    adb("shell","input","keyevent","KEYCODE_BACK")
    wait_id("awakening_enter")
    # Wait for the display reset to settle. Prove a real checked->unchecked
    # transition rather than assuming a tap landed during the layout change.
    tap_id("awakening_settings")
    pref = "awakening_autoplay"
    need(wait_id(pref).get("checked") == "true", "Startup autoplay did not default on")
    for _ in range(3):
        tap_id(pref)
        if wait_id(pref).get("checked") == "false":
            break
    else:
        raise RuntimeError("Autoplay switch did not actually turn off")
    adb("shell","input","keyevent","KEYCODE_HOME")
    time.sleep(1.0)  # Android flushes SharedPreferences.apply at the lifecycle boundary.
    stop()
    launch()
    wait_id("awakening_menu", seconds=18)
    tap_id("awakening_settings")
    need(wait_id(pref).get("checked")=="false","Autoplay preference did not survive a cold restart")
    adb("shell","input","keyevent","KEYCODE_BACK")
    wait_id("awakening_enter")
    need(not any("fallback reason=" in row for row in media().splitlines()[start:]),
         "Opening reached menu through an unexpected playback failure")
    return dict(film_audio=film_audio,menu_audio=menu_audio,resumed_audio=resumed_audio,complete=True, replay=True, skipped=True, setting_persisted=True, fill_video_px=[fw,fh], fill_pane_px=[pw,ph],
                backgrounded=True, rotation=True, landscape_video_px=landscape,
                compact_video_px=compact, expanded_video_px=expanded,
                suspended_ms=saved, resumed_ms=resumed, capture=capture, launch=launch, launch_upgrade=launch_upgrade)
