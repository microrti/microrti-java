package org.microrti.testing;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.NullFederateAmbassador;
import hla.rti1516_2025.RtiConfiguration;
import hla.rti1516_2025.RtiFactoryFactory;
import hla.rti1516_2025.exceptions.RTIexception;
import org.microrti.MicroRtiAmbassador;

/**
 * Two federates of one process on an RTI of the network, run in a virtual machine of its own: a callback of the
 * first one stops the virtual machine. That callback never returns, and nobody resigns.
 *
 * <p>Arguments: the callback model of the first federate and the RTI address. The federation execution
 * {@code Exit} exists.
 */
public final class ExitTwoProbe {
   private ExitTwoProbe() {
   }

   private static MicroRtiAmbassador join(String name, NullFederateAmbassador federate, CallbackModel model,
      String address) throws RTIexception {
      MicroRtiAmbassador rti = (MicroRtiAmbassador) RtiFactoryFactory.getRtiFactory("MicroRTI").getRtiAmbassador();
      rti.connect(federate, model, RtiConfiguration.createConfiguration().withRtiAddress(address));
      rti.joinFederationExecution(name, "test", "Exit");
      return rti;
   }

   public static void main(String[] arguments) throws Exception {
      CallbackModel model = CallbackModel.valueOf(arguments[0]);
      MicroRtiAmbassador first = join("first", new NullFederateAmbassador() {
         @Override
         public void synchronizationPointRegistrationSucceeded(String synchronizationPointLabel) {
            System.out.println("exit asked");
            System.exit(7);
         }
      }, model, arguments[1]);
      join("second", new NullFederateAmbassador(), CallbackModel.HLA_IMMEDIATE, arguments[1]);
      System.out.println("both joined");
      first.registerFederationSynchronizationPoint("stop", new byte[0]);
      if (model == CallbackModel.HLA_EVOKED) {
         first.evokeMultipleCallbacks(20.0, 20.0);
      } else {
         Thread.sleep(20_000);
      }
      System.out.println("not reached");
      Runtime.getRuntime().halt(1);
   }
}
