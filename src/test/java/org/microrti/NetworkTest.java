package org.microrti;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import hla.rti1516_2025.AttributeHandleValueMap;
import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.ConfigurationResult;
import hla.rti1516_2025.ObjectInstanceHandle;
import hla.rti1516_2025.ParameterHandleValueMap;
import hla.rti1516_2025.RTIambassador;
import hla.rti1516_2025.ResignAction;
import hla.rti1516_2025.RtiConfiguration;
import hla.rti1516_2025.RtiFactoryFactory;
import hla.rti1516_2025.auth.HLAplainTextPassword;
import hla.rti1516_2025.exceptions.ConnectionFailed;
import hla.rti1516_2025.exceptions.FederatesCurrentlyJoined;
import hla.rti1516_2025.exceptions.NotConnected;
import hla.rti1516_2025.exceptions.RTIexception;
import hla.rti1516_2025.exceptions.Unauthorized;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.microrti.internal.NativeLoader;
import org.microrti.testing.Child;
import org.microrti.testing.ExitTwoProbe;
import org.microrti.testing.Federate;
import org.microrti.testing.Fleet;
import org.microrti.testing.Foms;
import org.microrti.testing.Jvm;
import org.microrti.testing.Recorder;
import org.microrti.testing.ShutdownProbe;
import org.microrti.testing.Times;

/**
 * Federates over the network: the standard API against the real {@code microrti} server, on every
 * transport of the Federate Protocol.
 *
 * <p>The server is the file named by the environment variable {@code MICRORTI_BIN}, or the one built in a
 * checkout of the MicroRTI repository next to this one ({@code ../microrti/target/release} or
 * {@code debug}). Without either, the tests are skipped.
 */
class NetworkTest {
   @TempDir
   Path directory;

   private final List<Process> servers = new ArrayList<>();

   private static Path serverBinary() {
      String named = System.getenv("MICRORTI_BIN");
      if (named != null && !named.isEmpty()) {
         return Paths.get(named);
      }
      String file = NativeLoader.platform().startsWith("windows-") ? "microrti.exe" : "microrti";
      Path repository = Paths.get(System.getProperty("microrti.project.directory", ".")).resolveSibling("microrti");
      for (String profile : new String[] {"release", "debug"}) {
         Path binary = repository.resolve("target").resolve(profile).resolve(file);
         if (Files.isExecutable(binary)) {
            return binary;
         }
      }
      return null;
   }

   /** Starts the server on free ports and returns the address of each transport. */
   private Map<String, String> start(Map<String, String> environment, String... options) throws Exception {
      Path binary = serverBinary();
      assumeTrue(binary != null, "no microrti server: set MICRORTI_BIN or build ../microrti");
      List<String> transports = new ArrayList<>();
      List<String> command = new ArrayList<>(Arrays.asList(binary.toString(), "--log-level", "warn"));
      for (String option : options) {
         if (option.startsWith("--")) {
            command.add(option);
         } else {
            transports.add(option);
            command.addAll(Arrays.asList("--listen", option + "://127.0.0.1:0"));
         }
      }
      ProcessBuilder builder = new ProcessBuilder(command).directory(directory.toFile())
         .redirectError(ProcessBuilder.Redirect.INHERIT);
      builder.environment().putAll(environment);
      Process server = builder.start();
      servers.add(server);
      BlockingQueue<String> lines = new LinkedBlockingQueue<>();
      Thread reader = new Thread(() -> {
         try (BufferedReader output =
            new BufferedReader(new InputStreamReader(server.getInputStream(), StandardCharsets.UTF_8))) {
            for (String line; (line = output.readLine()) != null; ) {
               lines.add(line);
            }
         } catch (IOException e) {
            // The server is gone.
         }
      });
      reader.setDaemon(true);
      reader.start();
      Map<String, String> addresses = new HashMap<>();
      while (addresses.size() < transports.size()) {
         String line = lines.poll(3 * Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS);
         assertTrue(line != null, "the server tells where it listens; so far " + addresses);
         if (line.startsWith("listening on ")) {
            String address = line.substring("listening on ".length()).trim();
            addresses.put(address.substring(0, address.indexOf("://")), address);
         }
      }
      return addresses;
   }

