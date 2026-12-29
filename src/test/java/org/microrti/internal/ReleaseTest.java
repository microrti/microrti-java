package org.microrti.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.ObjectInstanceHandle;
import hla.rti1516_2025.ResignAction;
import hla.rti1516_2025.exceptions.RTIexception;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.microrti.EmbeddedRti;
import org.microrti.MicroRtiAmbassador;
import org.microrti.internal.wire.ProtoWriter;
import org.microrti.testing.ExitProbe;
import org.microrti.testing.Federate;
import org.microrti.testing.Fleet;
import org.microrti.testing.Foms;
import org.microrti.testing.Recorder;

/**
 * Release: what the native library holds goes when its Java object goes, a number that was released is
 * refused, and the virtual machine stops whatever is left open.
 */
class ReleaseTest {
   /** Collects garbage until the condition holds; only a failing test waits long. */
   private static void collectUntil(BooleanSupplier condition, String what) throws InterruptedException {
      long deadline = System.nanoTime() + Federate.WAIT_MILLIS * 1_000_000;
      while (!condition.getAsBoolean()) {
         assertTrue(System.nanoTime() < deadline, what);
         System.gc();
         Thread.sleep(20);
      }
   }

   /** True once the native library has released the RTI ambassador with this number. */
   private static boolean released(long handle) {
      try {
         Native.state(handle);
         return false;
      } catch (NativeException e) {
         return true;
      }
   }

