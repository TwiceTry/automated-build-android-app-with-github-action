package com.local.nativesettings;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Settings entry picker for locked-down OTT TV boxes (Android 4.4 / API 19).
 *
 * Some carrier firmwares replace com.android.settings with a stub, so the usual
 * "just start ACTION_SETTINGS" trampoline lands on the stub. This app therefore
 * never auto-launches: it shows a browsable list of candidate entries and lets
 * the user pick one with the remote control.
 *
 * Views:
 *   1. candidate list   - static vendor list + ACTION_SETTINGS resolvers + name scan
 *   2. package list     - every installed package, system first
 *   3. activity list    - every activity of a chosen package, tap to launch
 *
 * Remote HTTP (port 8099) mirrors the same capabilities:
 *   /info /apps /cands /ping
 *   /activities?pkg=PKG  /services?pkg=PKG
 *   /launch?cmp=pkg/cls  /start?action=ACTION
 *
 * Source is pure ASCII on purpose (UI text via \\u escapes) so it survives any
 * transport encoding.
 */
public class MainActivity extends Activity {

    private static final int HTTP_PORT = 8099;

    private LinearLayout listBox;
    private TextView status;
    private TextView output;
    private ScrollView outputScroll;
    private volatile boolean httpRunning = false;

    private static final String S_TITLE = "\u7cfb\u7edf\u8bbe\u7f6e\u5165\u53e3\u9009\u62e9\u5668";
    private static final String S_HINT = "\u7528\u9065\u63a7\u5668\u9009\u4e00\u4e2a\u5165\u53e3\uff0c\u6309 OK \u6253\u5f00";
    private static final String S_REFRESH = "\u5237\u65b0\u5019\u9009\u5165\u53e3";
    private static final String S_ALLPKG = "\u5168\u90e8\u5305\uff08\u9010\u4e2a\u5c55\u5f00\uff09";
    private static final String S_DEVI = "\u8bbe\u5907\u4fe1\u606f";
    private static final String S_HTTP = "\u542f\u52a8\u5c40\u57df\u7f51\u63a5\u53e3 :" + HTTP_PORT;
    private static final String S_BACK = "\u00ab \u8fd4\u56de\u5019\u9009\u5217\u8868";
    private static final String S_APPS = "\u5df2\u5b89\u88c5\u5e94\u7528";
    private static final String S_NONE = "\uff08\u6ca1\u6709\u627e\u5230\u4efb\u4f55\u5165\u53e3\uff09";

    /** Well-known vendor settings entries, ordered by hit probability. */
    private static final String[][] STATIC_CANDIDATES = {
            {"com.android.settings", "com.android.settings.Settings"},
            {"com.android.settings", "com.android.settings.SettingsActivity"},
            {"com.android.settings", "com.android.settings.MainSettings"},
            {"com.android.settings", "com.android.settings.SubSettings"},
            {"com.android.settings", "com.android.settings.HWSettings"},
            {"com.android.settings", "com.android.settings.DeviceInfoSettings"},
            {"com.android.settings", "com.android.settings.WifiSettings"},
            {"com.android.tv.settings", "com.android.tv.settings.MainSettings"},
            {"com.android.tv.settings", "com.android.tv.settings.TvSettingsActivity"},
            {"com.droidlogic.tvsettings", "com.droidlogic.tvsettings.MainActivity"},
            {"com.droidlogic.settings", "com.droidlogic.settings.MainActivity"},
            {"com.droidlogic.otaupgrade", "com.droidlogic.otaupgrade.MainActivity"},
            {"com.amlogic.settings", "com.amlogic.settings.Settings"},
            {"com.amlogic.promptuser", "com.amlogic.promptuser.MainActivity"},
            {"com.sumavision.settings", "com.sumavision.settings.Settings"},
            {"com.sumavision.settings", "com.sumavision.settings.MainActivity"},
            {"com.sumavision.tvsettings", "com.sumavision.tvsettings.Settings"},
            {"com.sumavision.automatedtestingframework",
                    "com.sumavision.automatedtestingframework.MainActivity"},
            {"com.wasu.settings", "com.wasu.settings.Settings"},
            {"cn.com.wasu.settings", "cn.com.wasu.settings.Settings"},
            {"com.hisense.settings", "com.hisense.settings.Settings"},
            {"com.huawei.ma", "com.huawei.ma.MainActivity"},
            {"com.mstar.android.settings", "com.mstar.android.settings.Settings"},
            {"com.mediatek.settings", "com.mediatek.settings.Settings"},
            {"com.zte.settings", "com.zte.settings.Settings"},
            {"com.skyworth.settings", "com.skyworth.settings.Settings"},
            {"com.tcl.settings", "com.tcl.settings.Settings"},
            {"com.dangbei.tvlauncher", "com.dangbei.tvlauncher.setting.SettingsActivity"},
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        // Never auto-launch: the stub settings must not be entered implicitly.
        showCandidates();
    }

