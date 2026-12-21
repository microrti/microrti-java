package org.microrti.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
      assertEquals("linux-musl-x86_64", NativeLoader.platform("Linux", "amd64", true));
      assertEquals("linux-musl-aarch64", NativeLoader.platform("Linux", "aarch64", true));
      assertEquals("libmicrorti_java.so", NativeLoader.fileName("linux-musl-x86_64"));
   }

   @Test
   void muslIsToldByItsDynamicLoader() {
      assertTrue(NativeLoader.isMusl("7f0e4c2d1000-7f0e4c2e4000 r-xp 00014000 08:01 1835 /lib/ld-musl-x86_64.so.1"));
      assertTrue(
         NativeLoader.isMusl("ffff8a1b0000-ffff8a240000 r-xp 00000000 fd:00 77 /usr/lib/libc.musl-aarch64.so.1"));
      assertFalse(NativeLoader.isMusl(
         "7f61a3c28000-7f61a3dbd000 r-xp 00028000 08:01 2228 /usr/lib/x86_64-linux-gnu/libc.so.6"));
      assertFalse(
         NativeLoader.isMusl("7f61a3c28000-7f61a3dbd000 r-xp 00028000 08:01 2228 /opt/ld-musl-tools/libc.so.6"));
      assertFalse(NativeLoader.isMusl("7ffd2b5e1000-7ffd2b602000 rw-p 00000000 00:00 0 [stack]"));
   }
}
