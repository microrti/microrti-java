package org.microrti.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import hla.rti1516_2025.FederateAmbassador;
import hla.rti1516_2025.RTIambassador;
import hla.rti1516_2025.exceptions.RTIexception;
import hla.rti1516_2025.exceptions.RTIinternalError;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * The generated code is up to date and leaves nothing out: every service and every callback of the
 * Federate Protocol has its Java method, every method of the two interfaces its message, every exception of
 * the standard its class.
 */
class GeneratedCodeTest {
   private static final Path PROJECT = Paths.get(System.getProperty("microrti.project.directory", "."));

   /** The alternatives of a {@code oneof} of a message of a protobuf file: the message types, in order. */
   private static List<String> alternatives(String file, String message) throws IOException {
      String text = new String(Files.readAllBytes(PROJECT.resolve("proto").resolve(file)), StandardCharsets.UTF_8);
      Matcher body = Pattern.compile("message\\s+" + message + "\\s*\\{\\s*oneof\\s+\\w+\\s*\\{(.*?)\\}", Pattern.DOTALL)
         .matcher(text);
      assertTrue(body.find(), message + " in " + file);
      List<String> types = new ArrayList<>();
      Matcher field = Pattern.compile("(\\w+)\\s+\\w+\\s*=\\s*\\d+\\s*;").matcher(body.group(1));
      while (field.find()) {
         types.add(field.group(1));
      }
      return types;
   }

   private static Set<String> keys(String[] table) {
      Set<String> keys = new TreeSet<>();
      for (String entry : table) {
         keys.add(entry.substring(0, entry.indexOf('=')));
      }
      return keys;
   }

   @Test
   void everyCallRequestHasItsMethod() throws IOException {
      List<String> requests = alternatives("RTIambassador.proto", "CallRequest");
      assertEquals(178, requests.size());
      Set<String> covered = keys(GeneratedTables.SERVICES);
      covered.addAll(Arrays.asList(GeneratedTables.HAND_WRITTEN_REQUESTS));
      assertEquals(new TreeSet<>(requests), covered);
      // The hand-written requests are the ones the native library refuses as raw calls, and no other.
      assertEquals(10, GeneratedTables.HAND_WRITTEN_REQUESTS.length);
   }

   @Test
   void everyMethodOfTheRtiAmbassadorIsImplemented() {
      int methods = RTIambassador.class.getDeclaredMethods().length;
      assertEquals(206, methods);
      assertEquals(methods, GeneratedTables.SERVICES.length + GeneratedTables.HAND_WRITTEN_METHODS.length);
      Set<String> distinct = new HashSet<>(Arrays.asList(GeneratedTables.HAND_WRITTEN_METHODS));
      for (String service : GeneratedTables.SERVICES) {
         distinct.add(service.substring(service.indexOf('=') + 1));
      }
      assertEquals(methods, distinct.size(), "no method is listed twice");
   }

   @Test
   void everyCallbackRequestHasItsMethod() throws IOException {
      List<String> callbacks = alternatives("FederateAmbassador.proto", "CallbackRequest");
      assertEquals(62, callbacks.size());
      assertEquals(new TreeSet<>(callbacks), keys(GeneratedTables.CALLBACKS));
      assertEquals(FederateAmbassador.class.getDeclaredMethods().length, GeneratedTables.CALLBACKS.length);
      assertEquals("ConnectionLost", callbacks.get(CallbackDispatcher.CONNECTION_LOST - 1));
   }

   @Test
   void everyExceptionOfTheStandardHasItsClass() throws Exception {
      Set<String> files = new TreeSet<>();
      try (Stream<Path> sources = Files.list(PROJECT.resolve("src/main/java/hla/rti1516_2025/exceptions"))) {
         sources.forEach(source -> files.add(source.getFileName().toString().replace(".java", "")));
      }
      assertTrue(files.remove("RTIexception"));
      assertEquals(100, files.size());
      assertEquals(files, new TreeSet<>(Arrays.asList(GeneratedTables.EXCEPTIONS)));
      for (String name : files) {
         RTIexception exception = Exceptions.create(name, "why");
         assertSame(Class.forName("hla.rti1516_2025.exceptions." + name), exception.getClass());
         assertEquals(name, exception.name());
         assertEquals("why", exception.getMessage());
      }
      RTIexception unknown = Exceptions.create("NoSuchException", "why");
      assertSame(RTIinternalError.class, unknown.getClass());
      assertEquals("NoSuchException: why", unknown.getMessage());
   }

   @Test
   void theGeneratedFilesAreUpToDate() throws Exception {
      Process generator = null;
      for (String python : new String[] {"python3", "python"}) {
         try {
            generator = new ProcessBuilder(python, PROJECT.resolve("tools").resolve("gen_java.py").toString(), "--check")
               .redirectErrorStream(true).start();
            break;
         } catch (IOException e) {
            // Not this name.
         }
      }
      assumeTrue(generator != null, "no Python to run tools/gen_java.py");
      String output = new String(generator.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
      assertTrue(generator.waitFor(60, TimeUnit.SECONDS), "the generator ends");
      assertEquals(0, generator.exitValue(), output);
   }
}
