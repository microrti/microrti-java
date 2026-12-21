package org.microrti;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.NullFederateAmbassador;
import hla.rti1516_2025.ResignAction;
import hla.rti1516_2025.exceptions.AlreadyConnected;
import hla.rti1516_2025.exceptions.FederateNotExecutionMember;
import hla.rti1516_2025.exceptions.InvalidResignAction;
import hla.rti1516_2025.exceptions.NotConnected;
import hla.rti1516_2025.exceptions.UnsupportedCallbackModel;
import org.junit.jupiter.api.Test;
import org.microrti.testing.Foms;

/**
 * Of the exceptions whose conditions hold together, the one listed last in the description of the service
 * is raised (1.6 of IEEE Std 1516.1-2025), also for an argument the library refuses itself.
 */
class PrecedenceTest {
   @Test
   void aMissingResignActionComesAfterTheStateOfTheFederate() throws Exception {
      try (EmbeddedRti embedded = new EmbeddedRti(); MicroRtiAmbassador rti = embedded.ambassador()) {
         // 4.12.5: Invalid Resign Action (a) before Federate Not Execution Member (d) and Not Connected (f).
         assertThrows(NotConnected.class, () -> rti.resignFederationExecution(null));
         rti.connect(new NullFederateAmbassador(), CallbackModel.HLA_EVOKED);
         assertThrows(FederateNotExecutionMember.class, () -> rti.resignFederationExecution(null));
         rti.createFederationExecution("Precedence", Foms.fleet());
         rti.joinFederationExecution("test", "Precedence");
         assertThrows(InvalidResignAction.class, () -> rti.resignFederationExecution(null));
         // Refused without effect: still joined.
         rti.resignFederationExecution(ResignAction.NO_ACTION);
         rti.destroyFederationExecution("Precedence");
         rti.disconnect();
         assertThrows(NotConnected.class, () -> rti.resignFederationExecution(null));
      }
   }

   @Test
   void aMissingCallbackModelComesBeforeAlreadyConnected() throws Exception {
      try (EmbeddedRti embedded = new EmbeddedRti(); MicroRtiAmbassador rti = embedded.ambassador()) {
         // 4.2.5: Unsupported Callback Model (d) before Already Connected (e).
         assertThrows(UnsupportedCallbackModel.class, () -> rti.connect(new NullFederateAmbassador(), null));
         rti.connect(new NullFederateAmbassador(), CallbackModel.HLA_EVOKED);
         assertThrows(AlreadyConnected.class, () -> rti.connect(new NullFederateAmbassador(), null));
         assertTrue(rti.isConnected());
         rti.disconnect();
         assertEquals(false, rti.isConnected());
      }
   }
}
