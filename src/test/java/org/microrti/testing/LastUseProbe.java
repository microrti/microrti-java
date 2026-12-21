package org.microrti.testing;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.FederateHandle;
import hla.rti1516_2025.InteractionClassHandle;
import hla.rti1516_2025.NullFederateAmbassador;
import hla.rti1516_2025.ParameterHandleValueMap;
import hla.rti1516_2025.RegionHandleSet;
import hla.rti1516_2025.TransportationTypeHandle;
import hla.rti1516_2025.exceptions.RTIexception;
import java.lang.ref.WeakReference;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.microrti.EmbeddedRti;
import org.microrti.MicroRtiAmbassador;

/**
 * A federate whose last use of its RTI ambassador is a long Evoke Multiple Callbacks, run in a virtual
 * machine of its own by {@code ReachabilityTest}. That virtual machine compiles {@link #listen} and the
 * methods of the ambassador before their first run, so that the compiler, not the interpreter, decides how
 * long the ambassador stays reachable. While the evoke runs, another thread asks for collections and sends
 * interactions: the ambassador must stay reachable until the evoke returns, and receive them all.
 *
 * <p>Prints {@code received N of M}, then {@code collected during the evoke: true|false}; exits with 0 when
 * every interaction arrived.
 */
public final class LastUseProbe {
   private static final int INTERACTIONS = 20;

   /** The evoke ends earlier: the federate ambassador closes the connection once everything arrived. */
   private static final double EVOKE_SECONDS = 30.0;

   /** The ambassador of the listener, held weakly: it tells whether the ambassador was collected. */
   private static volatile WeakReference<MicroRtiAmbassador> listener = new WeakReference<>(null);

   private LastUseProbe() {
   }

   /** Counts the interactions, and closes the connection once all of them are there. */
   static final class Listener extends NullFederateAmbassador {
      final CountDownLatch all = new CountDownLatch(INTERACTIONS);

      @Override
      public void receiveInteraction(InteractionClassHandle interactionClass, ParameterHandleValueMap parameterValues,
         byte[] userSuppliedTag, TransportationTypeHandle transportationType, FederateHandle producingFederate,
         RegionHandleSet optionalSentRegions) {
         all.countDown();
         if (all.getCount() == 0) {
            // Close may be invoked from within a callback: the evoke returns.
            MicroRtiAmbassador rti = listener.get();
            if (rti != null) {
               rti.close();
            }
         }
      }
   }

   /** Connects, joins, subscribes and evokes: the evoke is the last use of the ambassador in this method. */
   static void listen(EmbeddedRti embedded, Listener heard, CountDownLatch ready) throws RTIexception {
      MicroRtiAmbassador rti = embedded.ambassador();
      rti.connect(heard, CallbackModel.HLA_EVOKED);
      rti.joinFederationExecution("listener", "test", "Last use");
      rti.subscribeInteractionClass(rti.getInteractionClassHandle("Hail"));
      listener = new WeakReference<>(rti);
      ready.countDown();
      rti.evokeMultipleCallbacks(EVOKE_SECONDS, EVOKE_SECONDS);
   }

   public static void main(String[] arguments) throws Exception {
      EmbeddedRti embedded = new EmbeddedRti();
      MicroRtiAmbassador speaker = embedded.ambassador();
      speaker.connect(new NullFederateAmbassador(), CallbackModel.HLA_EVOKED);
      speaker.createFederationExecution("Last use", Foms.fleet());
      speaker.joinFederationExecution("speaker", "test", "Last use");
      Fleet fleet = new Fleet(speaker);
      speaker.publishInteractionClass(fleet.hail);
      Listener heard = new Listener();
      CountDownLatch ready = new CountDownLatch(1);
      boolean[] collected = new boolean[1];
      Thread helper = new Thread(() -> {
         try {
            ready.await();
            for (int i = 0; i < INTERACTIONS; i++) {
               System.gc();
               Thread.sleep(20);
               collected[0] |= listener.get() == null;
               speaker.sendInteraction(fleet.hail, fleet.parameters(fleet.text, "hail " + i), new byte[0]);
            }
            heard.all.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS);
         } catch (Exception e) {
            System.out.println("helper: " + e);
         }
      }, "helper");
      helper.start();
      listen(embedded, heard, ready);
      helper.join();
      int received = INTERACTIONS - (int) heard.all.getCount();
      System.out.println("received " + received + " of " + INTERACTIONS);
      System.out.println("collected during the evoke: " + collected[0]);
      System.exit(received == INTERACTIONS && !collected[0] ? 0 : 1);
   }
}