   @AfterEach
   void stopServers() throws InterruptedException {
      for (Process server : servers) {
         server.destroy();
         if (!server.waitFor(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS)) {
            server.destroyForcibly();
         }
      }
   }

   private static Federate connect(String address, CallbackModel model, String settings) throws RTIexception {
      Federate federate =
         new Federate((MicroRtiAmbassador) RtiFactoryFactory.getRtiFactory("MicroRTI").getRtiAmbassador(), model);
      ConfigurationResult result = federate.rti.connect(federate.recorder.ambassador, model,
         RtiConfiguration.createConfiguration().withRtiAddress(address).withAdditionalSettings(settings));
      assertTrue(result.addressUsed, result.message);
      return federate;
   }

   @ParameterizedTest
   @CsvSource({"tcp,HLA_EVOKED", "tcp,HLA_IMMEDIATE", "ws,HLA_EVOKED", "tls,HLA_IMMEDIATE", "wss,HLA_EVOKED"})
   void twoFederatesThroughTheServer(String transport, CallbackModel model) throws Exception {
      String address = start(new HashMap<>(), transport, "--tls-self-signed").get(transport);
      Federate owner = connect(address, model, "");
      Federate watcher = connect(address, model, "");
      // The module is a file of this machine: the library reads it and sends its content.
      owner.rti.createFederationExecution("Network", Foms.fleet());
      owner.handle = owner.rti.joinFederationExecution("owner", "test", "Network");
      watcher.handle = watcher.rti.joinFederationExecution("watcher", "test", "Network");
      Fleet fleet = new Fleet(owner.rti);
      // Handles are the same bytes for every federate of the federation execution.
      assertEquals(fleet.vehicle, watcher.rti.getObjectClassHandle("Vehicle"));
      owner.rti.publishObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name));
      owner.rti.publishInteractionClass(fleet.hail);
      watcher.rti.subscribeObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name));
      watcher.rti.subscribeInteractionClass(fleet.hail);
      ObjectInstanceHandle car = owner.rti.registerObjectInstance(fleet.vehicle);
      Recorder.Event discovered = watcher.await("discoverObjectInstance");
      assertEquals(car, discovered.argument(0));
      assertEquals(owner.handle, discovered.argument(3));
      owner.rti.updateAttributeValues(car, fleet.values(fleet.name, "über das Netz"), Fleet.bytes("tag"));
      Recorder.Event reflected = watcher.await("reflectAttributeValues");
      assertEquals("über das Netz", Fleet.text(reflected.<AttributeHandleValueMap>argument(1).get(fleet.name)));
      assertEquals("tag", Fleet.text(reflected.argument(2)));
      byte[] big = new byte[100_000];
      for (int i = 0; i < big.length; i++) {
         big[i] = (byte) i;
      }
      ParameterHandleValueMap parameters = owner.rti.getParameterHandleValueMapFactory().create(1);
      parameters.put(fleet.text, big);
      owner.rti.sendInteraction(fleet.hail, parameters, new byte[0]);
      assertArrayEquals(big, watcher.await("receiveInteraction").<ParameterHandleValueMap>argument(1).get(fleet.text));

      // A time-managed exchange through the wire: logical times travel in both directions.
      owner.rti.enableTimeRegulation(Times.floatInterval(1.0));
      assertEquals(Times.floatTime(0.0), owner.await("timeRegulationEnabled").argument(0));
      owner.rti.timeAdvanceRequest(Times.floatTime(2.5));
      assertEquals(Times.floatTime(2.5), owner.await("timeAdvanceGrant").argument(0));
      assertEquals(Times.floatTime(2.5), owner.rti.queryLogicalTime());

      assertThrows(FederatesCurrentlyJoined.class, () -> watcher.rti.destroyFederationExecution("Network"));
      owner.rti.resignFederationExecution(ResignAction.DELETE_OBJECTS);
      assertEquals(car, watcher.await("removeObjectInstance").argument(0));
      watcher.rti.resignFederationExecution(ResignAction.NO_ACTION);
      watcher.rti.destroyFederationExecution("Network");
      owner.rti.disconnect();
      watcher.rti.disconnect();
      assertFalse(owner.rti.isConnected());
   }

   @Test
   void anRtiThatCannotBeReachedIsAConnectionFailure() throws Exception {
      int closedPort;
      try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
         closedPort = socket.getLocalPort();
      }
      RTIambassador rti = RtiFactoryFactory.getRtiFactory("MicroRTI").getRtiAmbassador();
      assertThrows(ConnectionFailed.class, () -> rti.connect(new Recorder().ambassador, CallbackModel.HLA_EVOKED,
         RtiConfiguration.createConfiguration().withRtiAddress("tcp://127.0.0.1:" + closedPort)
            .withAdditionalSettings("FED_TIMEOUT_CONNECT=2")));
      assertFalse(((MicroRtiAmbassador) rti).isConnected());
      assertThrows(NotConnected.class, () -> rti.createFederationExecution("Nowhere", Foms.fleet()));
   }

   @Test
   void aPasswordOverTheNetwork() throws Exception {
      Map<String, String> environment = new HashMap<>();
      environment.put("MICRORTI_TEST_PASSWORD", "s\u00e9same");
      String address = start(environment, "tcp", "--authorization=true", "--password-env=MICRORTI_TEST_PASSWORD").get("tcp");
      RTIambassador rti = RtiFactoryFactory.getRtiFactory("MicroRTI").getRtiAmbassador();
      RtiConfiguration configuration = RtiConfiguration.createConfiguration().withRtiAddress(address);
      Recorder recorder = new Recorder();
      assertThrows(Unauthorized.class, () -> rti.connect(recorder.ambassador, CallbackModel.HLA_EVOKED, configuration));
      assertThrows(Unauthorized.class, () -> rti.connect(recorder.ambassador, CallbackModel.HLA_EVOKED, configuration,
         new HLAplainTextPassword("guess")));
      rti.connect(recorder.ambassador, CallbackModel.HLA_EVOKED, configuration, new HLAplainTextPassword("s\u00e9same"));
      rti.createFederationExecution("Guarded", Foms.fleet());
      rti.destroyFederationExecution("Guarded");
      rti.disconnect();
   }

   private static final String IMPATIENT = "FED_TIMEOUT_RECONNECT=1\nFED_INT_RECONNECT=0.1\nFED_TIMEOUT_CONNECT=1";

   @Test
   void theFederateIsToldWhenTheRtiGoesAway() throws Exception {
      String address = start(new HashMap<>(), "tcp").get("tcp");
      Federate federate = connect(address, CallbackModel.HLA_IMMEDIATE, IMPATIENT);
      federate.rti.createFederationExecution("Doomed", Foms.fleet());
      federate.rti.joinFederationExecution("test", "Doomed");
      servers.get(0).destroyForcibly();
      Recorder.Event lost = federate.await("connectionLost");
      assertFalse(lost.<String>argument(0).isEmpty());
      assertFalse(federate.rti.isConnected());
      assertThrows(NotConnected.class, federate.rti::queryLogicalTime);
      assertEquals(1, federate.named("connectionLost").size());
      // The callback thread of the lost connection ends by itself.
      Thread thread = lost.thread;
      thread.join(Federate.WAIT_MILLIS);
      assertFalse(thread.isAlive());
   }

   @Test
   void aServiceThatMeetsTheLostConnectionLeavesTheAmbassadorNotConnected() throws Exception {
      String address = start(new HashMap<>(), "tcp").get("tcp");
      Federate federate = connect(address, CallbackModel.HLA_EVOKED, IMPATIENT);
      federate.rti.createFederationExecution("Doomed", Foms.fleet());
      federate.rti.joinFederationExecution("test", "Doomed");
      servers.get(0).destroyForcibly();
      // No evocation: the services themselves meet the fault, sooner or later.
      long deadline = System.nanoTime() + 3 * Federate.WAIT_MILLIS * 1_000_000;
      while (true) {
         try {
            federate.rti.getObjectClassHandle("Vehicle");
         } catch (NotConnected e) {
            break;
         }
         assertTrue(System.nanoTime() < deadline, "a service notices that the RTI is gone");
         Thread.sleep(20);
      }
      // The ambassador is in the state it would be in had it carried the service itself: not connected,
      // and Connection Lost is delivered once, by the next evocation.
      assertFalse(federate.rti.isConnected());
      assertThrows(NotConnected.class, federate.rti::queryLogicalTime);
      assertEquals(0, federate.named("connectionLost").size());
      federate.rti.evokeMultipleCallbacks(0.0, 5.0);
      federate.rti.evokeMultipleCallbacks(0.0, 0.1);
      assertEquals(1, federate.named("connectionLost").size(), federate.recorder.events().toString());
      assertFalse(federate.named("connectionLost").get(0).<String>argument(0).isEmpty());
   }

   /**
    * A federate in another process stops: from its own shutdown hook it resigns with Delete Objects, its
    * automatic resign directive being No Action; or it leaves everything to its automatic resign directive,
    * Delete Objects, and the library ends its session as the virtual machine stops, so that the RTI applies
    * the directive at once instead of keeping the session for a reconnection (12.13). Either way the
    * watcher here sees the object removed.
    */
   @ParameterizedTest
   @CsvSource({"HLA_EVOKED,hook", "HLA_IMMEDIATE,hook", "HLA_EVOKED,no-hook", "HLA_IMMEDIATE,no-hook"})
   void aFederateThatStopsLeavesWithTheResignActionItChose(CallbackModel model, String hook) throws Exception {
      String address = start(new HashMap<>(), "tcp").get("tcp");
      Federate watcher = connect(address, CallbackModel.HLA_EVOKED, "");
      watcher.rti.createFederationExecution("Shutdown", Foms.fleet());
      watcher.rti.joinFederationExecution("watcher", "test", "Shutdown");
      Fleet fleet = new Fleet(watcher.rti);
      watcher.rti.subscribeObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name));
      String classPath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
      Child child = new Child(directory, Arrays.asList(Paths.get(System.getProperty("java.home"), "bin", "java")
         .toString(), "-cp", classPath, ShutdownProbe.class.getName(), model.name(), address, hook));
      try {
         child.expectLine("the object registered", line -> line.equals("registered"));
         ObjectInstanceHandle car = watcher.await("discoverObjectInstance").argument(0);
         child.say("stop");
         if (hook.equals("hook")) {
            assertEquals("hook: the owner resigned and disconnected",
               child.expectLine("the hook of the federate", line -> line.startsWith("hook: ")));
         }
         assertEquals(0, child.finish());
         assertEquals(car, watcher.await("removeObjectInstance").argument(0));
      } finally {
         child.stop();
      }
      watcher.rti.resignFederationExecution(ResignAction.NO_ACTION);
      watcher.rti.destroyFederationExecution("Shutdown");
      watcher.rti.disconnect();
   }

   /**
    * A callback of one federate stops the virtual machine while a second federate of the process is joined. The
    * callback never returns; the library ends both sessions all the same, and the RTI resigns both federates
    * instead of keeping them for a reconnection (12.13).
    */
   @ParameterizedTest
   @EnumSource(names = {"HLA_EVOKED", "HLA_IMMEDIATE"})
   void anExitAskedInsideACallbackEndsEveryConnectionOfTheProcess(CallbackModel model) throws Exception {
      String address = start(new HashMap<>(), "tcp").get("tcp");
      Federate creator = connect(address, CallbackModel.HLA_EVOKED, "");
      creator.rti.createFederationExecution("Exit", Foms.fleet());
      Jvm.Outcome outcome = Jvm.run(Collections.emptyList(), ExitTwoProbe.class, model.name(), address);
      assertEquals(7, outcome.exitCode, outcome.toString());
      assertTrue(outcome.output.contains("both joined"), outcome.toString());
      long deadline = System.nanoTime() + Federate.WAIT_MILLIS * 1_000_000;
      while (true) {
         try {
            creator.rti.destroyFederationExecution("Exit");
            break;
         } catch (FederatesCurrentlyJoined e) {
            assertTrue(System.nanoTime() < deadline, "a federate of the process that ended is still joined");
            Thread.sleep(20);
         }
      }
      creator.rti.disconnect();
   }
}
