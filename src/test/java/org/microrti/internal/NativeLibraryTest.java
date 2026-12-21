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
