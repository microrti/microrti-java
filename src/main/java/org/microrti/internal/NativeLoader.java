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
 * <li>the resource {@code org/microrti/native/<os>-<arch>/<file>} of the jar, which holds one library per
 * platform. It is loaded where it is when the classes are in a directory, and from a copy otherwise: in the
 * directory named by the system property {@value #DIRECTORY_PROPERTY}, or in the directory of temporary
 * files.</li>
 * </ol>
 *
 * <p>On Windows a loaded library cannot be removed, so the copy has a name made from its content and is
 * used again by the next run; elsewhere the copy is removed as soon as it is loaded.
 *
 * <p>A Linux whose C library is musl (Alpine Linux for example) has libraries of its own, under
 * {@code linux-musl-<arch>}: the loader tells it by the dynamic loader of musl mapped into the virtual machine.
 * The library of musl needs {@code libgcc_s.so.1} (on Alpine Linux, the package {@code libgcc}).
 *
 * <p>A failure is remembered: every later attempt throws an {@link UnsatisfiedLinkError} with the same
 * explanation, so that it is never hidden behind a class that could not be initialized. Callers load the
 * library through {@link #load()} before they first touch {@code Native}.
 */
public final class NativeLoader {
   /** System property naming the library file to load instead of the one in the jar. */
   public static final String PATH_PROPERTY = "org.microrti.native.path";

   /**
    * System property naming the directory the library of the jar is copied to, for a machine whose
    * directory of temporary files cannot hold executable code.
    */
   public static final String DIRECTORY_PROPERTY = "org.microrti.native.directory";

   /** The platforms a jar of MicroRTI for Java can hold a library for. */
   private static final String[] PLATFORMS = {
      "linux-aarch64", "linux-musl-aarch64", "linux-musl-x86_64", "linux-x86_64", "macos-aarch64", "macos-x86_64",
      "windows-aarch64", "windows-x86_64",
   };

   private static final String RESOURCE_ROOT = "/org/microrti/native/";

   private static boolean loaded;

   /** Why the library could not be loaded, once it could not. */
   private static UnsatisfiedLinkError failure;

   private NativeLoader() {
   }

   /**
    * Loads the library once; the calls that follow do nothing, or throw again what the first one threw.
    *
    * @throws UnsatisfiedLinkError the library cannot be found or loaded; its message says why and what to do
    */
   static synchronized void load() {
      if (loaded) {
         return;
      }
      if (failure == null) {
         try {
            String path = System.getProperty(PATH_PROPERTY);
            if (path != null && !path.isEmpty()) {
               System.load(Paths.get(path).toAbsolutePath().toString());
            } else {
               loadFromResource();
            }
            loaded = true;
            return;
         } catch (UnsatisfiedLinkError e) {
            failure = e;
         } catch (RuntimeException e) {
            // A path the file system cannot name, a security manager that refuses: the library is not there.
            failure = linkError("cannot load the native library of MicroRTI for Java: " + e, e);
         }
      }
      throw linkError(failure.getMessage(), failure);
   }

   private static UnsatisfiedLinkError linkError(String message, Throwable cause) {
      UnsatisfiedLinkError error = new UnsatisfiedLinkError(message);
      error.initCause(cause);
      return error;
   }

   /** The directory of the library of this platform in the jar: {@code macos-aarch64} for example. */
   public static String platform() {
      String osName = System.getProperty("os.name", "");
      return platform(osName, System.getProperty("os.arch", ""),
         osName.toLowerCase(Locale.ROOT).startsWith("linux") && runsOnMusl());
   }

   static String platform(String osName, String osArch) {
      return platform(osName, osArch, false);
   }

   static String platform(String osName, String osArch, boolean musl) {
      String os = osName.toLowerCase(Locale.ROOT);
      String arch = osArch.toLowerCase(Locale.ROOT);
      String system;
      if (os.startsWith("mac") || os.startsWith("darwin")) {
         system = "macos";
      } else if (os.startsWith("windows")) {
         system = "windows";
      } else if (os.startsWith("linux")) {
         system = musl ? "linux-musl" : "linux";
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

   /** True when this virtual machine runs on the C library musl: its dynamic loader is mapped. */
   private static boolean runsOnMusl() {
      try (java.util.stream.Stream<String> mappings = Files.lines(Paths.get("/proc/self/maps"))) {
         return mappings.anyMatch(NativeLoader::isMusl);
      } catch (IOException | java.io.UncheckedIOException | SecurityException e) {
         return false;
      }
   }

   /** True for a line of {@code /proc/self/maps} that maps the dynamic loader (and C library) of musl. */
   static boolean isMusl(String mapping) {
      int file = mapping.lastIndexOf('/');
      return file >= 0 && (mapping.startsWith("ld-musl-", file + 1) || mapping.startsWith("libc.musl-", file + 1));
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

   /** The platforms whose library is on the class path, in alphabetical order. */
   public static java.util.List<String> deliveredPlatforms() {
      java.util.List<String> delivered = new java.util.ArrayList<>();
      for (String platform : PLATFORMS) {
         if (NativeLoader.class.getResource(RESOURCE_ROOT + platform + "/" + fileName(platform)) != null) {
            delivered.add(platform);
         }
      }
      return delivered;
   }

   /** What to tell when there is no library for a platform. */
   static String missing(String platform, String osName, String osArch, java.util.List<String> delivered) {
      return "MicroRTI for Java has no native library for this platform (" + osName + " " + osArch + ", looked for "
         + RESOURCE_ROOT.substring(1) + platform + "/" + fileName(platform) + " on the class path). "
         + (delivered.isEmpty() ? "This build holds no native library at all. "
            : "This build holds the libraries of: " + String.join(", ", delivered) + ". ")
         + "To use a library built from source (cargo build --release in native/), name its file with -D"
         + PATH_PROPERTY + "=<file>.";
   }

   private static void loadFromResource() {
      String platform = platform();
      String file = fileName(platform);
      URL url = NativeLoader.class.getResource(RESOURCE_ROOT + platform + "/" + file);
      if (url == null) {
         throw new UnsatisfiedLinkError(missing(platform, System.getProperty("os.name", "?"),
            System.getProperty("os.arch", "?"), deliveredPlatforms()));
      }
      if ("file".equals(url.getProtocol())) {
         try {
            System.load(Paths.get(url.toURI()).toAbsolutePath().toString());
            return;
         } catch (java.net.URISyntaxException | IllegalArgumentException e) {
            // Not a path the file system knows: copy it like a resource of a jar.
         }
      }
      try {
         byte[] library;
         java.net.URLConnection connection = url.openConnection();
         // Without the cache of jar files: the jar is closed with the stream, and with its class loader (a
         // jar left open cannot be removed or replaced on Windows).
         connection.setUseCaches(false);
         try (InputStream in = connection.getInputStream()) {
            library = in.readAllBytes();
         }
         String configured = System.getProperty(DIRECTORY_PROPERTY);
         Path directory = Paths.get(configured != null && !configured.isEmpty() ? configured
            : System.getProperty("java.io.tmpdir", "."));
         Files.createDirectories(directory);
         if (platform.startsWith("windows-")) {
            loadKept(directory, file, library);
         } else {
            loadAndRemove(directory, file, library);
         }
      } catch (IOException e) {
         UnsatisfiedLinkError error = new UnsatisfiedLinkError(
            "cannot copy the native library of MicroRTI for Java out of its jar: " + e + ". Name another directory"
               + " with -D" + DIRECTORY_PROPERTY + "=<directory>, or a copy of the library with -D" + PATH_PROPERTY
               + "=<file>.");
         error.initCause(e);
         throw error;
      }
   }

   private static String suffix(String file) {
      return file.substring(file.lastIndexOf('.'));
   }

   /**
    * Loads a copy of the library. A refusal tells where the copy is and how to put it elsewhere, and, on musl,
    * what the library needs of the system.
    */
   static void loadCopy(Path copy) {
      try {
         System.load(copy.toAbsolutePath().toString());
      } catch (UnsatisfiedLinkError e) {
         throw linkError(e.getMessage() + ". The native library of MicroRTI for Java was copied out of its jar to "
            + copy.toAbsolutePath().getParent() + "; if that directory does not allow executable code, name"
            + " another with -D" + DIRECTORY_PROPERTY + "=<directory>."
            + (platform().startsWith("linux-musl-")
               ? " On musl the library needs libgcc_s.so.1: on Alpine Linux, install the package libgcc." : ""),
            e);
      }
   }

   /** A copy under a name nobody can guess, removed once loaded: the loaded library does not need its file. */
   private static void loadAndRemove(Path directory, String file, byte[] library) throws IOException {
      Path copy = Files.createTempFile(directory, "microrti-java-", suffix(file));
      try {
         Files.write(copy, library);
         loadCopy(copy);
      } finally {
         try {
            Files.deleteIfExists(copy);
         } catch (IOException | SecurityException e) {
            copy.toFile().deleteOnExit();
         }
      }
   }

   /**
    * A copy that stays, under a name made from its content: a file with that name and that content is the
    * library already, also when another process has it loaded. A virtual machine loads one file in one class
    * loader only: each further class loader of this library in the same virtual machine takes the next name
    * ({@code -1}, {@code -2}...), which the next run finds again.
    */
   private static void loadKept(Path directory, String file, byte[] library) throws IOException {
      String name = "microrti-java-" + digest(library);
      for (int n = 0; n < 16; n++) {
         Path kept = directory.resolve(name + (n == 0 ? "" : "-" + n) + suffix(file));
         if (!holds(kept, library) && !place(directory, kept, library)) {
            // The name is taken by a file that cannot be replaced (loaded by another process): the next one.
            continue;
         }
         try {
            loadCopy(kept);
            return;
         } catch (UnsatisfiedLinkError e) {
            if (!String.valueOf(e.getMessage()).contains("another classloader")) {
               throw e;
            }
         }
      }
      Path own = Files.createTempFile(directory, "microrti-java-", suffix(file));
      Files.write(own, library);
      own.toFile().deleteOnExit();
      loadCopy(own);
   }

   /** Puts the library under this name; false when a file that cannot be replaced has it. */
   private static boolean place(Path directory, Path kept, byte[] library) throws IOException {
      Path fresh = Files.createTempFile(directory, "microrti-java-", ".tmp");
      try {
         Files.write(fresh, library);
         Files.move(fresh, kept, StandardCopyOption.REPLACE_EXISTING);
         return true;
      } catch (IOException e) {
         Files.deleteIfExists(fresh);
         return false;
      }
   }

   private static boolean holds(Path file, byte[] content) {
      try {
         return Files.isRegularFile(file) && Files.size(file) == content.length
            && java.util.Arrays.equals(Files.readAllBytes(file), content);
      } catch (IOException | SecurityException e) {
         return false;
      }
   }

   private static String digest(byte[] content) {
      try {
         byte[] hash = java.security.MessageDigest.getInstance("SHA-256").digest(content);
         StringBuilder text = new StringBuilder();
         for (int i = 0; i < 8; i++) {
            text.append(String.format("%02x", hash[i]));
         }
         return text.toString();
      } catch (java.security.NoSuchAlgorithmException e) {
         return Integer.toHexString(java.util.Arrays.hashCode(content));
      }
   }
}