    // ------------------------------------------------------------------ UI

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#101010"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(32), dp(20), dp(32), dp(24));
        scroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(this);
        title.setText(S_TITLE);
        title.setTextColor(Color.WHITE);
        title.setTextSize(26);
        title.setPadding(0, 0, 0, dp(6));
        root.addView(title);

        TextView hint = new TextView(this);
        hint.setText(S_HINT);
        hint.setTextColor(Color.parseColor("#888888"));
        hint.setTextSize(14);
        hint.setPadding(0, 0, 0, dp(10));
        root.addView(hint);

        status = new TextView(this);
        status.setTextColor(Color.parseColor("#8BC34A"));
        status.setTextSize(15);
        status.setPadding(0, 0, 0, dp(12));
        root.addView(status);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        bar.addView(makeBarButton(S_REFRESH, new View.OnClickListener() {
            public void onClick(View v) { showCandidates(); }
        }));
        bar.addView(makeBarButton(S_ALLPKG, new View.OnClickListener() {
            public void onClick(View v) { showPackages(); }
        }));
        bar.addView(makeBarButton(S_DEVI, new View.OnClickListener() {
            public void onClick(View v) { showDeviceInfo(); }
        }));
        bar.addView(makeBarButton(S_HTTP, new View.OnClickListener() {
            public void onClick(View v) { startHttpServer(); }
        }));

        // Dynamic list area.
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lbp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lbp.topMargin = dp(12);
        root.addView(listBox, lbp);

        outputScroll = new ScrollView(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(300));
        slp.topMargin = dp(12);
        outputScroll.setLayoutParams(slp);
        outputScroll.setBackgroundColor(Color.parseColor("#1A1A1A"));

        output = new TextView(this);
        output.setTextColor(Color.parseColor("#CCCCCC"));
        output.setTextSize(12);
        output.setPadding(dp(12), dp(12), dp(12), dp(12));
        output.setTextIsSelectable(true);
        outputScroll.addView(output);
        root.addView(outputScroll);

