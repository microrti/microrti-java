package org.microrti;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.microrti.internal.NativeLoader;
import org.microrti.testing.Child;

/**
 * The examples, run as a user runs them, from their source files: the first federation of the README, the
 * chat alone on the embedded RTI, and the chat in one room with the {@code chat} federate of MicroRTI written
 * in Rust, through the {@code microrti} server.
 *
 * <p>The server and the Rust federate are the files named by the environment variables {@code MICRORTI_BIN}
 * and {@code MICRORTI_CHAT_BIN}, or the ones built in a checkout of the MicroRTI repository next to this
 * one; without them the second test is skipped.
 */
class ExamplesTest {
   private static final Path PROJECT = Paths.get(System.getProperty("microrti.project.directory", "."));

   private final List<Child> children = new ArrayList<>();

   @AfterEach
   void stop() throws InterruptedException {
      for (Child child : children) {
         child.stop();
      }
   }

   private Child start(String... command) throws Exception {
      Child child = new Child(PROJECT, Arrays.asList(command));
      children.add(child);
      return child;
   }

   /** The Java chat, started from its source file. */
   private Child javaChat(String name, String address) throws Exception {
      String classPath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
      return start(Paths.get(System.getProperty("java.home"), "bin", "java").toString(), "-cp", classPath,
         Paths.get("examples", "chat", "Chat.java").toString(), "--name", name, "--rti", address);
   }

   private static Path binary(String variable, String name) {
      String named = System.getenv(variable);
      if (named != null && !named.isEmpty()) {
         return Paths.get(named);
      }
      String file = NativeLoader.platform().startsWith("windows-") ? name + ".exe" : name;
      for (String profile : new String[] {"release", "debug"}) {
         Path built = PROJECT.resolveSibling("microrti").resolve("target").resolve(profile).resolve(file);
         if (Files.isExecutable(built)) {
            return built;
         }
      }
      return null;
   }

   @Test
   void theFirstFederationOfTheReadmeRuns() throws Exception {
      String classPath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
      Child hello = start(Paths.get(System.getProperty("java.home"), "bin", "java").toString(), "-cp", classPath,
         Paths.get("examples", "hello", "Hello.java").toString());
      hello.expectLine("the greeting", line -> line.equals("received: hello, federation"));
      assertEquals(0, hello.finish());
   }

   @Test
   void theChatRunsAloneOnTheEmbeddedRti() throws Exception {
      Child chat = javaChat("solo", "embedded:");
      chat.expectLine("the arrival", line -> line.startsWith("* solo joined Chat at embedded:"));
      chat.say("anybody here?");
      chat.closeInput();
      chat.expectLine("the departure", line -> line.equals("* left Chat and closed the room"));
      assertEquals(0, chat.finish());
   }

   @Test
   void theJavaChatAndTheRustChatShareARoom() throws Exception {
      Path server = binary("MICRORTI_BIN", "microrti");
      Path rustChat = binary("MICRORTI_CHAT_BIN", "chat");
      assumeTrue(server != null && rustChat != null, "no microrti and chat binaries: set MICRORTI_BIN and"
         + " MICRORTI_CHAT_BIN or build ../microrti");
      Child rti = start(server.toString(), "--log-level", "warn", "--listen", "tcp://127.0.0.1:0");
      String address = rti.expectLine("a listener", line -> line.startsWith("listening on "))
         .substring("listening on ".length()).trim();

      Child java = javaChat("java", address);
      java.expectLine("the arrival of the Java chat", line -> line.startsWith("* java joined Chat"));
      Child rust = start(rustChat.toString(), "--name", "rusty", "--rti", address);
      rust.expectLine("the arrival of the Rust chat", line -> line.startsWith("* rusty joined Chat"));
      // Each sees the participant object of the other.
      java.expectLine("the Rust participant", line -> line.equals("* rusty joined"));
      rust.expectLine("the Java participant", line -> line.equals("* java joined"));
      java.say("hello from Java, ça va ?");
      rust.expectLine("the line of Java", line -> line.equals("<java> hello from Java, ça va ?"));
      rust.say("hello from Rust");
      java.expectLine("the line of Rust", line -> line.equals("<rusty> hello from Rust"));
      rust.closeInput();
      java.expectLine("the departure of Rust", line -> line.equals("* rusty left"));
      assertEquals(0, rust.finish());
      java.closeInput();
      java.expectLine("the departure of Java", line -> line.equals("* left Chat and closed the room"));
      assertEquals(0, java.finish());
   }
}
