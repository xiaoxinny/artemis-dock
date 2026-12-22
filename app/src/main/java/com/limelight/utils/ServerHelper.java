package com.limelight.utils;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.view.Display;
import android.widget.Toast;

import androidx.annotation.RequiresApi;
import androidx.preference.PreferenceManager;

import com.limelight.AppView;
import com.limelight.Game;
import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.ShortcutTrampoline;
import com.limelight.binding.PlatformBinding;
import com.limelight.computers.ComputerManagerService;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.HostHttpResponseException;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.preferences.PreferenceConfiguration;

import org.xmlpull.v1.XmlPullParserException;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.UnknownHostException;
import java.security.cert.CertificateEncodingException;
import java.util.ArrayList;

public class ServerHelper {
    public static final String CONNECTION_TEST_SERVER = "android.conntest.moonlight-stream.org";

    private static final String DOCK_LAST_PC_UUID_PREF = "dock_last_pc_uuid";
    private static final String DOCK_LAST_APP_NAME_PREF = "dock_last_app_name";
    private static final String DOCK_LAST_APP_UUID_PREF = "dock_last_app_uuid";
    private static final String DOCK_LAST_APP_ID_PREF = "dock_last_app_id";
    private static final String DOCK_LAST_APP_HDR_PREF = "dock_last_app_hdr";
    private static final String DOCK_LAUNCH_GUARD_DISPLAY_PREF = "dock_launch_guard_display_id";

    public static final class LastDockTarget {
        public final String pcUuid;
        public final String appName;
        public final String appUuid;
        public final int appId;
        public final boolean appHdr;

        public LastDockTarget(String pcUuid, String appName, String appUuid,
                              int appId, boolean appHdr) {
            this.pcUuid = pcUuid;
            this.appName = appName;
            this.appUuid = appUuid;
            this.appId = appId;
            this.appHdr = appHdr;
        }

        public NvApp toNvApp() {
            return new NvApp(appName, appUuid, appId, appHdr);
        }
    }

    public static void saveLastDockTarget(Context context, ComputerDetails computer, NvApp app) {
        if (context == null || computer == null || computer.uuid == null || app == null) {
            return;
        }
        SharedPreferences.Editor editor = PreferenceManager.getDefaultSharedPreferences(context).edit();
        editor.putString(DOCK_LAST_PC_UUID_PREF, computer.uuid);
        editor.putString(DOCK_LAST_APP_NAME_PREF, app.getAppName());
        editor.putString(DOCK_LAST_APP_UUID_PREF, app.getAppUUID());
        editor.putInt(DOCK_LAST_APP_ID_PREF, app.getAppId());
        editor.putBoolean(DOCK_LAST_APP_HDR_PREF, app.isHdrSupported());
        editor.apply();
    }

    public static LastDockTarget getLastDockTarget(Context context) {
        if (context == null) {
            return null;
        }
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        String pcUuid = prefs.getString(DOCK_LAST_PC_UUID_PREF, null);
        if (pcUuid == null || pcUuid.isEmpty()) {
            return null;
        }
        return new LastDockTarget(
                pcUuid,
                prefs.getString(DOCK_LAST_APP_NAME_PREF, null),
                prefs.getString(DOCK_LAST_APP_UUID_PREF, null),
                prefs.getInt(DOCK_LAST_APP_ID_PREF, 0),
                prefs.getBoolean(DOCK_LAST_APP_HDR_PREF, false));
    }

    public static void markDockLaunchGuard(Context context, int displayId) {
        if (context == null || displayId == Display.INVALID_DISPLAY) {
            return;
        }
        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .putInt(DOCK_LAUNCH_GUARD_DISPLAY_PREF, displayId)
                .apply();
    }

    public static int getDockLaunchGuardDisplayId(Context context) {
        if (context == null) {
            return Display.INVALID_DISPLAY;
        }
        return PreferenceManager.getDefaultSharedPreferences(context)
                .getInt(DOCK_LAUNCH_GUARD_DISPLAY_PREF, Display.INVALID_DISPLAY);
    }

    public static void clearDockLaunchGuardForDisplay(Context context, int displayId) {
        if (context != null && getDockLaunchGuardDisplayId(context) == displayId) {
            clearDockLaunchGuard(context);
        }
    }

    public static void clearDockLaunchGuard(Context context) {
        if (context == null) {
            return;
        }
        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .remove(DOCK_LAUNCH_GUARD_DISPLAY_PREF)
                .apply();
    }

    public static ComputerDetails.AddressTuple getCurrentAddressFromComputer(ComputerDetails computer) throws IOException {
        if (computer.activeAddress == null) {
            throw new IOException("No active address for "+computer.name);
        }
        return computer.activeAddress;
    }

