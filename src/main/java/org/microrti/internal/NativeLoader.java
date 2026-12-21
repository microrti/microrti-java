/*
 * Copyright 2026 The MicroRTI authors. Licensed under the Apache License, Version 2.0 (see LICENSE).
 */
package org.microrti.internal;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

/**
 * Finds and loads the native library of MicroRTI for Java.
 *
 * <p>The library is looked for in this order:
 * <ol>
 * <li>the file named by the system property {@value #PATH_PROPERTY}, for a library built from source;</li>
 * <li>the resource {@code org/microrti/native/<os>-<arch>/<file>} of the jar, copied to a temporary file
 * (or loaded where it is when the classes are in a directory).</li>
 * </ol>
 */
public final class NativeLoader {
   /** System property naming the library file to load instead of the one in the jar. */
   public static final String PATH_PROPERTY = "org.microrti.native.path";

   private static final String RESOURCE_ROOT = "/org/microrti/native/";

   private static boolean loaded;

   private NativeLoader() {
   }

   /** Loads the library once; the calls that follow do nothing. */
   static synchronized void load() {
      if (loaded) {
         return;
      }
      String path = System.getProperty(PATH_PROPERTY);
      if (path != null && !path.isEmpty()) {
         System.load(Paths.get(path).toAbsolutePath().toString());
      } else {
         loadFromResource();
      }
      loaded = true;
   }

   /** The directory of the library of this platform in the jar: {@code macos-aarch64} for example. */
   public static String platform() {
      return platform(System.getProperty("os.name", ""), System.getProperty("os.arch", ""));
   }

   static String platform(String osName, String osArch) {
      String os = osName.toLowerCase(Locale.ROOT);
      String arch = osArch.toLowerCase(Locale.ROOT);
      String system;
      if (os.startsWith("mac") || os.startsWith("darwin")) {
         system = "macos";
      } else if (os.startsWith("windows")) {
         system = "windows";
      } else if (os.startsWith("linux")) {
         system = "linux";
      } else {
         system = os.replaceAll("[^a-z0-9]+", "");
      }
      String processor;
      if (arch.equals("amd64") || arch.equals("x86_64") || arch.equals("x64")) {
         processor = "x86_64";
      } else if (arch.equals("aarch64") || arch.equals("arm64")) {
         processor = "aarch64";
      } else {
         processor = arch.replaceAll("[^a-z0-9_]+", "");
      }
      return system + "-" + processor;
   }

   /** The file name of the library on a platform: {@code libmicrorti_java.so} on Linux for example. */
   static String fileName(String platform) {
      if (platform.startsWith("windows-")) {
         return "microrti_java.dll";
      }
      if (platform.startsWith("macos-")) {
         return "libmicrorti_java.dylib";
      }
      return "libmicrorti_java.so";
   }

   private static void loadFromResource() {
      String platform = platform();
      String file = fileName(platform);
      String resource = RESOURCE_ROOT + platform + "/" + file;
      URL url = NativeLoader.class.getResource(resource);
      if (url == null) {
         throw new UnsatisfiedLinkError("MicroRTI for Java has no native library for this platform ("
            + System.getProperty("os.name") + " " + System.getProperty("os.arch") + "): the resource "
            + resource.substring(1) + " is not on the class path. Build the library from source (cargo build"
            + " --release in native/) and name the file with -D" + PATH_PROPERTY + "=<file>.");
      }
      if ("file".equals(url.getProtocol())) {
         try {
            System.load(Paths.get(url.toURI()).toAbsolutePath().toString());
            return;
         } catch (java.net.URISyntaxException | IllegalArgumentException e) {
            // Not a path the file system knows: copy it like a resource of a jar.
         }
      }
      Path copy;
      try (InputStream in = url.openStream()) {
         String suffix = file.substring(file.lastIndexOf('.'));
         copy = Files.createTempFile("microrti-java-", suffix);
         Files.copy(in, copy, StandardCopyOption.REPLACE_EXISTING);
      } catch (IOException e) {
         UnsatisfiedLinkError error = new UnsatisfiedLinkError(
            "cannot copy the native library of MicroRTI for Java to a temporary file: " + e.getMessage()
               + ". Name a copy of the library with -D" + PATH_PROPERTY + "=<file>.");
         error.initCause(e);
         throw error;
      }
      try {
         System.load(copy.toAbsolutePath().toString());
      } finally {
         // A loaded library can be removed from its directory, except on Windows: there it goes at exit.
         try {
            if (platform.startsWith("windows-") || !Files.deleteIfExists(copy)) {
               copy.toFile().deleteOnExit();
            }
         } catch (IOException | SecurityException e) {
            copy.toFile().deleteOnExit();
         }
      }
   }
}
