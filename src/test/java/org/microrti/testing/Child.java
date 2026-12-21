package org.microrti.testing;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/** A child process whose output lines a test waits for and whose input it writes. */
public final class Child {
   private final Process process;
   private final BlockingQueue<String> lines = new LinkedBlockingQueue<>();
   private final List<String> seen = Collections.synchronizedList(new ArrayList<>());

   public Child(Path directory, List<String> command) throws IOException {
      process = new ProcessBuilder(command).directory(directory.toFile()).redirectErrorStream(true).start();
      Thread reader = new Thread(() -> {
         try (BufferedReader output =
            new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            for (String line; (line = output.readLine()) != null; ) {
               lines.add(line);
            }
         } catch (IOException e) {
            // The process is gone.
         }
      });
      reader.setDaemon(true);
      reader.start();
   }

   /** The next output line the condition takes; the lines before it are skipped. */
   public String expectLine(String what, Predicate<String> accept) throws InterruptedException {
      long deadline = System.nanoTime() + 3 * Federate.WAIT_MILLIS * 1_000_000;
      while (true) {
         String line = lines.poll(Math.max(1, (deadline - System.nanoTime()) / 1_000_000), TimeUnit.MILLISECONDS);
         if (line == null) {
            throw new AssertionError("no line for " + what + "; output so far: " + seen);
         }
         seen.add(line);
         if (accept.test(line)) {
            return line;
         }
      }
   }

   /** Writes one line to the standard input of the process. */
   public void say(String line) throws IOException {
      OutputStream input = process.getOutputStream();
      input.write((line + System.lineSeparator()).getBytes(StandardCharsets.UTF_8));
      input.flush();
   }

   public void closeInput() throws IOException {
      process.getOutputStream().close();
   }

   /** Waits for the process to end and returns its exit code. */
   public int finish() throws InterruptedException {
      if (!process.waitFor(3 * Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS)) {
         process.destroyForcibly();
         throw new AssertionError("the process did not end; output so far: " + seen);
      }
      return process.exitValue();
   }

   /** Ends the process if it still runs. */
   public void stop() throws InterruptedException {
      process.destroy();
      if (!process.waitFor(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS)) {
         process.destroyForcibly();
      }
   }
}