    public static Intent createPcShortcutIntent(Activity parent, ComputerDetails computer) {
        Intent i = new Intent(parent, ShortcutTrampoline.class);
        i.putExtra(AppView.NAME_EXTRA, computer.name);
        i.putExtra(AppView.UUID_EXTRA, computer.uuid);
        i.setAction(Intent.ACTION_DEFAULT);
        return i;
    }

    public static Intent createAppShortcutIntent(Activity parent, ComputerDetails computer, NvApp app) {
        Intent i = new Intent(parent, ShortcutTrampoline.class);
        i.putExtra(AppView.NAME_EXTRA, computer.name);
        i.putExtra(AppView.UUID_EXTRA, computer.uuid);
        i.putExtra(Game.EXTRA_APP_NAME, app.getAppName());
        i.putExtra(Game.EXTRA_APP_UUID, app.getAppUUID());
        i.putExtra(Game.EXTRA_APP_ID, ""+app.getAppId());
        i.putExtra(Game.EXTRA_APP_HDR, app.isHdrSupported());
        i.setAction(Intent.ACTION_DEFAULT);
        return i;
    }
    public static Display getActiveDisplay(Context context, PreferenceConfiguration prefs) {
        Display secondary = getSecondaryDisplay(context);
        if (secondary != null && (prefs.enableFullExDisplay)) {
            return secondary;
        } else {
            return ((DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE)).getDisplay(Display.DEFAULT_DISPLAY);
        }
    }

    public static Display getSecondaryDisplay(Context context) {
        DisplayManager displayManager = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
        if (displayManager == null) {
            return null;
        }

        Display presentationDisplay = getFirstNonDefaultOnDisplay(
                displayManager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION));
        if (presentationDisplay != null) {
            return presentationDisplay;
        }

