package org.microrti.testing;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** A program of the tests run in a virtual machine of its own, with the class path of the tests. */
public final class Jvm {
   /** What the program did: its exit code and everything it wrote. */
   public static final class Outcome {
      public final int exitCode;
      public final String output;

      Outcome(int exitCode, String output) {
         this.exitCode = exitCode;
         this.output = output;
      }

      @Override
      public String toString() {
         return "exit code " + exitCode + ", output:\n" + output;
      }
   }

   private Jvm() {
   }

   /**
    * Runs the {@code main} of a class and waits for the virtual machine to stop.
    *
    * @param options options of the virtual machine, before the class
    */
   public static Outcome run(List<String> options, Class<?> main, String... arguments)
      throws IOException, InterruptedException {
      String classPath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
      List<String> command = new ArrayList<>();
      command.add(Paths.get(System.getProperty("java.home"), "bin", "java").toString());
      command.addAll(options);
      command.addAll(Arrays.asList("-cp", classPath, main.getName()));
      command.addAll(Arrays.asList(arguments));
      Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
      StringBuilder output = new StringBuilder();
      Thread reader = new Thread(() -> {
         try {
            output.append(new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
         } catch (IOException e) {
            output.append(e);
         }
      });
      reader.start();
      if (!process.waitFor(6 * Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS)) {
         process.destroyForcibly();
         reader.join(5000);
         throw new AssertionError("the virtual machine did not stop: " + output);
      }
      reader.join(5000);
      return new Outcome(process.exitValue(), output.toString());
   }
}
