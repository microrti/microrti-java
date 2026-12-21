package org.microrti;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.ConfigurationResult;
import hla.rti1516_2025.FederateHandle;
import hla.rti1516_2025.InteractionClassHandle;
import hla.rti1516_2025.ParameterHandle;
import hla.rti1516_2025.ParameterHandleValueMap;
import hla.rti1516_2025.ResignAction;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.microrti.testing.Federate;
import org.microrti.testing.Foms;
import org.microrti.testing.Recorder;

/** Two federates of one process exchange an interaction through an embedded RTI, from Connect to Disconnect. */
class VerticalSliceTest {
   @Test
   void twoFederatesExchangeAnInteraction() throws Exception {
      try (EmbeddedRti embedded = EmbeddedRti.builder().tickPeriod(Duration.ofMillis(5)).build()) {
         Federate sender = new Federate(embedded.ambassador(), CallbackModel.HLA_EVOKED);
         Federate receiver = new Federate(embedded.ambassador(), CallbackModel.HLA_EVOKED);
         ConfigurationResult result = sender.rti.connect(sender.recorder.ambassador, CallbackModel.HLA_EVOKED);
         assertFalse(result.addressUsed);
         receiver.rti.connect(receiver.recorder.ambassador, CallbackModel.HLA_EVOKED);
         assertTrue(sender.rti.isConnected());

         sender.rti.createFederationExecution("Slice", Foms.fleet());
         FederateHandle first = sender.rti.joinFederationExecution("Sender", "test", "Slice");
         FederateHandle second = receiver.rti.joinFederationExecution("Receiver", "test", "Slice");
         assertFalse(first.equals(second));
         assertEquals("Sender", sender.rti.getFederateName(first));

         InteractionClassHandle hail = sender.rti.getInteractionClassHandle("Hail");
         ParameterHandle text = sender.rti.getParameterHandle(hail, "Text");
         assertEquals(hail, receiver.rti.getInteractionClassHandle("HLAinteractionRoot.Hail"));
         sender.rti.publishInteractionClass(hail);
         receiver.rti.subscribeInteractionClass(hail);

         ParameterHandleValueMap values = sender.rti.getParameterHandleValueMapFactory().create(1);
         values.put(text, "hello".getBytes(StandardCharsets.UTF_8));
         byte[] tag = {1, 2, 3};
         sender.rti.sendInteraction(hail, values, tag);

         Recorder.Event received = receiver.await("receiveInteraction");
         assertEquals(6, received.arguments.length, "the callback without a timestamp");
         assertEquals(hail, received.argument(0));
         ParameterHandleValueMap delivered = received.argument(1);
         assertEquals(1, delivered.size());
         assertArrayEquals("hello".getBytes(StandardCharsets.UTF_8), delivered.get(text));
         assertArrayEquals(tag, received.<byte[]>argument(2));
         assertEquals(sender.rti.getTransportationTypeHandle("HLAreliable"), received.argument(3));
         assertEquals(first, received.argument(4));
         assertSame(Thread.currentThread(), received.thread, "an evoked callback runs on the evoking thread");
         // The sender is not subscribed: nothing for it.
         sender.pump();
         assertTrue(sender.named("receiveInteraction").isEmpty());

         sender.rti.resignFederationExecution(ResignAction.NO_ACTION);
         receiver.rti.resignFederationExecution(ResignAction.NO_ACTION);
         receiver.rti.destroyFederationExecution("Slice");
         sender.rti.disconnect();
         receiver.rti.disconnect();
         assertFalse(sender.rti.isConnected());
      }
   }
}
