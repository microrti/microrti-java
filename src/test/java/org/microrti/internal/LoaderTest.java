package org.microrti.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.microrti.testing.LoaderProbe;

/** What the loader of the native library tells when it cannot load it, and the library taken from a jar. */
class LoaderTest {
   /** Runs the probe in a virtual machine of its own with these options; returns its output. */
   private static String probe(String... options) throws Exception {
      String classPath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
      List<String> command = new ArrayList<>();
      command.add(Paths.get(System.getProperty("java.home"), "bin", "java").toString());
      command.addAll(Arrays.asList(options));
      command.addAll(Arrays.asList("-cp", classPath, LoaderProbe.class.getName()));
      Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
      byte[] output = process.getInputStream().readAllBytes();
      assertTrue(process.waitFor(60, TimeUnit.SECONDS), "the probe ends");
      String text = new String(output, StandardCharsets.UTF_8);
      assertEquals(0, process.exitValue(), text);
      return text;
   }

   @Test
   void everyAttemptOnAPlatformWithoutALibraryTellsWhy() throws Exception {
      String output = probe("-Dos.arch=riscv64");
      // The factory answers without a library; each later attempt says what is missing, not that a class
      // could not be initialized.
      assertTrue(output.contains("version: unknown"), output);
      String why = "has no native library for this platform";
      for (String line : new String[] {"ambassador 1: ", "ambassador 2: ", "embedded: "}) {
         String told = Arrays.stream(output.split("\\R")).filter(l -> l.startsWith(line)).findFirst().orElse("");
         assertTrue(told.contains(why) && told.contains("riscv64"), output);
      }
   }

   @Test
   void aLibraryTheSystemRefusesNamesTheDirectoryOfItsCopy(@TempDir Path directory) throws IOException {
      Path copy = directory.resolve("microrti-java-refused" + (NativeLoader.platform().startsWith("windows-")
         ? ".dll" : ".so"));
      Files.write(copy, "not a library".getBytes(StandardCharsets.UTF_8));
      UnsatisfiedLinkError refused = assertThrows(UnsatisfiedLinkError.class, () -> NativeLoader.loadCopy(copy));
      String message = refused.getMessage();
      assertTrue(message.contains(copy.toAbsolutePath().getParent().toString()), message);
      assertTrue(message.contains("-D" + NativeLoader.DIRECTORY_PROPERTY + "=<directory>"), message);
      assertTrue(refused.getCause() instanceof UnsatisfiedLinkError, message);
   }

   /** A jar of the classes and libraries of this build, as the one a user has. */
   private static Path jarOfTheBuild(Path directory) throws Exception {
      Path classes = Paths.get(NativeLoader.class.getProtectionDomain().getCodeSource().getLocation().toURI());
      Path jar = directory.resolve("microrti.jar");
      List<Path> files;
      try (Stream<Path> walk = Files.walk(classes)) {
         files = walk.filter(Files::isRegularFile).sorted().collect(Collectors.toList());
      }
      try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(jar))) {
         for (Path file : files) {
            out.putNextEntry(new ZipEntry(classes.relativize(file).toString().replace('\\', '/')));
            Files.copy(file, out);
            out.closeEntry();
         }
      }
      return jar;
   }

   @Test
   void twoClassLoadersOfTheJarEachHaveTheirLibrary(@TempDir Path directory) throws Exception {
      Path jar = jarOfTheBuild(directory);
      // Two class loaders alive together, as two plugins of one application: each loads its own library.
      URL[] path = {jar.toUri().toURL()};
      try (URLClassLoader first = new URLClassLoader(path, ClassLoader.getPlatformClassLoader());
         URLClassLoader second = new URLClassLoader(path, ClassLoader.getPlatformClassLoader())) {
         List<AutoCloseable> opened = new ArrayList<>();
         try {
            for (URLClassLoader loader : Arrays.asList(first, second)) {
               Class<?> embeddedRti = Class.forName("org.microrti.EmbeddedRti", true, loader);
               assertTrue(embeddedRti.getClassLoader() == loader, "the class comes from the jar");
               AutoCloseable embedded = (AutoCloseable) embeddedRti.getConstructor().newInstance();
               opened.add(embedded);
               Object rti = embeddedRti.getMethod("ambassador").invoke(embedded);
               Class<?> ambassador = Class.forName("org.microrti.MicroRtiAmbassador", true, loader);
               opened.add((AutoCloseable) rti);
               assertEquals(Boolean.FALSE, ambassador.getMethod("isConnected").invoke(rti));
            }
         } finally {
            for (int i = opened.size() - 1; i >= 0; i--) {
               opened.get(i).close();
            }
         }
      }
   }
}
