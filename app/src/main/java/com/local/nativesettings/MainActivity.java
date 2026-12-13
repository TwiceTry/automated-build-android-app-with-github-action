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
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 閫氱敤绯荤粺璁剧疆璺虫澘 / 璁惧璇婃柇鍣ㄣ€? *
 * 鑳屾櫙锛氬緢澶氱數瑙嗙洅瀛愶紙灏ゅ叾杩愯惀鍟?OTT 瀹氬埗鏈猴級鎶?AOSP Settings 鐨? * MAIN+LAUNCHER 鍏ュ彛瑁佹帀浜嗭紝妗岄潰涓婃牴鏈湅涓嶅埌銆岃缃€嶃€傛湰 APK 鑷繁澹版槑
 * 涓€涓闈㈠叆鍙ｏ紝鐐瑰紑鍚庡啀鎶婄敤鎴烽€佽繘鐪熸鐨勭郴缁熻缃€? *
 * 涓庡崟闈剁偣鐗堟湰鐨勫尯鍒細涓嶅悓鍘傚晢鐨?settings 鍖呭悕/绫诲悕宸埆鏋佸ぇ
 * 锛坈om.android.settings / com.sumavision.settings / com.wasu.settings /
 *  com.android.tv.settings ...锛夛紝鎵€浠ヨ繖閲屼笉鍐欐锛岃€屾槸锛? *   1. 闈欐€佸€欓€夋竻鍗曢€愪釜灏濊瘯
 *   2. PackageManager 鍔ㄦ€佹灇涓炬墍鏈夎兘鍝嶅簲 ACTION_SETTINGS 鐨?Activity
 *   3. 鍏ㄩ儴澶辫触鏃堕€€鍥炲埌鍐呯疆璇婃柇椤?+ 灞€鍩熺綉 HTTP 淇℃伅鎺ュ彛
 *
 * 鍐呯疆璇婃柇椤典細鎶?Build.* / CPU / 鍐呭瓨 / 瀛樺偍 / 宸茶搴旂敤 鍏ㄩ儴鍒楀嚭鏉ワ紝
 * 骞朵笖鍙互寮€涓€涓?8099 绔彛鐨勫彧璇?HTTP 鏈嶅姟锛屾柟渚垮湪鐢佃剳涓婄洿鎺ュ彇璁惧淇℃伅
 * 鈥斺€斿湪娌℃湁 adb 鐨勬儏鍐典笅杩欐槸鍞竴鑳芥妸纭欢淇℃伅甯﹀嚭鏉ョ殑閫氶亾銆? */
public class MainActivity extends Activity {

    private static final int HTTP_PORT = 8099;

    private LinearLayout root;
    private TextView status;
    private TextView output;
    private ScrollView outputScroll;
    private boolean httpRunning = false;

    /** 甯歌鍘傚晢鐨?settings 鍏ュ彛锛屾寜鍛戒腑姒傜巼鎺掑簭銆?*/
    private static final String[][] STATIC_CANDIDATES = {
            // AOSP / 閫氱敤
            {"com.android.settings", "com.android.settings.Settings"},
            {"com.android.settings", "com.android.settings.SettingsActivity"},
            {"com.android.settings", "com.android.settings.MainSettings"},
            // Android TV 鍘熺敓
            {"com.android.tv.settings", "com.android.tv.settings.MainSettings"},
            {"com.android.tv.settings", "com.android.tv.settings.TvSettingsActivity"},
            // 鏂规鍟?            {"com.sumavision.settings", "com.sumavision.settings.Settings"},
            {"com.sumavision.settings", "com.sumavision.settings.MainActivity"},
            {"com.sumavision.tvsettings", "com.sumavision.tvsettings.Settings"},
            {"com.wasu.settings", "com.wasu.settings.Settings"},
            {"cn.com.wasu.settings", "cn.com.wasu.settings.Settings"},
            {"com.hisense.settings", "com.hisense.settings.Settings"},
            {"com.mstar.android.settings", "com.mstar.android.settings.Settings"},
            {"com.mediatek.settings", "com.mediatek.settings.Settings"},
            {"com.amlogic.settings", "com.amlogic.settings.Settings"},
            {"com.droidlogic.tvsettings", "com.droidlogic.tvsettings.MainActivity"},
            {"com.huawei.tvsettings", "com.huawei.tvsettings.MainActivity"},
            {"com.zte.settings", "com.zte.settings.Settings"},
            // 鍏滃簳
            {"com.android.settings", "com.android.settings.SubSettings"},
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        probeAndLaunch();
    }

