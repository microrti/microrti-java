package org.microrti.testing;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.NullFederateAmbassador;
import org.microrti.EmbeddedRti;
import org.microrti.MicroRtiAmbassador;

/**
 * A federate that ends without leaving, run in a virtual machine of its own by the tests of release: the
 * virtual machine must stop all the same.
 */
public final class ExitProbe {
   private ExitProbe() {
   }

   public static void main(String[] arguments) throws Exception {
      EmbeddedRti embedded = new EmbeddedRti();
      MicroRtiAmbassador rti = embedded.ambassador();
      if (arguments[0].equals("immediate")) {
         // The callback thread of the connection is alive when main returns.
         rti.connect(new NullFederateAmbassador(), CallbackModel.HLA_IMMEDIATE);
         rti.createFederationExecution("Left open", Foms.fleet());
         rti.joinFederationExecution("test", "Left open");
         System.out.println("main ends");
         return;
      }
      // The virtual machine is asked to stop from inside a callback: the thread of main never leaves the
      // native library again, and the connection cannot be closed in order.
      rti.connect(new NullFederateAmbassador() {
         @Override
         public void synchronizationPointRegistrationSucceeded(String synchronizationPointLabel) {
            System.out.println("exit asked");
            System.exit(7);
         }
      }, CallbackModel.HLA_EVOKED);
      rti.createFederationExecution("Left open", Foms.fleet());
      rti.joinFederationExecution("test", "Left open");
      rti.registerFederationSynchronizationPoint("stop", new byte[0]);
      rti.evokeMultipleCallbacks(20.0, 20.0);
      System.out.println("not reached");
      System.exit(1);
   }
}