        return getFirstNonDefaultOnDisplay(displayManager.getDisplays());
    }

    private static Display getFirstNonDefaultOnDisplay(Display[] displays) {
        if (displays == null) {
            return null;
        }

        for (Display display : displays) {
            LimeLog.info(display.toString());
            if (display.getDisplayId() != Display.DEFAULT_DISPLAY
                    && display.getState() == Display.STATE_ON) {
                return display;
            }
        }

        return null;
    }

    public static Intent createStartIntent(Activity parent, NvApp app, ComputerDetails computer,
                                           ComputerManagerService.ComputerManagerBinder managerBinder,
                                           boolean withVDisplay) {
        Intent gameIntent = new Intent(parent, Game.class);
        PreferenceConfiguration prefConfig = PreferenceConfiguration.readPreferences(parent);
        Display secondaryDisplay = prefConfig.enableFullExDisplay ? getSecondaryDisplay(parent) : null;
        gameIntent.putExtra(Game.EXTRA_HOST, computer.activeAddress.address);
        gameIntent.putExtra(Game.EXTRA_PORT, computer.activeAddress.port);
        gameIntent.putExtra(Game.EXTRA_HTTPS_PORT, computer.httpsPort);
        gameIntent.putExtra(Game.EXTRA_APP_NAME, app.getAppName());
        gameIntent.putExtra(Game.EXTRA_APP_UUID, app.getAppUUID());
        gameIntent.putExtra(Game.EXTRA_APP_ID, app.getAppId());
        gameIntent.putExtra(Game.EXTRA_APP_HDR, app.isHdrSupported());
        gameIntent.putExtra(Game.EXTRA_UNIQUEID, managerBinder.getUniqueId());
        gameIntent.putExtra(Game.EXTRA_PC_UUID, computer.uuid);
        gameIntent.putExtra(Game.EXTRA_PC_NAME, computer.name);
        gameIntent.putExtra(Game.EXTRA_VDISPLAY, withVDisplay);
        gameIntent.putExtra(Game.EXTRA_SERVER_COMMANDS, (ArrayList<String>) computer.serverCommands);

        try {
            if (computer.serverCert != null) {
                gameIntent.putExtra(Game.EXTRA_SERVER_CERT, computer.serverCert.getEncoded());
            }
        } catch (CertificateEncodingException e) {
            e.printStackTrace();
        }

        if (secondaryDisplay != null) {
            int secondaryDisplayId = secondaryDisplay.getDisplayId();
            saveLastDockTarget(parent, computer, app);
            markDockLaunchGuard(parent, secondaryDisplayId);
            gameIntent.putExtra(Game.EXTRA_DISPLAY_ID, secondaryDisplayId);
            Intent touchpadIntent = new Intent(parent, ExternalDisplayControlActivity.class);
            touchpadIntent.putExtra(ExternalDisplayControlActivity.EXTRA_LAUNCH_INTENT, gameIntent);
            return touchpadIntent;
        }

        return gameIntent;
    }

    @RequiresApi(api = Build.VERSION_CODES.O)
    public static void doStart(
            Activity parent,
            NvApp app,
            ComputerDetails computer,
            ComputerManagerService.ComputerManagerBinder managerBinder,
            boolean withVDisplay
    ) {
        if (computer.state == ComputerDetails.State.OFFLINE || computer.activeAddress == null) {
            Toast.makeText(parent, parent.getString(R.string.pair_pc_offline), Toast.LENGTH_SHORT).show();
            return;
        }

        Intent intent = createStartIntent(parent, app, computer, managerBinder, withVDisplay);
        parent.startActivity(intent);
    }

    public static void doNetworkTest(final Activity parent) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                SpinnerDialog spinnerDialog = SpinnerDialog.displayDialog(parent,
                        parent.getResources().getString(R.string.nettest_title_waiting),
                        parent.getResources().getString(R.string.nettest_text_waiting),
                        false);

                int ret = MoonBridge.testClientConnectivity(CONNECTION_TEST_SERVER, 443, MoonBridge.ML_PORT_FLAG_ALL);
                spinnerDialog.dismiss();

                String dialogSummary;
                if (ret == MoonBridge.ML_TEST_RESULT_INCONCLUSIVE) {
                    dialogSummary = parent.getResources().getString(R.string.nettest_text_inconclusive);
                }
                else if (ret == 0) {
                    dialogSummary = parent.getResources().getString(R.string.nettest_text_success);
                }
                else {
                    dialogSummary = parent.getResources().getString(R.string.nettest_text_failure);
                    dialogSummary += MoonBridge.stringifyPortFlags(ret, "\n");
                }

                Dialog.displayDialog(parent,
                        parent.getResources().getString(R.string.nettest_title_done),
                        dialogSummary,
                        false);
            }
        }).start();
    }

    public static void doQuit(final Activity parent,
                              final NvHTTP httpConn,
                              final String appName,
                              final Runnable onComplete,
                              final Runnable onFail
    ) {
        parent.runOnUiThread(() -> Toast.makeText(parent, parent.getResources().getString(R.string.applist_quit_app) + " " + appName + "...", Toast.LENGTH_SHORT).show());
        new Thread(new Runnable() {
            @Override
            public void run() {
                String message;
                boolean failed = false;
                try {
                    if (httpConn.quitApp()) {
                        message = parent.getResources().getString(R.string.applist_quit_success) + " " + appName;
                    } else {
                        message = parent.getResources().getString(R.string.applist_quit_fail) + " " + appName;
                    }
                } catch (HostHttpResponseException e) {
                    failed = true;
                    if (e.getErrorCode() == 599) {
                        message = "This session wasn't started by this device," +
                                " so it cannot be quit. End streaming on the original " +
                                "device or the PC itself. (Error code: "+e.getErrorCode()+")";
                    }
                    else {
                        message = e.getMessage();
                    }
                } catch (UnknownHostException e) {
                    failed = true;
                    message = parent.getResources().getString(R.string.error_unknown_host);
                } catch (FileNotFoundException e) {
                    failed = true;
                    message = parent.getResources().getString(R.string.error_404);
                } catch (IOException | XmlPullParserException e) {
                    failed = true;
                    message = e.getMessage();
                    e.printStackTrace();
                } finally {
                    if (failed) {
                        if (onFail != null) {
                            onFail.run();
                        }
                    } else {
                        if (onComplete != null) {
                            onComplete.run();
                        }
                    }
                }

                final String toastMessage = message;
                parent.runOnUiThread(() -> Toast.makeText(parent, toastMessage, Toast.LENGTH_LONG).show());
            }
        }).start();

    }

    public static void doQuit(final Activity parent,
                              final ComputerDetails computer,
                              final NvApp app,
                              final ComputerManagerService.ComputerManagerBinder managerBinder,
                              final Runnable onComplete
    ) {
        try {
            NvHTTP httpConn = new NvHTTP(
                    ServerHelper.getCurrentAddressFromComputer(computer),
                    computer.httpsPort,
                    managerBinder.getUniqueId(),
                    computer.serverCert,
                    PlatformBinding.getCryptoProvider(parent)
            );
            doQuit(
                    parent,
                    httpConn,
                    app.getAppName(),
                    onComplete,
                    null
            );
        } catch (Exception e) {
            e.printStackTrace();

            final String toastMessage = e.getMessage();
            parent.runOnUiThread(() -> Toast.makeText(parent, toastMessage, Toast.LENGTH_LONG).show());
        }
    }
}
