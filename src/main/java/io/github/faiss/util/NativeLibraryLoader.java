package io.github.faiss.util;

import io.github.faiss.core.FaissException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Utility class for loading native FAISS JNI library.
 */
public class NativeLibraryLoader {
    private static final Logger logger = LoggerFactory.getLogger(NativeLibraryLoader.class);
    private static volatile boolean loaded = false;
    private static final Object lock = new Object();

    private static final String LIBRARY_NAME = "faiss_jni";

    /**
     * Load the native library. This method is idempotent.
     */
    public static void loadLibrary() {
        if (loaded) {
            return;
        }

        synchronized (lock) {
            if (loaded) {
                return;
            }

            try {
                // Try to load from java.library.path first
                System.loadLibrary(LIBRARY_NAME);
                logger.info("Loaded FAISS JNI library from java.library.path");
                loaded = true;
                return;
            } catch (UnsatisfiedLinkError e) {
                logger.debug("Could not load from java.library.path, trying embedded library", e);
            }

            // Try to load embedded library from JAR
            try {
                loadEmbeddedLibrary();
                loaded = true;
                logger.info("Loaded embedded FAISS JNI library");
            } catch (Exception e) {
                throw new FaissException.LibraryLoadException(
                    "Failed to load FAISS JNI library. Make sure libfaiss_jni is available.", e);
            }
        }
    }

    private static void loadEmbeddedLibrary() throws IOException {
        String osName = System.getProperty("os.name").toLowerCase();
        String osArch = System.getProperty("os.arch").toLowerCase();

        String libExtension;
        String platformDir;

        if (osName.contains("win")) {
            libExtension = ".dll";
            platformDir = "windows";
        } else if (osName.contains("mac")) {
            libExtension = ".dylib";
            platformDir = "macos";
        } else if (osName.contains("nix") || osName.contains("nux")) {
            libExtension = ".so";
            platformDir = "linux";
        } else {
            throw new UnsupportedOperationException("Unsupported platform: " + osName);
        }

        String archDir = osArch.contains("64") ? "x86_64" : osArch;
        String libraryPath = "/native/" + platformDir + "/" + archDir + "/" + LIBRARY_NAME + libExtension;

        try (InputStream is = NativeLibraryLoader.class.getResourceAsStream(libraryPath)) {
            if (is == null) {
                throw new FileNotFoundException("Native library not found in JAR: " + libraryPath);
            }

            // Extract to temp file
            Path tempFile = Files.createTempFile("faiss_jni_", libExtension);
            tempFile.toFile().deleteOnExit();

            Files.copy(is, tempFile, StandardCopyOption.REPLACE_EXISTING);
            System.load(tempFile.toAbsolutePath().toString());
        }
    }

    public static boolean isLoaded() {
        return loaded;
    }
}