   /**
    * A federate with an object, of which nothing is kept but the handle of the object and the number of its
    * native ambassador.
    */
   private static Object[] forgottenFederate(EmbeddedRti embedded) throws RTIexception {
      MicroRtiAmbassador rti = embedded.ambassador();
      rti.connect(new Recorder().ambassador, CallbackModel.HLA_EVOKED);
      rti.joinFederationExecution("forgotten", "test", "Release");
      Fleet fleet = new Fleet(rti);
      rti.setAutomaticResignDirective(ResignAction.DELETE_OBJECTS);
      rti.publishObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name));
      return new Object[] {rti.registerObjectInstance(fleet.vehicle), ((AmbassadorBase) rti).handle};
   }

   @Test
   void aForgottenAmbassadorIsReleasedAndItsFederateLeaves() throws Exception {
      try (EmbeddedRti embedded = EmbeddedRti.builder().tickPeriod(Duration.ofMillis(5)).build()) {
         Federate watcher = Federate.connected(embedded, CallbackModel.HLA_EVOKED);
         watcher.rti.createFederationExecution("Release", Foms.fleet());
         watcher.rti.joinFederationExecution("watcher", "test", "Release");
         Fleet fleet = new Fleet(watcher.rti);
         watcher.rti.subscribeObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name));
         Object[] forgotten = forgottenFederate(embedded);
         ObjectInstanceHandle car = (ObjectInstanceHandle) forgotten[0];
         long handle = (Long) forgotten[1];
         assertEquals(2, Native.state(handle), "connected and joined");
         assertEquals(car, watcher.await("discoverObjectInstance").argument(0));
         collectUntil(() -> released(handle), "the native ambassador is released");
         // Its connection ended as with close: the RTI resigned the federate with its directive.
         assertEquals(car, watcher.await("removeObjectInstance").argument(0));
         watcher.leave();
      }
   }

   private static WeakReference<MicroRtiAmbassador> immediateFederate(EmbeddedRti embedded, Recorder recorder)
      throws RTIexception {
      MicroRtiAmbassador rti = embedded.ambassador();
      rti.connect(recorder.ambassador, CallbackModel.HLA_IMMEDIATE);
      rti.joinFederationExecution("listener", "test", "Kept");
      rti.subscribeInteractionClass(rti.getInteractionClassHandle("Hail"));
      return new WeakReference<>(rti);
   }

   @Test
   void anImmediateConnectionKeepsItsAmbassador() throws Exception {
      try (EmbeddedRti embedded = EmbeddedRti.builder().tickPeriod(Duration.ofMillis(5)).build()) {
         Federate sender = Federate.connected(embedded, CallbackModel.HLA_EVOKED);
         sender.rti.createFederationExecution("Kept", Foms.fleet());
         sender.rti.joinFederationExecution("sender", "test", "Kept");
         Fleet fleet = new Fleet(sender.rti);
         sender.rti.publishInteractionClass(fleet.hail);
         Recorder recorder = new Recorder();
         WeakReference<MicroRtiAmbassador> listener = immediateFederate(embedded, recorder);
         for (int i = 0; i < 5; i++) {
            System.gc();
            Thread.sleep(20);
         }
         // Nobody holds the ambassador but its callback thread: it is still there and still delivers.
         MicroRtiAmbassador rti = listener.get();
         assertNotNull(rti);
         long handle = ((AmbassadorBase) rti).handle;
         assertEquals(2, Native.state(handle), "connected and joined");
         sender.rti.sendInteraction(fleet.hail, fleet.parameters(fleet.text, "still there?"), new byte[0]);
         long deadline = System.nanoTime() + Federate.WAIT_MILLIS * 1_000_000;
         while (recorder.named("receiveInteraction").isEmpty()) {
            assertTrue(System.nanoTime() < deadline, "the interaction arrives");
            recorder.awaitMore(recorder.count(), 50);
         }
         Thread thread = recorder.named("receiveInteraction").get(0).thread;
         rti.close();
         assertFalse(thread.isAlive(), "close returns once the callback thread has ended");
         rti = null;
         collectUntil(() -> released(handle), "the ambassador goes once its connection is over");
         sender.leave();
      }
   }

   @Test
   void anEmbeddedRtiLivesWhileAnAmbassadorUsesIt() throws Exception {
      EmbeddedRti embedded = new EmbeddedRti();
      MicroRtiAmbassador rti = embedded.ambassador();
      embedded.close();
      embedded.close();
      assertThrows(IllegalStateException.class, embedded::ambassador);
      assertThrows(IllegalStateException.class, () -> embedded.register("gone"));
      assertThrows(IllegalStateException.class, embedded::fomUrlPolicy);
      // The ambassador made before still has its RTI.
      rti.connect(new Recorder().ambassador, CallbackModel.HLA_EVOKED);
      rti.createFederationExecution("Outlived", Foms.fleet());
      rti.joinFederationExecution("test", "Outlived");
      rti.resignFederationExecution(ResignAction.NO_ACTION);
      rti.destroyFederationExecution("Outlived");
      rti.close();
      // The RTI of the address embedded: is never released, whoever closes its Java object.
      EmbeddedRti.shared().close();
      try (MicroRtiAmbassador again = EmbeddedRti.shared().ambassador()) {
         again.connect(new Recorder().ambassador, CallbackModel.HLA_EVOKED);
         assertTrue(again.isConnected());
      }
      assertTrue(Native.liveEmbedded() >= 1 && Native.liveAmbassadors() >= 1);
   }

   private static String refusal(Runnable call) {
      NativeException refused = assertThrows(NativeException.class, call::run);
      assertEquals("RTIinternalError", refused.name());
      return refused.details();
   }

   @Test
   void aNumberThatWasReleasedIsRefusedAndSoIsWhatCannotBeRead() {
      long handle = Native.ambassadorNew();
      assertEquals(0, Native.state(handle));
      Native.ambassadorFree(handle);
      Native.ambassadorFree(handle);
      String released = "RTI ambassador " + handle + " does not exist or was released";
      assertEquals(released, refusal(() -> Native.call(handle, new byte[0])));
      assertEquals(released, refusal(() -> Native.state(handle)));
      assertEquals(released, refusal(() -> Native.evokeCallback(handle, 0.0)));
      assertEquals(released, refusal(() -> Native.serve(handle, 1, 0.0)));
      assertEquals(released, refusal(() -> Native.connect(handle, new Object(), 1, null, null)));
      assertEquals(released, refusal(() -> Native.disconnect(handle, false)));
      assertEquals(released, refusal(() -> Native.close(handle, false)));
      for (long unknown : new long[] {0, -1, Long.MIN_VALUE, Long.MAX_VALUE}) {
         assertTrue(refusal(() -> Native.state(unknown)).contains("does not exist"), "" + unknown);
         assertTrue(refusal(() -> Native.ambassadorNewEmbedded(unknown)).contains("embedded RTI"), "" + unknown);
         Native.ambassadorFree(unknown);
         Native.embeddedFree(unknown);
      }

      long live = Native.mockNew();
      try {
         assertTrue(refusal(() -> Native.connect(live, null, 1, null, null)).contains("null"));
         Native.connect(live, new Object(), 1, null, null);
         assertTrue(refusal(() -> Native.call(live, null)).contains("null"));
         assertTrue(refusal(() -> Native.call(live, new byte[] {(byte) 0xFF})).contains("malformed call request"));
         assertTrue(refusal(() -> Native.call(live, new byte[0])).contains("without a known alternative"));
         // The services with state in the client do not travel as raw requests.
         ProtoWriter disconnect = new ProtoWriter(8);
         disconnect.end(disconnect.begin(ProtoFiles.alternative("CallRequest", "DisconnectRequest")));
         assertTrue(refusal(() -> Native.call(live, disconnect.toByteArray())).contains("raw call request"));
         assertTrue(refusal(() -> Native.join(live, null, null, "Federation", null)).contains("federate type"));
         assertTrue(refusal(() -> Native.join(live, null, "type", "Federation", new byte[] {(byte) 0xFF}))
            .contains("malformed set of FOM modules"));
         NativeException action = assertThrows(NativeException.class, () -> Native.resign(live, 99));
         assertEquals("InvalidResignAction", action.name());
         assertEquals(1, Native.state(live), "the ambassador survived all of it");
      } finally {
         Native.ambassadorFree(live);
      }
   }

   /** Runs the probe in a virtual machine of its own; returns its exit code and adds its output to the text. */
   private static int probe(String mode, StringBuilder output) throws Exception {
      String classPath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
      Process process = new ProcessBuilder(Paths.get(System.getProperty("java.home"), "bin", "java").toString(),
         "-cp", classPath, ExitProbe.class.getName(), mode).redirectErrorStream(true).start();
      Thread reader = new Thread(() -> {
         try {
            output.append(new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
         } catch (java.io.IOException e) {
            output.append(e);
         }
      });
      reader.start();
      if (!process.waitFor(120, TimeUnit.SECONDS)) {
         process.destroyForcibly();
         reader.join(5000);
         throw new AssertionError("the virtual machine did not stop: " + output);
      }
      reader.join(5000);
      return process.exitValue();
   }

   @Test
   void theVirtualMachineStopsWithALiveImmediateConnection() throws Exception {
      StringBuilder output = new StringBuilder();
      assertEquals(0, probe("immediate", output), output.toString());
      assertTrue(output.toString().contains("main ends"), output.toString());
   }

   @Test
   void anExitAskedInsideACallbackIsNotHeldBack() throws Exception {
      StringBuilder output = new StringBuilder();
      assertEquals(7, probe("exit-in-callback", output), output.toString());
      assertTrue(output.toString().contains("exit asked"), output.toString());
      assertFalse(output.toString().contains("not reached"), output.toString());
   }
}
