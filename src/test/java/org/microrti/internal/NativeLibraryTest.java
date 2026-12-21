package org.microrti.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The native library is found, loaded and answers. */
class NativeLibraryTest {
   @Test
   void theLibraryTellsItsVersion() {
      String version = Native.version();
      String project = System.getProperty("microrti.project.version");
      assertTrue(version.matches("\\d+\\.\\d+\\.\\d+.*"), version);
      assertTrue(project.equals(version) || project.equals(version + "-SNAPSHOT"),
         "the native library is " + version + ", the project " + project);
   }

   @Test
   void theLibraryNamesTheStandard() {
      assertEquals("IEEE 1516-2025", Native.hlaVersion());
   }

   @Test
   void aPlatformWithoutALibraryIsToldWhatTheBuildHolds() {
      assertTrue(NativeLoader.deliveredPlatforms().contains(NativeLoader.platform()), NativeLoader.platform());
      String message = NativeLoader.missing("plan9-mips", "Plan 9", "mips", java.util.Arrays.asList("linux-x86_64",
         "macos-aarch64"));
      assertTrue(message.contains("Plan 9 mips"), message);
      assertTrue(message.contains("org/microrti/native/plan9-mips/libmicrorti_java.so"), message);
      assertTrue(message.contains("linux-x86_64, macos-aarch64"), message);
      assertTrue(message.contains("-Dorg.microrti.native.path=<file>"), message);
      assertTrue(NativeLoader.missing("plan9-mips", "Plan 9", "mips", java.util.Collections.emptyList())
         .contains("no native library at all"));
      assertEquals("plan9-mips", NativeLoader.platform("Plan 9", "mips"));
   }

   @Test
   void platformsAreNamedAsInTheJar() {
      assertEquals("macos-aarch64", NativeLoader.platform("Mac OS X", "aarch64"));
      assertEquals("macos-x86_64", NativeLoader.platform("Mac OS X", "x86_64"));
      assertEquals("linux-x86_64", NativeLoader.platform("Linux", "amd64"));
      assertEquals("linux-aarch64", NativeLoader.platform("Linux", "aarch64"));
      assertEquals("windows-x86_64", NativeLoader.platform("Windows 11", "amd64"));
      assertEquals("windows-aarch64", NativeLoader.platform("Windows 11", "aarch64"));
      assertEquals("libmicrorti_java.dylib", NativeLoader.fileName("macos-aarch64"));
      assertEquals("libmicrorti_java.so", NativeLoader.fileName("linux-x86_64"));
      assertEquals("microrti_java.dll", NativeLoader.fileName("windows-x86_64"));
   }
}
