package com.limelight;

import java.io.IOException;
import java.util.logging.FileHandler;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

public class LimeLog {
    private static final Logger LOGGER = Logger.getLogger(LimeLog.class.getName());
    private static FileHandler fileHandler;

    public static void info(String msg) {
        LOGGER.info(msg);
    }
    
    public static void warning(String msg) {
        LOGGER.warning(msg);
    }
    
    public static void severe(String msg) {
        LOGGER.severe(msg);
    }
    
    public static synchronized void setFileHandler(String fileName) throws IOException {
        if (fileHandler != null) {
            return;
        }
        FileHandler handler = new FileHandler(fileName, true);
        handler.setFormatter(new SimpleFormatter());
        LOGGER.addHandler(handler);
        fileHandler = handler;
    }
}
