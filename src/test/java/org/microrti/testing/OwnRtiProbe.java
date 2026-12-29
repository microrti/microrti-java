package org.microrti.testing;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.NullFederateAmbassador;
import hla.rti1516_2025.RtiConfiguration;
import hla.rti1516_2025.RtiFactoryFactory;
import org.microrti.EmbeddedRti;
import org.microrti.MicroRtiAmbassador;

/**
 * A federate that registers an RTI of its own for the scheme {@code embedded}, before anything has asked for the
 * RTI the whole process shares: hence a virtual machine of its own.
 *
 * <p>Argument: {@code address} when the first to ask for the shared RTI is a Connect to {@code embedded:},
 * {@code shared} when it is {@link EmbeddedRti#shared()}.
 */
public final class OwnRtiProbe {
   private OwnRtiProbe() {
   }

   public static void main(String[] arguments) throws Exception {
      EmbeddedRti own = new EmbeddedRti();
      own.register("Embedded");
      MicroRtiAmbassador inside = own.ambassador();
      inside.connect(new NullFederateAmbassador(), CallbackModel.HLA_EVOKED);
      inside.createFederationExecution("Of the federate", Foms.fleet());
      if (arguments[0].equals("shared")) {
         MicroRtiAmbassador shared = EmbeddedRti.shared().ambassador();
         shared.connect(new NullFederateAmbassador(), CallbackModel.HLA_EVOKED);
         // Another RTI: the name is free there.
         shared.createFederationExecution("Of the federate", Foms.fleet());
         shared.destroyFederationExecution("Of the federate");
         shared.disconnect();
      }
      MicroRtiAmbassador outside =
         (MicroRtiAmbassador) RtiFactoryFactory.getRtiFactory("MicroRTI").getRtiAmbassador();
      for (int round = 0; round < 2; round++) {
         outside.connect(new NullFederateAmbassador(), CallbackModel.HLA_EVOKED,
            RtiConfiguration.createConfiguration().withRtiAddress("embedded:"));
         // Destroyed here: the address leads to the RTI of the federate.
         outside.destroyFederationExecution("Of the federate");
         outside.disconnect();
         inside.createFederationExecution("Of the federate", Foms.fleet());
      }
      System.out.println("reached its own RTI");
   }
}