    // ---------------------------------------------------------------- UI

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#101010"));

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(32), dp(24), dp(32), dp(24));
        scroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(this);
        title.setText("绯荤粺璁剧疆 / 璁惧璇婃柇");
        title.setTextColor(Color.WHITE);
        title.setTextSize(26);
        title.setPadding(0, 0, 0, dp(12));
        root.addView(title);

        status = new TextView(this);
        status.setTextColor(Color.parseColor("#8BC34A"));
        status.setTextSize(15);
        status.setPadding(0, 0, 0, dp(16));
        root.addView(status);

        addButton("鈶?鎵撳紑绯荤粺璁剧疆锛堣嚜鍔ㄦ帰娴嬶級", new View.OnClickListener() {
            public void onClick(View v) { probeAndLaunch(); }
        });
        addButton("鈶?鏋氫妇鍙敤璁剧疆鍏ュ彛", new View.OnClickListener() {
            public void onClick(View v) { listCandidates(); }
        });
        addButton("鈶?璁惧淇℃伅锛堢‖浠?+ 绯荤粺锛?, new View.OnClickListener() {
            public void onClick(View v) { showDeviceInfo(); }
        });
        addButton("鈶?宸插畨瑁呭簲鐢ㄦ竻鍗?, new View.OnClickListener() {
            public void onClick(View v) { showPackages(); }
        });
        addButton("鈶?鍚姩灞€鍩熺綉淇℃伅鎺ュ彛 :" + HTTP_PORT, new View.OnClickListener() {
            public void onClick(View v) { startHttpServer(); }
        });
        addButton("鈶?鎵撳紑寮€鍙戣€呴€夐」锛堣嫢瀛樺湪锛?, new View.OnClickListener() {
            public void onClick(View v) { openDeveloperOptions(); }
        });

        outputScroll = new ScrollView(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(420));
        slp.topMargin = dp(16);
        outputScroll.setLayoutParams(slp);
        outputScroll.setBackgroundColor(Color.parseColor("#1A1A1A"));

        output = new TextView(this);
        output.setTextColor(Color.parseColor("#DDDDDD"));
        output.setTextSize(13);
        output.setPadding(dp(16), dp(16), dp(16), dp(16));
        output.setTextIsSelectable(true);
        outputScroll.addView(output);
        root.addView(outputScroll);

        setContentView(scroll);
    }

    private void addButton(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setFocusable(true);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        root.addView(b, lp);
    }

    private void setStatus(String s) {
        if (status != null) status.setText(s);
    }

    private void append(String s) {
        if (output != null) {
            output.append(s);
            if (outputScroll != null) {
                outputScroll.post(new Runnable() {
                    public void run() { outputScroll.fullScroll(View.FOCUS_DOWN); }
                });
            }
        }
    }

    private void clearOutput() {
        if (output != null) output.setText("");
    }

    // ------------------------------------------------- settings probing

    /** 鏀堕泦鎵€鏈夊彲鑳界殑鐩爣锛氶潤鎬佹竻鍗?+ PackageManager 鍔ㄦ€佹灇涓俱€?*/
    private List<ComponentName> collectCandidates() {
        Set<ComponentName> out = new LinkedHashSet<ComponentName>();
        PackageManager pm = getPackageManager();

        // 1. 闈欐€佹竻鍗曪紝鍙繚鐣欑湡瀹炲瓨鍦ㄧ殑
        for (String[] c : STATIC_CANDIDATES) {
            ComponentName cn = new ComponentName(c[0], c[1]);
            try {
                pm.getActivityInfo(cn, 0);
                out.add(cn);
            } catch (Exception ignored) {
            }
        }

        // 2. 鍔ㄦ€侊細鎵€鏈夎兘鍝嶅簲 ACTION_SETTINGS 鐨?Activity
        try {
            Intent i = new Intent(Settings.ACTION_SETTINGS);
            List<ResolveInfo> ris = pm.queryIntentActivities(i, 0);
            for (ResolveInfo ri : ris) {
                if (ri.activityInfo != null) {
                    out.add(new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name));
                }
            }
        } catch (Throwable ignored) {
        }

        // 3. 鍔ㄦ€侊細浠讳綍鍖呭悕閲屽甫 "settings" 骞朵笖瀵煎嚭 Activity 鐨?        try {
            List<PackageInfo> pkgs = pm.getInstalledPackages(PackageManager.GET_ACTIVITIES);
            for (PackageInfo pi : pkgs) {
                if (pi.packageName == null) continue;
                String p = pi.packageName.toLowerCase();
                if (!p.contains("setting")) continue;
                if (pi.activities == null) continue;
                for (ActivityInfo ai : pi.activities) {
                    if (ai.exported && ai.name != null
                            && (ai.name.endsWith(".Settings")
                            || ai.name.endsWith("SettingsActivity")
                            || ai.name.endsWith("MainSettings")
                            || ai.name.endsWith("MainActivity"))) {
                        out.add(new ComponentName(pi.packageName, ai.name));
                    }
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

    /** 渚濇灏濊瘯锛屽懡涓嵆杩涘叆銆?*/
    private void probeAndLaunch() {
        setStatus("姝ｅ湪鎺㈡祴绯荤粺璁剧疆鍏ュ彛鈥?);
        List<ComponentName> cands = collectCandidates();
        if (cands.isEmpty()) {
            setStatus("鏈壘鍒颁换浣曡缃叆鍙ｏ紱宸叉墦寮€璇婃柇椤点€?);
            showDeviceInfo();
            return;
        }
        for (ComponentName cn : cands) {
            Intent i = new Intent();
            i.setComponent(cn);
            if (tryStart(i)) {
                setStatus("宸茶繘鍏ワ細" + cn.flattenToShortString());
                return;
            }
        }
        // 鏄惧紡缁勪欢鍏ㄥけ璐ワ紝璇?action
        String[] actions = {
                Settings.ACTION_SETTINGS,
                Settings.ACTION_WIFI_SETTINGS,
                Settings.ACTION_DEVICE_INFO_SETTINGS,
        };
        for (String a : actions) {
            if (tryStart(new Intent(a))) {
                setStatus("宸查€氳繃 action 杩涘叆锛? + a);
                return;
            }
        }
        setStatus("鍏ㄩ儴鍏ュ彛琚郴缁熸嫆缁濓紙" + cands.size() + " 涓€欓€夛級銆傚凡鎵撳紑璇婃柇椤点€?);
        showDeviceInfo();
    }

    private void listCandidates() {
        clearOutput();
        append("=== 闈欐€?+ 鍔ㄦ€佸€欓€?===\n");
        List<ComponentName> cands = collectCandidates();
        if (cands.isEmpty()) {
            append("锛堢┖锛塡n");
        } else {
            int n = 1;
            for (ComponentName cn : cands) {
                append(String.format("%2d. %s/%s\n", n++, cn.getPackageName(), cn.getClassName()));
            }
        }
        append("\n=== 鎵€鏈夊寘鍚嶅惈 setting 鐨勫寘 ===\n");
        try {
            for (PackageInfo pi : getPackageManager().getInstalledPackages(0)) {
                if (pi.packageName.toLowerCase().contains("setting")) {
                    append("  " + pi.packageName + "  v" + pi.versionName + "\n");
                }
            }
        } catch (Throwable t) {
            append("  鏋氫妇澶辫触: " + t + "\n");
        }
        setStatus("鍊欓€?" + cands.size() + " 涓?);
    }

    private void openDeveloperOptions() {
        String[] actions = {
                "android.settings.APPLICATION_DEVELOPMENT_SETTINGS",
                Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS,
        };
        for (String a : actions) {
            try {
                if (tryStart(new Intent(a))) {
                    setStatus("宸叉墦寮€寮€鍙戣€呴€夐」: " + a);
                    return;
                }
            } catch (Throwable ignored) {
            }
        }
        // 鐩存帴鎬?SubSettings
        ComponentName cn = new ComponentName("com.android.settings",
                "com.android.settings.SubSettings");
        try {
            Intent i = new Intent();
            i.setComponent(cn);
            i.putExtra(":settings:show_fragment",
                    "com.android.settings.DevelopmentSettings");
            if (tryStart(i)) {
                setStatus("宸查€氳繃 SubSettings 鎵撳紑寮€鍙戣€呴€夐」");
                return;
            }
        } catch (Throwable ignored) {
        }
        setStatus("寮€鍙戣€呴€夐」鍏ュ彛涓嶅彲鐢紙鍙兘琚浐浠剁Щ闄わ級");
    }

    // ------------------------------------------------------- device info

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
            if (Build.VERSION.SDK_INT >= 21) {
                String[] abis = Build.SUPPORTED_ABIS;
                if (abis != null && abis.length > 0) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < abis.length; i++) {
                        if (i > 0) sb.append(", ");
                        sb.append(abis[i]);
                    }
                    return sb.toString();
                }
            }
            return Build.CPU_ABI;
        } catch (Throwable t) {
            return "?";
        }
    }

    private String getIp() {
        try {
            for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (nif.isLoopback() || !nif.isUp()) continue;
                for (InetAddress a : Collections.list(nif.getInetAddresses())) {
                    if (a instanceof Inet4Address
                            && !a.isLoopbackAddress()
                            && !a.isLinkLocalAddress()) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return "?";
    }

    /** 姹囨€绘垚绾枃鏈紝璇婃柇椤靛拰 HTTP 鎺ュ彛鍏辩敤銆?*/
    private String buildDeviceReport() {
        StringBuilder sb = new StringBuilder();

        sb.append("=== BUILD ===\n");
        sb.append("BRAND      : ").append(Build.BRAND).append('\n');
        sb.append("MANUFACTURER: ").append(Build.MANUFACTURER).append('\n');
        sb.append("MODEL      : ").append(Build.MODEL).append('\n');
        sb.append("DEVICE     : ").append(Build.DEVICE).append('\n');
        sb.append("PRODUCT    : ").append(Build.PRODUCT).append('\n');
        sb.append("BOARD      : ").append(Build.BOARD).append('\n');
        sb.append("HARDWARE   : ").append(Build.HARDWARE).append('\n');
        sb.append("FINGERPRINT: ").append(Build.FINGERPRINT).append('\n');
        sb.append("DISPLAY    : ").append(Build.DISPLAY).append('\n');
        sb.append("TAGS       : ").append(Build.TAGS).append('\n');
        sb.append("TYPE       : ").append(Build.TYPE).append('\n');
        sb.append("HOST       : ").append(Build.HOST).append('\n');
        sb.append("ID         : ").append(Build.ID).append('\n');
        // Build.SERIAL 鍦?API 33 鐨?android.jar 閲屽凡绉婚櫎锛岀敤鍙嶅皠鎷匡紝閬垮厤缂栬瘧鏈熸姤閿欍€?        try {
            Object serial = Build.class.getField("SERIAL").get(null);
            if (serial != null) sb.append("SERIAL     : ").append(serial).append('\n');
        } catch (Throwable ignored) { }

        sb.append("\n=== ANDROID ===\n");
        sb.append("RELEASE    : ").append(Build.VERSION.RELEASE).append('\n');
        sb.append("SDK_INT    : ").append(Build.VERSION.SDK_INT).append('\n');
        try {
            sb.append("CODENAME   : ").append(Build.VERSION.CODENAME).append('\n');
            sb.append("INCREMENTAL: ").append(Build.VERSION.INCREMENTAL).append('\n');
        } catch (Throwable ignored) { }
        if (Build.VERSION.SDK_INT >= 23) {
            try {
                sb.append("PATCH      : ").append(Build.VERSION.SECURITY_PATCH).append('\n');
            } catch (Throwable ignored) { }
        }

        sb.append("\n=== CPU ===\n");
        sb.append("ABIS       : ").append(getAbi()).append('\n');
        sb.append("CORES      : ").append(Runtime.getRuntime().availableProcessors()).append('\n');

        sb.append("\n=== MEMORY ===\n");
        try {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            sb.append("Total      : ").append(mi.totalMem / (1024 * 1024)).append(" MB\n");
            sb.append("Avail      : ").append(mi.availMem / (1024 * 1024)).append(" MB\n");
            sb.append("LowMemory  : ").append(mi.lowMemory).append('\n');
            sb.append("HeapMax    : ").append(Runtime.getRuntime().maxMemory() / (1024 * 1024)).append(" MB\n");
        } catch (Throwable t) {
            sb.append("  err: ").append(t).append('\n');
        }

        sb.append("\n=== STORAGE ===\n");
        try {
            StatFs data = new StatFs(Environment.getDataDirectory().getPath());
            long total = (long) data.getBlockCount() * data.getBlockSize();
            long avail = (long) data.getAvailableBlocks() * data.getBlockSize();
            sb.append("Data  total: ").append(total / (1024 * 1024)).append(" MB\n");
            sb.append("Data  avail: ").append(avail / (1024 * 1024)).append(" MB\n");
        } catch (Throwable t) {
            sb.append("  data err: ").append(t).append('\n');
        }

        sb.append("\n=== DISPLAY ===\n");
        try {
            DisplayMetrics dm = getResources().getDisplayMetrics();
            sb.append("Resolution : ").append(dm.widthPixels).append(" x ").append(dm.heightPixels).append('\n');
            sb.append("Density    : ").append(dm.densityDpi).append(" dpi\n");
        } catch (Throwable ignored) { }

        sb.append("\n=== NETWORK ===\n");
        sb.append("IP         : ").append(getIp()).append('\n');
        try {
            for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (nif.isLoopback() || !nif.isUp()) continue;
                byte[] mac = nif.getHardwareAddress();
                if (mac != null && mac.length == 6) {
                    sb.append("MAC(").append(nif.getName()).append(") : ")
                            .append(String.format("%02X:%02X:%02X:%02X:%02X:%02X",
                                    mac[0], mac[1], mac[2], mac[3], mac[4], mac[5])).append('\n');
                }
            }
        } catch (Throwable ignored) { }

        sb.append("\n=== KERNEL (/proc/version) ===\n");
        sb.append(readFileHead("/proc/version", 4));

        sb.append("\n=== CPUINFO (head) ===\n");
        sb.append(readFileHead("/proc/cpuinfo", 24));

        sb.append("\n=== PACKAGES ===\n");
        try {
            List<PackageInfo> all = getPackageManager().getInstalledPackages(0);
            int sys = 0, usr = 0;
            for (PackageInfo pi : all) {
                boolean system = (pi.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                if (system) sys++; else usr++;
            }
            sb.append("Total: ").append(all.size())
                    .append("  (system ").append(sys).append(", user ").append(usr).append(")\n");
        } catch (Throwable t) {
            sb.append("  err: ").append(t).append('\n');
        }

        return sb.toString();
    }

    private void showDeviceInfo() {
        setStatus("璁惧淇℃伅锛堝彲闀挎寜閫変腑澶嶅埗锛?);
        clearOutput();
        String rep;
        try {
            rep = buildDeviceReport();
        } catch (Throwable t) {
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            rep = "閲囬泦澶辫触:\n" + sw.toString();
        }
        append(rep);
        append("\n鎻愮ず锛氱偣銆屸懁 鍚姩灞€鍩熺綉淇℃伅鎺ュ彛銆嶅悗锛屽彲鍦ㄧ數鑴戞祻瑙堝櫒鎵撳紑\n");
        append("http://" + getIp() + ":" + HTTP_PORT + "/info 鐩存帴鍙栧埌鍚屾牱鍐呭銆俓n");
    }

    private void showPackages() {
        setStatus("宸插畨瑁呭簲鐢?);
        clearOutput();
        try {
            List<PackageInfo> all = getPackageManager().getInstalledPackages(0);
            Collections.sort(all, new java.util.Comparator<PackageInfo>() {
                public int compare(PackageInfo a, PackageInfo b) {
                    return a.packageName.compareToIgnoreCase(b.packageName);
                }
            });
            for (PackageInfo pi : all) {
                boolean system = pi.applicationInfo != null
                        && (pi.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                append(String.format("%s %-42s %s\n",
                        system ? "[S]" : "[U]", pi.packageName, pi.versionName));
            }
        } catch (Throwable t) {
            append("鏋氫妇澶辫触: " + t + "\n");
        }
    }

    // ------------------------------------------------------- http server

    private void startHttpServer() {
        if (httpRunning) {
            setStatus("鎺ュ彛宸插湪杩愯: http://" + getIp() + ":" + HTTP_PORT + "/info");
            return;
        }
        final String ip = getIp();
        Thread t = new Thread(new Runnable() {
            public void run() {
                ServerSocket ss = null;
                try {
                    ss = new ServerSocket(HTTP_PORT);
                    httpRunning = true;
                    runOnUiThread(new Runnable() {
                        public void run() {
                            setStatus("灞€鍩熺綉鎺ュ彛宸插惎鍔? http://" + ip + ":" + HTTP_PORT + "/info");
                            append("\n[HTTP] listening on 0.0.0.0:" + HTTP_PORT + "\n");
                            append("[HTTP] GET /info   璁惧涓庣郴缁熶俊鎭痋n");
                            append("[HTTP] GET /apps   宸插畨瑁呭簲鐢╘n");
                            append("[HTTP] GET /ping   瀛樻椿鎺㈡祴\n");
                        }
                    });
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
                    final String msg = String.valueOf(e);
                    runOnUiThread(new Runnable() {
                        public void run() { setStatus("鎺ュ彛鍚姩澶辫触: " + msg); }
                    });
                } finally {
                    if (ss != null) try { ss.close(); } catch (IOException ignored) { }
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }

    private void handleHttp(Socket s) {
        String body;
        try {
            InputStream in = s.getInputStream();
            StringBuilder reqLine = new StringBuilder();
            int c;
            while ((c = in.read()) != -1) {
                if (c == '\n') break;
                if (c != '\r') reqLine.append((char) c);
            }
            String path = "/";
            String[] parts = reqLine.toString().split(" ");
            if (parts.length >= 2) path = parts[1];

            int idx = path.indexOf('?');
            if (idx > 0) path = path.substring(0, idx);

            if (path.startsWith("/apps")) {
                StringBuilder sb = new StringBuilder();
                for (PackageInfo pi : getPackageManager().getInstalledPackages(0)) {
                    boolean system = pi.applicationInfo != null
                            && (pi.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                    sb.append(system ? "S " : "U ").append(pi.packageName)
                            .append(' ').append(String.valueOf(pi.versionName)).append('\n');
                }
                body = sb.toString();
            } else if (path.startsWith("/ping")) {
                body = "pong " + System.currentTimeMillis() + "\n";
            } else if (path.startsWith("/info") || path.equals("/")) {
                body = buildDeviceReport();
            } else {
                body = "404\n";
            }
        } catch (Throwable e) {
            body = "ERR " + e + "\n";
        }

        byte[] b = body.getBytes("UTF-8");
        OutputStream out = s.getOutputStream();
        out.write(("HTTP/1.1 200 OK\r\n"
                + "Content-Type: text/plain; charset=utf-8\r\n"
                + "Content-Length: " + b.length + "\r\n"
                + "Connection: close\r\n\r\n").getBytes("UTF-8"));
        out.write(b);
        out.flush();
        s.close();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
    }
}