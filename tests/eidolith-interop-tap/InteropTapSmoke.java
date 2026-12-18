package com.shamelessabyss.vesperwake.eidolith;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.os.ParcelFileDescriptor;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import android.view.accessibility.AccessibilityNodeInfo;
import org.json.JSONObject;
import java.util.function.Predicate;

/** Runs only in a separately installed test APK on a disposable Android emulator. */
public final class InteropTapSmoke extends Instrumentation {
    private static final String PKG = "com.shamelessabyss.vesperwake.preview.interop";
    private static final String ACTIVITY =
            "com.shamelessabyss.vesperwake.eidolith.EidolithInteropActivity";
    private String mode;
    private String lastPhase="Setup";

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        mode = args.getString("mode", "tap");
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            require(PKG.equals(getTargetContext().getPackageName()), "Unexpected app");
            getUiAutomation().setServiceInfo(withIds(getUiAutomation().getServiceInfo()));
            require("tap".equals(mode) || "unsupported".equals(mode), "Unexpected mode");
            if ("unsupported".equals(mode)) require(Build.VERSION.SDK_INT == 28, "Requires API 28 AVD");
            Intent intent = getTargetContext().getPackageManager().getLaunchIntentForPackage(PKG);
            require(intent != null && ACTIVITY.equals(intent.getComponent().getClassName()), "Wrong launcher");
            phase("Launching the isolated diagnostic");
            Activity activity = startActivitySync(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            phase("Tapping the first Run action");
            pressLauncherRun(activity);
            phase("First Run action dispatched");
            if ("unsupported".equals(mode)) {
                await(n -> starts(n, "1. GPU buffer") && nodeText(n).contains("Not supported"), 15000);
                phase("API 28 visible unsupported state verified");
                await(n -> starts(n, "Run checks again") && n.isEnabled(), 20000);
                phase("API 28 diagnostic complete; beginning Downloads picker");
                verifyLocalDownloadsExport("completed", null);
            } else {
                press("Abort checks");
                await(n -> starts(n, "Run checks again") && n.isEnabled(), 10000);
                readReport("interrupted");
                phase("Abort and interrupted clipboard report verified");

                // Copy results is at the bottom of the delivered, non-sticky ScrollView.
                // Return through that same real app scroll surface, without blind taps.
                pressWithScroll("Run checks again", AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
                phase("Repeat Run action dispatched");
                await(n -> starts(n, "Abort checks") && n.isEnabled(), 5000);
                runOnMainSync(activity::recreate);
                // The destroyed activity must not resume the native run on the new surface.
                await(n -> starts(n, "Run checks again") && n.isEnabled(), 15000);
                JSONObject expected = readReport("interrupted");
                phase("Recreation and interrupted clipboard report verified; beginning Downloads picker");
                verifyLocalDownloadsExport("interrupted", expected);
            }
            result.putString("stream", "\nEIDOLITH_INTEROP_AVD_SAF_READBACK_PASS\nEIDOLITH_INTEROP_TAP_SMOKE_PASS " + mode
                    + " (emulator UI, not GPU/fold qualification)\n");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable failure) {
            android.util.Log.e("EidolithTapSmoke", "Stopped during " + lastPhase +
                " (" + failure.getClass().getSimpleName() + ")");
            result.putString("stream", "\n" + android.util.Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private static final String TEST_FILE = "EIDOLITH-diagnostics.json";
    private static final String AVD_DOWNLOAD = "/sdcard/Download/" + TEST_FILE;

    private void verifyLocalDownloadsExport(String outcome, JSONObject clipboard) throws Exception {
        // Only the runner's disposable AVD is eligible. No storage permission or identity
        // adoption in the app; test-only adb-shell privileges read one report, never list storage.
        require(Build.FINGERPRINT.contains("generic") || Build.MODEL.contains("sdk_gphone"),
                "SAF byte readback requires a stock disposable emulator");
        require(shellText("test ! -e " + AVD_DOWNLOAD + " && printf absent").equals("absent"),
                "Expected clean AVD destination, refusing to inspect a prior file");
        pressWithScroll("Export report");
        phase("Export clicked; awaiting system picker");
        await(this::inPicker, 10000);
        phase("System DocumentsUI picker visible");
        selectDownloads();
        phase("Local Downloads destination selected");
        await(n -> inPicker(n) && n.isVisibleToUser() && nodeText(n).equals(TEST_FILE), 10000);
        AccessibilityNodeInfo save = await(n -> inPicker(n) && n.isEnabled() && n.isVisibleToUser() &&
                ("android:id/button1".equals(n.getViewIdResourceName()) ||
                    "Save".equalsIgnoreCase(nodeText(n))), 10000);
        require(clickSelfOrParent(save), "Cannot select the system Save action");
        phase("System Save clicked; awaiting app export completion");
        await(n -> PKG.contentEquals(n.getPackageName() == null ? "" : n.getPackageName()) &&
                nodeText(n).contains("Report exported"), 12000);
        String written = shellText("cat " + AVD_DOWNLOAD);
        JSONObject json = parseLocalReport(written);
        require("vesperwake-eidolith-diagnostic-v1".equals(json.getString("schema")), "Wrong export schema");
        require(PKG.equals(json.getString("app_package")), "Wrong export package");
        require(outcome.equals(json.getString("run_outcome")), "Wrong export outcome");
        require("local; shared only by owner".equals(json.getString("report_transport")), "Wrong export transport");
        require(json.has("gpu_interop") && json.has("frame_memory_thermal"), "Missing export sections");
        if (clipboard != null) {
            // Copy and SAF both serialize this exact same run; compare structure without logging it.
            require(clipboard.toString().equals(json.toString()), "SAF export does not match the copied run");
        } else {
            require("not_supported".equals(json.getJSONObject("gpu_interop")
                    .getJSONObject("native_buffer").getString("status")), "Expected native unsupported in API 28 export");
        }
    }

    private void selectDownloads() throws Exception {
        AccessibilityNodeInfo root = getUiAutomation().getRootInActiveWindow();
        if (find(root, this::isDownloadsCrumb) != null) return;
        AccessibilityNodeInfo drawer = find(root, this::isDownloadsRoot);
        if (drawer == null) {
            AccessibilityNodeInfo toggle = await(n -> inPicker(n) && n.isVisibleToUser() &&
                ("android:id/home".equals(n.getViewIdResourceName()) ||
                    (n.getContentDescription() != null && (
                        n.getContentDescription().toString().contains("Show roots") ||
                        n.getContentDescription().toString().contains("navigation drawer")))), 8000);
            require(clickSelfOrParent(toggle), "Cannot open the DocumentsUI destination list");
            drawer = await(this::isDownloadsRoot, 8000);
        }
        require(clickSelfOrParent(drawer), "Cannot select the local Downloads destination");
        await(this::isDownloadsCrumb, 8000);
    }

    private boolean isDownloadsCrumb(AccessibilityNodeInfo n) {
        if (!inPicker(n) || !n.isVisibleToUser() || !"Downloads".equals(nodeText(n))) return false;
        for (AccessibilityNodeInfo view = n; view != null; view = view.getParent()) {
            String id = view.getViewIdResourceName();
            if (id != null && (id.endsWith(":id/breadcrumb") || id.endsWith(":id/toolbar"))) return true;
        }
        return false;
    }

    private boolean isDownloadsRoot(AccessibilityNodeInfo n) {
        if (!inPicker(n) || !n.isVisibleToUser() || !"Downloads".equals(nodeText(n))) return false;
        for (AccessibilityNodeInfo view = n; view != null; view = view.getParent()) {
            String id = view.getViewIdResourceName();
            if (id != null && (id.endsWith(":id/roots_list") || id.endsWith(":id/nav_rail_container_roots")))
                return true;
        }
        return false;
    }

    private boolean inPicker(AccessibilityNodeInfo n) {
        return n.getPackageName() != null &&
                ("com.android.documentsui".contentEquals(n.getPackageName()) ||
                 "com.google.android.documentsui".contentEquals(n.getPackageName()));
    }

    private boolean clickSelfOrParent(AccessibilityNodeInfo node) {
        for (AccessibilityNodeInfo view = node; view != null; view = view.getParent()) {
            if (view.isClickable() && view.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
        }
        return false;
    }

    private static JSONObject parseLocalReport(String text) {
        try {
            return new JSONObject(text);
        } catch (org.json.JSONException invalid) {
            // Android parse errors may contain the input; don't publish report bytes in CI.
            throw new AssertionError("Local report was missing or not valid JSON");
        }
    }

    private String shellText(String fixedCommand) throws Exception {
        try (ParcelFileDescriptor.AutoCloseInputStream in = new ParcelFileDescriptor.AutoCloseInputStream(
                getUiAutomation().executeShellCommand(fixedCommand));
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] bytes = new byte[4096];
            int n;
            while ((n = in.read(bytes)) != -1) {
                require(output.size() + n <= 524288, "Unexpected AVD report size");
                output.write(bytes, 0, n);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private JSONObject readReport(String outcome) throws Exception {
        pressWithScroll("Copy results");
        final String[] report = new String[1];
        runOnMainSync(() -> {
            android.content.ClipboardManager clip =
                    getTargetContext().getSystemService(android.content.ClipboardManager.class);
            android.content.ClipData current = clip.getPrimaryClip();
            if (current != null && current.getItemCount() > 0) {
                report[0] = current.getItemAt(0).coerceToText(getTargetContext()).toString();
                clip.clearPrimaryClip();
            }
        });
        require(report[0] != null, "No report reached the AVD clipboard");
        JSONObject json = parseLocalReport(report[0]);
        require(outcome.equals(json.getString("run_outcome")), "Unexpected report outcome");
        require(json.has("gpu_interop") && json.has("frame_memory_thermal"), "Missing report sections");
        return json;
    }

    private void pressWithScroll(String label) throws Exception {
        pressWithScroll(label, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
    }

    private void pressWithScroll(String label, int direction) throws Exception {
        long limit = SystemClock.uptimeMillis() + 8000;
        while (SystemClock.uptimeMillis() < limit) {
            AccessibilityNodeInfo root = getUiAutomation().getRootInActiveWindow();
            AccessibilityNodeInfo item = find(root, n -> nodeText(n).trim().equalsIgnoreCase(label) &&
                    n.isEnabled() && n.isVisibleToUser());
            if (item != null && item.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return;
            AccessibilityNodeInfo scroll = find(root, n -> n.isScrollable() && n.getPackageName() != null &&
                PKG.contentEquals(n.getPackageName()));
            if (scroll != null) scroll.performAction(direction);
            SystemClock.sleep(200);
        }
        throw new AssertionError("Cannot reach " + label);
    }

    private void pressLauncherRun(Activity activity) throws Exception {
        long limit = SystemClock.uptimeMillis() + 10000;
        boolean sawFocusedApp = false;
        boolean sawAnyAccessibilityRoot = false;
        boolean sawExactVisibleNativeButton = false;
        while (SystemClock.uptimeMillis() < limit) {
            AccessibilityNodeInfo root = getUiAutomation().getRootInActiveWindow();
            sawAnyAccessibilityRoot |= root != null;
            AccessibilityNodeInfo action = find(root, n -> n.getPackageName() != null &&
                PKG.contentEquals(n.getPackageName()) && n.isEnabled() && n.isVisibleToUser() &&
                nodeText(n).trim().equalsIgnoreCase("Run checks"));
            if (action != null && action.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return;

            // Still exercise a real Android touch if an AVD's accessibility bridge omitted the
            // label. Only derive coordinates from the exact visible button in the focused app.
            final int[] point = {-1, -1};
            final boolean[] focused = {false};
            runOnMainSync(() -> {
                focused[0] = !activity.isFinishing() && activity.hasWindowFocus();
                if (!focused[0]) return;
                View v = findRunButton(activity.getWindow().getDecorView());
                Rect visible = new Rect();
                if (v != null && v.getGlobalVisibleRect(visible) && !visible.isEmpty()) {
                    int[] origin = new int[2];
                    v.getLocationOnScreen(origin);
                    point[0] = origin[0] + v.getWidth() / 2;
                    point[1] = origin[1] + v.getHeight() / 2;
                }
            });
            sawFocusedApp |= focused[0];
            if (point[0] >= 0 && point[1] >= 0) {
                sawExactVisibleNativeButton = true;
                long t = SystemClock.uptimeMillis();
                MotionEvent down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, point[0], point[1], 0);
                MotionEvent up = MotionEvent.obtain(t, t+1, MotionEvent.ACTION_UP, point[0], point[1], 0);
                phase("Accessibility omitted Run; injecting normal in-bounds tap");
                try {
                    require(getUiAutomation().injectInputEvent(down, false), "Run touch down was rejected");
                    require(getUiAutomation().injectInputEvent(up, false), "Run touch up was rejected");
                } finally {
                    down.recycle();
                    up.recycle();
                }
                return; // The next expected test transition proves the tap actually landed.
            }
            SystemClock.sleep(100);
        }
        throw new AssertionError("Launcher Run inaccessible: app-focused=" + sawFocusedApp +
            ", accessibility-root=" + sawAnyAccessibilityRoot + ", visible-exact-button=" + sawExactVisibleNativeButton);
    }

    private static View findRunButton(View view) {
        if (view instanceof Button && view.isShown() && view.isEnabled() &&
                ((Button) view).getText().toString().trim().equalsIgnoreCase("Run checks")) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i=0; i<group.getChildCount(); i++) {
                View match=findRunButton(group.getChildAt(i));
                if (match!=null) return match;
            }
        }
        return null;
    }

    private void press(String label) throws Exception {
        AccessibilityNodeInfo item = await(n -> nodeText(n).trim().equalsIgnoreCase(label) &&
                n.isEnabled() && n.isVisibleToUser(), 10000);
        require(item.performAction(AccessibilityNodeInfo.ACTION_CLICK), "Cannot tap " + label);
    }

    private AccessibilityNodeInfo await(Predicate<AccessibilityNodeInfo> matcher, long duration) {
        long limit = SystemClock.uptimeMillis() + duration;
        while (SystemClock.uptimeMillis() < limit) {
            AccessibilityNodeInfo item = find(getUiAutomation().getRootInActiveWindow(), matcher);
            if (item != null) return item;
            SystemClock.sleep(50);
        }
        throw new AssertionError("Timed out waiting for expected Activity state");
    }

    private static AccessibilityNodeInfo find(AccessibilityNodeInfo node,
            Predicate<AccessibilityNodeInfo> matcher) {
        if (node == null) return null;
        if (matcher.test(node)) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo result = find(node.getChild(i), matcher);
            if (result != null) return result;
        }
        return null;
    }

    private static String nodeText(AccessibilityNodeInfo node) {
        CharSequence text = node.getText();
        return text == null ? "" : text.toString();
    }

    private static boolean starts(AccessibilityNodeInfo node, String text) {
        return nodeText(node).regionMatches(true, 0, text, 0, text.length());
    }

    private static android.accessibilityservice.AccessibilityServiceInfo withIds(
            android.accessibilityservice.AccessibilityServiceInfo info) {
        info.flags |= android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        return info;
    }

    private void phase(String name) {
        // Fixed strings only: never logs exported data, device model, account, or destination URI.
        lastPhase=name;
        android.util.Log.i("EidolithTapSmoke", name);
        Bundle progress = new Bundle();
        progress.putString("stream", "\nEIDOLITH_AVD_PHASE: " + name + "\n");
        sendStatus(0, progress);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
