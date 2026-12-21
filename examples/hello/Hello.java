/*
 * Copyright 2026 The MicroRTI authors. Licensed under the Apache License, Version 2.0 (see LICENSE).
 */

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.FederateHandle;
import hla.rti1516_2025.InteractionClassHandle;
import hla.rti1516_2025.NullFederateAmbassador;
import hla.rti1516_2025.ParameterHandle;
import hla.rti1516_2025.ParameterHandleValueMap;
import hla.rti1516_2025.RTIambassador;
import hla.rti1516_2025.RegionHandleSet;
import hla.rti1516_2025.ResignAction;
import hla.rti1516_2025.RtiConfiguration;
import hla.rti1516_2025.RtiFactory;
import hla.rti1516_2025.RtiFactoryFactory;
import hla.rti1516_2025.TransportationTypeHandle;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A first federation: two federates share a federation execution on the RTI inside the process; one sends
 * an interaction, the other receives it. Only the standard API is used.
 *
 * <pre>
 * java -cp microrti.jar examples/hello/Hello.java
 * </pre>
 */
public final class Hello {
   private static final String FOM = "<?xml version=\"1.0\"?>\n"
      + "<objectModel xmlns=\"http://standards.ieee.org/IEEE1516-2025\">\n"
      + "  <interactions><interactionClass><name>HLAinteractionRoot</name>\n"
      + "    <interactionClass><name>Greeting</name><sharing>PublishSubscribe</sharing>\n"
      + "      <transportation>HLAreliable</transportation><order>Receive</order>\n"
      + "      <parameter><name>Text</name><dataType>HLAopaqueData</dataType></parameter>\n"
      + "    </interactionClass>\n"
      + "  </interactionClass></interactions>\n"
      + "</objectModel>\n";

   /** The federate ambassador of the listener: it prints what it receives. */
   private static final class Listener extends NullFederateAmbassador {
      ParameterHandle text;
      boolean greeted;

      @Override
      public void receiveInteraction(InteractionClassHandle interactionClass, ParameterHandleValueMap parameterValues,
         byte[] userSuppliedTag, TransportationTypeHandle transportationType, FederateHandle producingFederate,
         RegionHandleSet optionalSentRegions) {
         System.out.println("received: " + new String(parameterValues.get(text), StandardCharsets.UTF_8));
         greeted = true;
      }
   }

   public static void main(String[] arguments) throws Exception {
      // A FOM module is designated by a file path or a URI.
      Path fom = Files.createTempFile("Hello", ".xml");
      Files.write(fom, FOM.getBytes(StandardCharsets.UTF_8));

      // The RTI address "embedded:" names the RTI inside this process; "tcp://host:15164" names a server.
      RtiFactory factory = RtiFactoryFactory.getRtiFactory("MicroRTI");
      RtiConfiguration embedded = RtiConfiguration.createConfiguration().withRtiAddress("embedded:");
      RTIambassador speaker = factory.getRtiAmbassador();
      RTIambassador listener = factory.getRtiAmbassador();
      Listener heard = new Listener();
      speaker.connect(new NullFederateAmbassador(), CallbackModel.HLA_EVOKED, embedded);
      listener.connect(heard, CallbackModel.HLA_EVOKED, embedded);

      speaker.createFederationExecution("Hello", fom.toString());
      speaker.joinFederationExecution("speaker", "example", "Hello");
      listener.joinFederationExecution("listener", "example", "Hello");

      InteractionClassHandle greeting = speaker.getInteractionClassHandle("Greeting");
      ParameterHandle text = speaker.getParameterHandle(greeting, "Text");
      heard.text = text;
      speaker.publishInteractionClass(greeting);
      listener.subscribeInteractionClass(greeting);

      ParameterHandleValueMap values = speaker.getParameterHandleValueMapFactory().create(1);
      values.put(text, "hello, federation".getBytes(StandardCharsets.UTF_8));
      speaker.sendInteraction(greeting, values, new byte[0]);

      // With the callback model HLA_EVOKED, callbacks are delivered here, on this thread.
      while (!heard.greeted) {
         listener.evokeCallback(1.0);
      }

      speaker.resignFederationExecution(ResignAction.NO_ACTION);
      listener.resignFederationExecution(ResignAction.NO_ACTION);
      listener.destroyFederationExecution("Hello");
      speaker.disconnect();
      listener.disconnect();
      Files.delete(fom);
   }
}
