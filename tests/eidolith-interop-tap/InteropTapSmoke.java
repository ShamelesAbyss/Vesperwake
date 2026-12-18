package com.shamelessabyss.vesperwake.eidolith;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.InputDevice;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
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
                verifyLocalDownloadsPicker();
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
                String expected = readReport("interrupted");
                phase("Recreation and interrupted clipboard report verified; beginning Downloads picker");
                verifyLocalDownloadsPicker();
                phase("Expected clipboard SHA256: " + sha256(expected));
            }
            result.putString("stream", "\nEIDOLITH_INTEROP_AVD_PICKER_SAVE_PASS\nEIDOLITH_INTEROP_APP_TAPS_PASS " + mode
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
    private void verifyLocalDownloadsPicker() throws Exception {
        // The runner independently verifies the one fixed exported file after this normal
        // DocumentsUI flow. The instrumentation never adopts shell/storage privileges.
        pressWithScroll("Export report");
        phase("Export clicked; awaiting system picker");
        await(this::inPicker, 10000);
        phase("System DocumentsUI picker visible");
        selectDownloads();
        phase("Local Downloads destination selected");
        await(n -> inPicker(n) && n.isVisibleToUser() && nodeText(n).equals(TEST_FILE), 10000);
        AccessibilityNodeInfo save = await(n -> inPicker(n) && n.isEnabled() && n.isVisibleToUser() &&
                (Build.VERSION.SDK_INT == 28 ? isExactSaveButton(n) :
                    ("android:id/button1".equals(n.getViewIdResourceName()) ||
                        "Save".equalsIgnoreCase(nodeText(n)))), 10000);
        if(Build.VERSION.SDK_INT==28) {
            // Exercise one actual touch on the visible AOSP button. A generic confirmation
            // dialog's positive button is never a substitute for the document Save action.
            Rect hit=new Rect();
            save.getBoundsInScreen(hit);
            require(!hit.isEmpty(), "System Save had invalid screen bounds");
            injectTap(hit.centerX(), hit.centerY());
        } else require(clickSelfOrParent(save), "Cannot select the system Save action");
        phase("System Save clicked; awaiting app export completion");
        try {
            await(n -> PKG.contentEquals(n.getPackageName() == null ? "" : n.getPackageName()) &&
                    nodeText(n).equalsIgnoreCase("Report exported"), 12000);
        } catch(AssertionError timeout) {
            if(Build.VERSION.SDK_INT==28) {
                AccessibilityNodeInfo root=getUiAutomation().getRootInActiveWindow();
                String top=root==null ? "no-window" : inPicker(root) ? "picker" :
                        PKG.contentEquals(root.getPackageName()==null ? "" : root.getPackageName()) ? "app" : "other-window";
                boolean saveVisible=find(root,n -> isExactSaveButton(n) && n.isVisibleToUser())!=null;
                boolean exportError=find(root,n -> nodeText(n).equalsIgnoreCase("Export failed; try again"))!=null;
                phase("API 28 Save postcondition: top=" + top + ", Save visible=" + saveVisible +
                    ", app export error visible=" + exportError);
            }
            throw timeout;
        }
    }

    private boolean isExactSaveButton(AccessibilityNodeInfo n) {
        return inPicker(n) && n.getClassName()!=null && "android.widget.Button".contentEquals(n.getClassName()) &&
                "Save".equalsIgnoreCase(nodeText(n).trim()) && "android:id/button1".equals(n.getViewIdResourceName());
    }

    private void injectTap(int x,int y) {
        long t=SystemClock.uptimeMillis();
        MotionEvent down=MotionEvent.obtain(t,t,MotionEvent.ACTION_DOWN,x,y,0);
        MotionEvent up=MotionEvent.obtain(t,t+1,MotionEvent.ACTION_UP,x,y,0);
        down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            require(getUiAutomation().injectInputEvent(down,false),"Picker touch down rejected");
            require(getUiAutomation().injectInputEvent(up,false),"Save touch up rejected");
        } finally {
            down.recycle();
            up.recycle();
        }
    }

    private void selectDownloads() throws Exception {
        if(Build.VERSION.SDK_INT==28) {
            selectApi28Downloads();
            return;
        }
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

    private enum PickerState { OTHER_WINDOW, DOWNLOADS_SELECTED, DOWNLOADS_ROW, TOOLBAR, UNKNOWN }

    private void selectApi28Downloads() {
        pickerProbe("BEFORE");
        AccessibilityNodeInfo root=getUiAutomation().getRootInActiveWindow();
        if(find(root,this::isDownloadsCrumb)!=null) return;
        try {
            AccessibilityNodeInfo row=find(root,this::isDownloadsRoot);
            if(row==null) {
                touchApi28Node(await(this::isApi28Toolbar,8000));
                row=await(this::isDownloadsRoot,8000);
            }
            // On API28 the ListView row can accept touches without exposing ACTION_CLICK.
            touchApi28Node(row);
            await(this::isDownloadsCrumb,8000);
            pickerProbe("AFTER");
        } catch(AssertionError incomplete) {
            pickerProbe("TIMEOUT");
            throw incomplete;
        }
    }

    private void touchApi28Node(AccessibilityNodeInfo node) {
        require(inPicker(node) && node.isVisibleToUser() && node.isEnabled(),
            "Exact picker navigation target is not visible and enabled");
        Rect bounds=new Rect();
        node.getBoundsInScreen(bounds);
        require(!bounds.isEmpty(), "Exact picker target has empty bounds");
        injectTap(bounds.centerX(),bounds.centerY());
    }

    private boolean isApi28Toolbar(AccessibilityNodeInfo n) {
        if(!inPicker(n) || !n.isVisibleToUser() || !n.isEnabled() || !n.isClickable()) return false;
        if("android:id/home".equals(n.getViewIdResourceName())) return true;
        String desc=n.getContentDescription()==null ? "" : n.getContentDescription().toString();
        if(desc.equals("Show roots") || desc.equals("Open navigation drawer")) return true;
        if(n.getClassName()==null || !"android.widget.ImageButton".contentEquals(n.getClassName())) return false;
        int limit=12;
        for(AccessibilityNodeInfo view=n.getParent();view!=null && limit-->0;view=view.getParent()) {
            String id=view.getViewIdResourceName();
            if(id!=null && id.endsWith(":id/toolbar")) return true;
        }
        return false;
    }

    private void pickerProbe(String stage) {
        AccessibilityNodeInfo root=getUiAutomation().getRootInActiveWindow();
        int[] counts=new int[4];
        boolean picker=root!=null && inPicker(root);
        if(picker) countSelectors(root,counts,new int[]{240},0);
        PickerState state=!picker ? PickerState.OTHER_WINDOW :
            counts[0]>0 ? PickerState.DOWNLOADS_SELECTED : counts[1]>0 ? PickerState.DOWNLOADS_ROW :
                counts[2]>0 ? PickerState.TOOLBAR : PickerState.UNKNOWN;
        phase("API28_PICKER_" + stage + "=" + state + "; counts=" +
            counts[0]+"/"+counts[1]+"/"+counts[2]+"/"+counts[3]);
    }

    private void countSelectors(AccessibilityNodeInfo n,int[] counts,int[] budget,int depth) {
        if(n==null || budget[0]--<=0 || depth>20) return;
        if(isDownloadsCrumb(n)) counts[0]++;
        if(isDownloadsRoot(n)) counts[1]++;
        if(isApi28Toolbar(n)) counts[2]++;
        if(isExactSaveButton(n) && n.isVisibleToUser() && n.isEnabled()) counts[3]++;
        for(int i=0;i<n.getChildCount() && budget[0]>0;i++) countSelectors(n.getChild(i),counts,budget,depth+1);
    }

    private boolean isDownloadsCrumb(AccessibilityNodeInfo n) {
        if (!inPicker(n) || !n.isVisibleToUser() || !"Downloads".equals(nodeText(n))) return false;
        for (AccessibilityNodeInfo view = n; view != null; view = view.getParent()) {
            String id = view.getViewIdResourceName();
            if (id != null && (id.endsWith(":id/breadcrumb") || id.endsWith(":id/toolbar") ||
                (Build.VERSION.SDK_INT==28 && id.endsWith(":id/horizontal_breadcrumb")))) return true;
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

    private static String sha256(String report) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(report.getBytes(StandardCharsets.UTF_8));
        char[] alphabet = "0123456789abcdef".toCharArray();
        StringBuilder hex = new StringBuilder(64);
        for (byte x : digest) hex.append(alphabet[(x >>> 4) & 15]).append(alphabet[x & 15]);
        return hex.toString();
    }

    private String readReport(String outcome) throws Exception {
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
        return report[0];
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
