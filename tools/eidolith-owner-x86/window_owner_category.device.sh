#!/system/bin/sh
# SPDX-License-Identifier: Apache-2.0
# No raw titles, IDs, component names, UIDs, or owning packages cross adb.
# API 35 AOSP WindowManagerService dumps DisplayContent before windows from
# the same request. Link the focused Window identity to WindowState's exact
# mOwnerUid/package record. A title alone is not evidence of package ownership.
dumpsys window -a 2>/dev/null | sed -n \
    -e 's/^[[:space:]]*mCurrentFocus=/F /p' \
    -e 's/^[[:space:]]*Window #[0-9][0-9]* \(Window{[0-9a-f][0-9a-f]*\) .*/W \1/p' \
    -e 's/^[[:space:]]*mOwnerUid=[0-9][0-9]* showForAllUsers=[a-z]* package=\([^[:space:]]*\) appop=.*$/P \1/p' | (
    focus=
    focus_key=
    window_key=
    owner=
    ambiguous=0
    while IFS= read -r record; do
        value="${record#* }"
        case "$record" in
            'F '*)
                next="${value%% *}"
                if [ -n "$focus_key" ] && [ "$focus_key" != "$next" ]; then ambiguous=1; fi
                focus="$value"
                focus_key="$next"
                ;;
            'W '*) window_key="$value" ;;
            'P '*)
                if [ -n "$focus_key" ] && [ "$window_key" = "$focus_key" ]; then
                    if [ -n "$owner" ] && [ "$owner" != "$value" ]; then ambiguous=1; fi
                    owner="$value"
                fi
                ;;
        esac
    done
    if [ "$ambiguous" = 1 ]; then printf '%s\n' AMBIGUOUS; exit; fi
    case "$focus" in
        '') printf '%s\n' UNAVAILABLE; exit ;;
        null) printf '%s\n' NONE; exit ;;
        'Window{'*'}') ;;
        *) printf '%s\n' UNKNOWN; exit ;;
    esac
    case "$owner" in
        com.shamelessabyss.vesperwake.preview.eidolith)
            case "$focus" in
                *' com.shamelessabyss.vesperwake.preview.eidolith/com.shamelessabyss.vesperwake.AwakeningActivity}') category=OWNER_LAUNCHER ;;
                *' com.shamelessabyss.vesperwake.preview.eidolith/com.shamelessabyss.vesperwake.MainActivity}') category=OWNER_FIELD ;;
                *) category=OWNER_OTHER ;;
            esac
            ;;
        com.android.systemui) category=SYSTEM_UI ;;
        com.android.permissioncontroller|com.google.android.permissioncontroller) category=PERMISSION_CONTROLLER ;;
        com.android.launcher3|com.google.android.apps.nexuslauncher) category=SYSTEM_LAUNCHER ;;
        android) category=ANDROID_SYSTEM ;;
        *) category=UNKNOWN ;;
    esac
    printf '%s\n' "$category"
)
