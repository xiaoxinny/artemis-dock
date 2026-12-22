package com.limelight;

import android.app.Application;
import android.widget.Toast;

import com.limelight.profiles.ProfilesManager;

import java.io.File;
import java.io.IOException;

public class ArtemisApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        if (BuildConfig.DEBUG) {
            try {
                LimeLog.setFileHandler(new File(getFilesDir(), "dock-debug.log").getAbsolutePath());
                LimeLog.info("Artemis Dock debug log started");
            } catch (IOException ignored) {
            }
        }
        ProfilesManager profilesManager = ProfilesManager.getInstance();
        if (!profilesManager.load(this)) {
            Toast.makeText(this, R.string.profile_manager_failed_to_load, Toast.LENGTH_LONG).show();
        }
    }
}