        setContentView(scroll);
    }

    private Button makeBarButton(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(13);
        b.setFocusable(true);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(2), 0, dp(2), 0);
        b.setLayoutParams(lp);
        return b;
    }

    /** A row in the dynamic list: full width, left aligned, focusable. */
    private Button makeRow(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setFocusable(true);
        b.setSingleLine(true);
        b.setPadding(dp(12), dp(10), dp(12), dp(10));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(4);
        b.setLayoutParams(lp);
        return b;
    }

    private void setStatus(final String s) {
        runOnUiThread(new Runnable() {
            public void run() { if (status != null) status.setText(s); }
        });
    }

    private void clearList() {
        if (listBox != null) listBox.removeAllViews();
    }

    private static String shortName(String pkg, String cls) {
        if (cls == null) return "?";
        if (cls.startsWith(pkg + ".")) return cls.substring(pkg.length());
        return cls;
    }

    // --------------------------------------------------- component probing

    private boolean componentExists(ComponentName cn) {
        try {
            getPackageManager().getActivityInfo(cn, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private List<ComponentName> collectCandidates() {
        Set<ComponentName> out = new LinkedHashSet<ComponentName>();
        PackageManager pm = getPackageManager();

        for (int i = 0; i < STATIC_CANDIDATES.length; i++) {
            String[] c = STATIC_CANDIDATES[i];
            ComponentName cn = new ComponentName(c[0], c[1]);
            if (componentExists(cn)) out.add(cn);
        }

        try {
            Intent i = new Intent(Settings.ACTION_SETTINGS);
            List<ResolveInfo> ris = pm.queryIntentActivities(i, 0);
            if (ris != null) {
                for (int k = 0; k < ris.size(); k++) {
                    ResolveInfo ri = ris.get(k);
                    if (ri.activityInfo != null) {
                        out.add(new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name));
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        try {
            List<PackageInfo> pkgs = pm.getInstalledPackages(PackageManager.GET_ACTIVITIES);
            for (int i = 0; i < pkgs.size(); i++) {
                PackageInfo pi = pkgs.get(i);
                if (pi.packageName == null || pi.activities == null) continue;
                String low = pi.packageName.toLowerCase();
                boolean interesting = low.indexOf("setting") >= 0
                        || low.indexOf("config") >= 0
                        || low.indexOf("engineer") >= 0
                        || low.indexOf("factory") >= 0
                        || low.indexOf("launcher") >= 0
                        || low.indexOf("systemui") >= 0;
                if (!interesting) continue;
                for (int j = 0; j < pi.activities.length; j++) {
                    ActivityInfo ai = pi.activities[j];
                    if (!ai.exported || ai.name == null) continue;
                    out.add(new ComponentName(pi.packageName, ai.name));
                }
            }
        } catch (Throwable ignored) {
        }

        return new ArrayList<ComponentName>(out);
    }

    private boolean tryStart(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Launch and report; on success the new activity covers us. */
    private void launchAndReport(ComponentName cn, Button btn) {
        String label = cn.getPackageName() + "/" + shortName(cn.getPackageName(), cn.getClassName());
        Intent i = new Intent();
        i.setComponent(cn);
        boolean ok = tryStart(i);
        if (ok) {
            setStatus("\u542f\u52a8\u6210\u529f: " + label);
            if (btn != null) btn.setText("\u2713 " + label);
        } else {
            setStatus("\u542f\u52a8\u5931\u8d25: " + label);
            if (btn != null) btn.setText("\u2717 " + label);
        }
    }

    // -------------------------------------------------------------- views

    /** View 1: candidate entries. */
    private void showCandidates() {
        runOnUiThread(new Runnable() {
            public void run() {
                clearList();
                List<ComponentName> cands = collectCandidates();
                if (cands.isEmpty()) {
                    TextView tv = new TextView(MainActivity.this);
                    tv.setText(S_NONE);
                    tv.setTextColor(Color.GRAY);
                    tv.setTextSize(14);
                    listBox.addView(tv);
                } else {
                    for (int i = 0; i < cands.size(); i++) {
                        final ComponentName cn = cands.get(i);
                        final String label = (i + 1) + ". "
                                + cn.getPackageName() + "/"
                                + shortName(cn.getPackageName(), cn.getClassName());
                        final Button row = makeRow(label, null);
                        row.setOnClickListener(new View.OnClickListener() {
                            public void onClick(View v) { launchAndReport(cn, row); }
                        });
                        listBox.addView(row);
                    }
                }
                setStatus("\u5019\u9009\u5165\u53e3: " + cands.size() + " \u4e2a");
            }
        });
    }

    /** View 2: every installed package, system first, tap to expand. */
    private void showPackages() {
        runOnUiThread(new Runnable() {
            public void run() {
                clearList();
                listBox.addView(makeRow(S_BACK, new View.OnClickListener() {
                    public void onClick(View v) { showCandidates(); }
                }));

                List<PackageInfo> all;
                try {
                    all = new ArrayList<PackageInfo>(
                            getPackageManager().getInstalledPackages(PackageManager.GET_ACTIVITIES));
                } catch (Throwable t) {
                    setStatus("enum failed: " + t);
                    return;
                }
                Collections.sort(all, new Comparator<PackageInfo>() {
                    public int compare(PackageInfo a, PackageInfo b) {
                        boolean sa = a.applicationInfo != null
                                && (a.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                        boolean sb = b.applicationInfo != null
                                && (b.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                        if (sa != sb) return sa ? -1 : 1;
                        return a.packageName.compareToIgnoreCase(b.packageName);
                    }
                });

                int count = 0;
                for (int i = 0; i < all.size(); i++) {
                    final PackageInfo pi = all.get(i);
                    int n = pi.activities == null ? 0 : pi.activities.length;
                    if (n == 0) continue;
                    boolean system = pi.applicationInfo != null
                            && (pi.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                    final String pkg = pi.packageName;
                    String label = (system ? "[S] " : "[U] ") + pkg + "  (" + n + ")";
                    Button row = makeRow(label, null);
                    row.setOnClickListener(new View.OnClickListener() {
                        public void onClick(View v) { showPackageActivities(pkg); }
                    });
                    listBox.addView(row);
                    count++;
                }
                setStatus("\u53ef\u5c55\u5f00\u7684\u5305: " + count);
            }
        });
    }

    /** View 3: all activities of one package, tap to launch. */
    private void showPackageActivities(final String pkg) {
        runOnUiThread(new Runnable() {
            public void run() {
                clearList();
                listBox.addView(makeRow(S_BACK, new View.OnClickListener() {
                    public void onClick(View v) { showPackages(); }
                }));

                TextView head = new TextView(MainActivity.this);
                head.setText(pkg);
                head.setTextColor(Color.parseColor("#8BC34A"));
                head.setTextSize(16);
                head.setPadding(dp(8), dp(8), dp(8), dp(8));
                listBox.addView(head);

                ActivityInfo[] acts = null;
                try {
                    acts = getPackageManager().getPackageInfo(
                            pkg, PackageManager.GET_ACTIVITIES).activities;
                } catch (Throwable t) {
                    setStatus("pkginfo failed: " + t);
                }
                if (acts == null || acts.length == 0) {
                    TextView tv = new TextView(MainActivity.this);
                    tv.setText("(no activities)");
                    tv.setTextColor(Color.GRAY);
                    tv.setTextSize(14);
                    listBox.addView(tv);
                    setStatus("0 activities");
                    return;
                }

                for (int i = 0; i < acts.length; i++) {
                    final ActivityInfo ai = acts[i];
                    if (ai.name == null) continue;
                    final ComponentName cn = new ComponentName(pkg, ai.name);
                    String flags = (ai.exported ? "E" : "-") + (ai.enabled ? "N" : "D");
                    String label = flags + " " + shortName(pkg, ai.name);
                    final Button row = makeRow(label, null);
                    row.setOnClickListener(new View.OnClickListener() {
                        public void onClick(View v) { launchAndReport(cn, row); }
                    });
                    listBox.addView(row);
                }
                setStatus(pkg + ": " + acts.length + " activities");
            }
        });
    }

    private void showDeviceInfo() {
        runOnUiThread(new Runnable() {
            public void run() {
                clearList();
                String rep;
                try {
                    rep = buildDeviceReport();
                } catch (Throwable t) {
                    StringWriter sw = new StringWriter();
                    t.printStackTrace(new PrintWriter(sw));
                    rep = "collect failed:\n" + sw.toString();
                }
                if (output != null) output.setText(rep);
                setStatus("\u8bbe\u5907\u4fe1\u606f\uff08\u53ef\u957f\u6309\u590d\u5236\uff09");
            }
        });
    }

    // -------------------------------------------------------- device info

    private static String readFileHead(String path, int maxLines) {
        StringBuilder sb = new StringBuilder();
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader(path));
            String line;
            int n = 0;
            while ((line = br.readLine()) != null && n++ < maxLines) {
                sb.append(line).append('\n');
            }
        } catch (Throwable ignored) {
        } finally {
            if (br != null) try { br.close(); } catch (IOException ignored) { }
        }
        return sb.toString();
    }

    private String getAbi() {
        try {
            String abi = Build.CPU_ABI;
            String abi2 = Build.CPU_ABI2;
            if (abi2 != null && abi2.length() > 0 && !"unknown".equals(abi2)) {
                return abi + ", " + abi2;
            }
            return abi;
        } catch (Throwable ignored) {
        }
        return "?";
    }

    private String getIp() {
        try {
            List<NetworkInterface> nifs = Collections.list(NetworkInterface.getNetworkInterfaces());
            for (int i = 0; i < nifs.size(); i++) {
                NetworkInterface nif = nifs.get(i);
                if (nif.isLoopback() || !nif.isUp()) continue;
                String name = nif.getName();
                if (name != null && name.startsWith("p2p")) continue;
                List<InetAddress> addrs = Collections.list(nif.getInetAddresses());
                for (int j = 0; j < addrs.size(); j++) {
                    InetAddress a = addrs.get(j);
                    if (a instanceof Inet4Address && !a.isLoopbackAddress() && !a.isLinkLocalAddress()) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return "?";
    }

    private String buildDeviceReport() {
        StringBuilder sb = new StringBuilder();

        sb.append("=== BUILD ===\n");
        sb.append("BRAND       : ").append(Build.BRAND).append('\n');
        sb.append("MANUFACTURER: ").append(Build.MANUFACTURER).append('\n');
        sb.append("MODEL       : ").append(Build.MODEL).append('\n');
        sb.append("DEVICE      : ").append(Build.DEVICE).append('\n');
        sb.append("PRODUCT     : ").append(Build.PRODUCT).append('\n');
        sb.append("BOARD       : ").append(Build.BOARD).append('\n');
        sb.append("HARDWARE    : ").append(Build.HARDWARE).append('\n');
        sb.append("FINGERPRINT : ").append(Build.FINGERPRINT).append('\n');
        sb.append("DISPLAY     : ").append(Build.DISPLAY).append('\n');
        sb.append("TAGS        : ").append(Build.TAGS).append('\n');
        sb.append("TYPE        : ").append(Build.TYPE).append('\n');
        sb.append("ID          : ").append(Build.ID).append('\n');
        try {
            Object serial = Build.class.getField("SERIAL").get(null);
            if (serial != null) sb.append("SERIAL      : ").append(serial).append('\n');
        } catch (Throwable ignored) { }

        sb.append("\n=== ANDROID ===\n");
        sb.append("RELEASE     : ").append(Build.VERSION.RELEASE).append('\n');
        sb.append("SDK_INT     : ").append(Build.VERSION.SDK_INT).append('\n');
        try {
            sb.append("CODENAME    : ").append(Build.VERSION.CODENAME).append('\n');
            sb.append("INCREMENTAL : ").append(Build.VERSION.INCREMENTAL).append('\n');
        } catch (Throwable ignored) { }

        sb.append("\n=== CPU ===\n");
        sb.append("ABIS        : ").append(getAbi()).append('\n');
        sb.append("CORES       : ").append(Runtime.getRuntime().availableProcessors()).append('\n');

        sb.append("\n=== MEMORY ===\n");
        try {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            sb.append("Total       : ").append(mi.totalMem / (1024 * 1024)).append(" MB\n");
            sb.append("Avail       : ").append(mi.availMem / (1024 * 1024)).append(" MB\n");
            sb.append("HeapMax     : ").append(Runtime.getRuntime().maxMemory() / (1024 * 1024)).append(" MB\n");
        } catch (Throwable t) {
            sb.append("  err: ").append(String.valueOf(t)).append('\n');
        }

        sb.append("\n=== STORAGE ===\n");
        try {
            StatFs data = new StatFs(Environment.getDataDirectory().getPath());
            long total = (long) data.getBlockCount() * (long) data.getBlockSize();
            long avail = (long) data.getAvailableBlocks() * (long) data.getBlockSize();
            sb.append("Data total  : ").append(total / (1024 * 1024)).append(" MB\n");
            sb.append("Data avail  : ").append(avail / (1024 * 1024)).append(" MB\n");
        } catch (Throwable t) {
            sb.append("  err: ").append(String.valueOf(t)).append('\n');
        }

        sb.append("\n=== DISPLAY ===\n");
        try {
            DisplayMetrics dm = getResources().getDisplayMetrics();
            sb.append("Resolution  : ").append(dm.widthPixels).append(" x ").append(dm.heightPixels).append('\n');
            sb.append("Density     : ").append(dm.densityDpi).append(" dpi\n");
        } catch (Throwable ignored) { }

        sb.append("\n=== NETWORK ===\n");
        sb.append("IP          : ").append(getIp()).append('\n');
        try {
            List<NetworkInterface> nifs = Collections.list(NetworkInterface.getNetworkInterfaces());
            for (int i = 0; i < nifs.size(); i++) {
                NetworkInterface nif = nifs.get(i);
                if (nif.isLoopback() || !nif.isUp()) continue;
                byte[] mac = nif.getHardwareAddress();
                if (mac != null && mac.length == 6) {
                    sb.append("MAC(").append(nif.getName()).append(")  : ")
                            .append(String.format("%02X:%02X:%02X:%02X:%02X:%02X",
                                    mac[0], mac[1], mac[2], mac[3], mac[4], mac[5])).append('\n');
                }
            }
        } catch (Throwable ignored) { }

        sb.append("\n=== KERNEL ===\n");
        sb.append(readFileHead("/proc/version", 4));

        sb.append("\n=== PACKAGES ===\n");
        try {
            List<PackageInfo> all = getPackageManager().getInstalledPackages(0);
            int sys = 0, usr = 0;
            for (int i = 0; i < all.size(); i++) {
                PackageInfo pi = all.get(i);
                boolean system = pi.applicationInfo != null
                        && (pi.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                if (system) sys++; else usr++;
            }
            sb.append("Total: ").append(all.size())
                    .append("  (system ").append(sys).append(", user ").append(usr).append(")\n");
        } catch (Throwable t) {
            sb.append("  err: ").append(String.valueOf(t)).append('\n');
        }

        return sb.toString();
    }

    // -------------------------------------------------------- http server

    private void startHttpServer() {
        if (httpRunning) {
            setStatus("http already running: http://" + getIp() + ":" + HTTP_PORT + "/info");
            return;
        }
        final String ip = getIp();
        Thread t = new Thread(new Runnable() {
            public void run() {
                ServerSocket ss = null;
                try {
                    ss = new ServerSocket(HTTP_PORT);
                    httpRunning = true;
                    setStatus("http running: http://" + ip + ":" + HTTP_PORT + "/info");
                    while (true) {
                        Socket s = ss.accept();
                        try {
                            handleHttp(s);
                        } catch (Throwable ignored) {
                            try { s.close(); } catch (Throwable ignored2) { }
                        }
                    }
                } catch (Throwable e) {
                    httpRunning = false;
                    setStatus("http failed: " + String.valueOf(e));
                } finally {
                    if (ss != null) try { ss.close(); } catch (IOException ignored) { }
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }

    private static String param(String query, String key) {
        if (query == null || query.length() == 0) return null;
        String[] parts = query.split("&");
        for (int i = 0; i < parts.length; i++) {
            int eq = parts[i].indexOf('=');
            if (eq <= 0) continue;
            String k = parts[i].substring(0, eq);
            if (!k.equals(key)) continue;
            String v = parts[i].substring(eq + 1);
            try {
                return URLDecoder.decode(v, "UTF-8");
            } catch (Throwable t) {
                return v;
            }
        }
        return null;
    }

    private String dumpActivities(String pkg) {
        StringBuilder sb = new StringBuilder();
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(
                    pkg, PackageManager.GET_ACTIVITIES);
            sb.append("package: ").append(pkg)
                    .append("  version=").append(String.valueOf(pi.versionName)).append('\n');
            if (pi.activities == null || pi.activities.length == 0) {
                sb.append("(no activities)\n");
            } else {
                for (int i = 0; i < pi.activities.length; i++) {
                    ActivityInfo ai = pi.activities[i];
                    sb.append(String.format("%-58s exported=%s enabled=%s",
                            ai.name, String.valueOf(ai.exported), String.valueOf(ai.enabled)))
                            .append('\n');
                }
            }
        } catch (Throwable t) {
            sb.append("ERR ").append(String.valueOf(t)).append('\n');
        }
        return sb.toString();
    }

    private String dumpServices(String pkg) {
        StringBuilder sb = new StringBuilder();
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(pkg, 0);
            android.content.pm.ServiceInfo[] svcs = pi.services;
            if (svcs == null || svcs.length == 0) {
                sb.append("(no services)\n");
            } else {
                for (int i = 0; i < svcs.length; i++) {
                    sb.append(svcs[i].name).append('\n');
                }
            }
        } catch (Throwable t) {
            sb.append("ERR ").append(String.valueOf(t)).append('\n');
        }
        return sb.toString();
    }

    private boolean startSync(final Intent intent) {
        final boolean[] ok = new boolean[] { false };
        final CountDownLatch latch = new CountDownLatch(1);
        runOnUiThread(new Runnable() {
            public void run() {
                try {
                    Intent i = new Intent(intent);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                    ok[0] = true;
                } catch (Throwable t) {
                    ok[0] = false;
                } finally {
                    latch.countDown();
                }
            }
        });
        try {
            latch.await(6, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        }
        return ok[0];
    }

    private void handleHttp(Socket s) {
        String body;
        try {
            s.setSoTimeout(8000);
            InputStream in = s.getInputStream();
            StringBuilder reqLine = new StringBuilder();
            int c;
            int guard = 0;
            while ((c = in.read()) != -1 && guard++ < 4096) {
                if (c == '\n') break;
                if (c != '\r') reqLine.append((char) c);
            }
            String path = "/";
            String query = "";
            String[] parts = reqLine.toString().split(" ");
            if (parts.length >= 2) path = parts[1];
            int idx = path.indexOf('?');
            if (idx >= 0) {
                query = path.substring(idx + 1);
                path = path.substring(0, idx);
            }

            if (path.startsWith("/activities")) {
                String pkg = param(query, "pkg");
                body = pkg == null ? "usage: /activities?pkg=PACKAGE\n" : dumpActivities(pkg);
            } else if (path.startsWith("/services")) {
                String pkg = param(query, "pkg");
                body = pkg == null ? "usage: /services?pkg=PACKAGE\n" : dumpServices(pkg);
            } else if (path.startsWith("/launch")) {
                String cmp = param(query, "cmp");
                if (cmp == null) {
                    body = "usage: /launch?cmp=pkg/cls\n";
                } else {
                    int slash = cmp.indexOf('/');
                    if (slash <= 0) {
                        body = "bad cmp: " + cmp + "\n";
                    } else {
                        String pkg = cmp.substring(0, slash);
                        String cls = cmp.substring(slash + 1);
                        if (cls.startsWith(".")) cls = pkg + cls;
                        Intent i = new Intent();
                        i.setComponent(new ComponentName(pkg, cls));
                        boolean ok = startSync(i);
                        body = (ok ? "launched OK : " : "launch FAIL: ") + pkg + "/" + cls + "\n";
                    }
                }
            } else if (path.startsWith("/start")) {
                String action = param(query, "action");
                if (action == null) {
                    body = "usage: /start?action=android.settings.SETTINGS\n";
                } else {
                    boolean ok = startSync(new Intent(action));
                    body = (ok ? "started OK : " : "start FAIL: ") + action + "\n";
                }
            } else if (path.startsWith("/apps")) {
                StringBuilder sb = new StringBuilder();
                List<PackageInfo> all = getPackageManager().getInstalledPackages(0);
                for (int i = 0; i < all.size(); i++) {
                    PackageInfo pi = all.get(i);
                    boolean system = pi.applicationInfo != null
                            && (pi.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                    sb.append(system ? "S " : "U ").append(pi.packageName)
                            .append(' ').append(String.valueOf(pi.versionName)).append('\n');
                }
                body = sb.toString();
            } else if (path.startsWith("/cands")) {
                StringBuilder sb = new StringBuilder();
                List<ComponentName> cands = collectCandidates();
                for (int i = 0; i < cands.size(); i++) {
                    ComponentName cn = cands.get(i);
                    sb.append(i + 1).append(". ").append(cn.getPackageName())
                            .append('/').append(cn.getClassName()).append('\n');
                }
                if (sb.length() == 0) sb.append("(none)\n");
                body = sb.toString();
            } else if (path.startsWith("/ping")) {
                body = "pong " + System.currentTimeMillis() + "\n";
            } else if (path.startsWith("/info") || path.equals("/")) {
                body = buildDeviceReport();
            } else {
                body = "404\n";
            }
        } catch (Throwable e) {
            body = "ERR " + String.valueOf(e) + "\n";
        }

        try {
            byte[] b = body.getBytes("UTF-8");
            OutputStream out = s.getOutputStream();
            out.write(("HTTP/1.1 200 OK\r\n"
                    + "Content-Type: text/plain; charset=utf-8\r\n"
                    + "Content-Length: " + b.length + "\r\n"
                    + "Connection: close\r\n\r\n").getBytes("UTF-8"));
            out.write(b);
            out.flush();
            try { s.shutdownOutput(); } catch (Throwable ignored) { }
            try {
                s.setSoTimeout(400);
                byte[] drain = new byte[1024];
                InputStream din = s.getInputStream();
                int guard2 = 0;
                while (din.read(drain) > 0 && guard2++ < 64) { }
            } catch (Throwable ignored) { }
        } catch (IOException ignored) {
        } catch (Throwable ignored) {
        } finally {
            try { s.close(); } catch (Throwable ignored) { }
        }
    }
}