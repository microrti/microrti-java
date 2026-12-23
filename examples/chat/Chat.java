/*
 * Copyright 2026 The MicroRTI authors. Licensed under the Apache License, Version 2.0 (see LICENSE).
 */

import hla.rti1516_2025.AttributeHandle;
import hla.rti1516_2025.AttributeHandleSet;
import hla.rti1516_2025.AttributeHandleValueMap;
import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.FederateHandle;
import hla.rti1516_2025.InteractionClassHandle;
import hla.rti1516_2025.NullFederateAmbassador;
import hla.rti1516_2025.ObjectClassHandle;
import hla.rti1516_2025.ObjectInstanceHandle;
import hla.rti1516_2025.ParameterHandle;
import hla.rti1516_2025.ParameterHandleValueMap;
import hla.rti1516_2025.RTIambassador;
import hla.rti1516_2025.RegionHandleSet;
import hla.rti1516_2025.ResignAction;
import hla.rti1516_2025.RtiConfiguration;
import hla.rti1516_2025.RtiFactory;
import hla.rti1516_2025.RtiFactoryFactory;
import hla.rti1516_2025.TransportationTypeHandle;
import hla.rti1516_2025.encoding.DecoderException;
import hla.rti1516_2025.encoding.EncoderFactory;
import hla.rti1516_2025.exceptions.FederatesCurrentlyJoined;
import hla.rti1516_2025.exceptions.FederationExecutionAlreadyExists;
import hla.rti1516_2025.exceptions.FederationExecutionDoesNotExist;
import hla.rti1516_2025.exceptions.RTIexception;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * A chat room on an HLA 4 federation execution: the smallest useful federate, with the standard API only.
 *
 * <p>Every line read from the standard input is sent as an interaction of class Communication; the lines of
 * the other participants are printed as {@code <name> text}. Each participant registers one object instance
 * of class Participant, so that the others see {@code * name joined} and {@code * name left}. The federation
 * execution is created when it does not exist and destroyed by the last participant who leaves. Leave with
 * the end of the input.
 *
 * <pre>
 * java -cp microrti.jar examples/chat/Chat.java --name alice --rti tcp://127.0.0.1:15164
 * </pre>
 *
 * <p>The same room is open to the {@code chat} federates of MicroRTI in other languages: they share the FOM
 * module {@code Chat.xml}.
 */
public final class Chat extends NullFederateAmbassador {
   /** Put after the last line of the input; recognized as this very object, not by its text. */
   private static final String END_OF_INPUT = new String("");

   private final Map<ObjectInstanceHandle, String> room = new HashMap<>();
   private RTIambassador rti;
   private EncoderFactory encoders;
   private String name;
   private AttributeHandle nameAttribute;
   private ParameterHandle sender;
   private ParameterHandle message;
   private ObjectInstanceHandle me;
   /** Null until the RTI has answered the reservation of the object instance name. */
   private Boolean nameReserved;
   private boolean lost;

   public static void main(String[] arguments) throws Exception {
      Map<String, String> options = new HashMap<>();
      options.put("--rti", "127.0.0.1:15164");
      options.put("--federation", "Chat");
      options.put("--name", System.getProperty("user.name", "someone"));
      options.put("--fom", "examples/chat/Chat.xml");
      for (int i = 0; i < arguments.length; i += 2) {
         if (!options.containsKey(arguments[i]) || i + 1 == arguments.length) {
            System.err.println("usage: Chat [--name NAME] [--rti ADDRESS] [--federation NAME] [--fom FILE]");
            System.exit(2);
         }
         options.put(arguments[i], arguments[i + 1]);
      }
      new Chat().run(options.get("--rti"), options.get("--federation"), options.get("--name"), options.get("--fom"));
   }

   private void run(String address, String federation, String name, String fom) throws Exception {
      this.name = name;
      RtiFactory factory = RtiFactoryFactory.getRtiFactory();
      rti = factory.getRtiAmbassador();
      encoders = factory.getEncoderFactory();
      rti.connect(this, CallbackModel.HLA_EVOKED, RtiConfiguration.createConfiguration().withRtiAddress(address));
      try {
         rti.createFederationExecution(federation, fom);
      } catch (FederationExecutionAlreadyExists e) {
         // Somebody is in the room already.
      }
      rti.joinFederationExecution(name, "chat", federation);

      ObjectClassHandle participant = rti.getObjectClassHandle("Participant");
      nameAttribute = rti.getAttributeHandle(participant, "Name");
      InteractionClassHandle communication = rti.getInteractionClassHandle("Communication");
      sender = rti.getParameterHandle(communication, "Sender");
      message = rti.getParameterHandle(communication, "Message");
      AttributeHandleSet attributes = rti.getAttributeHandleSetFactory().create();
      attributes.add(nameAttribute);
      rti.publishObjectClassAttributes(participant, attributes);
      rti.publishInteractionClass(communication);

      // The object is named after the participant when the name is free: whoever joins later learns who is
      // in the room from Discover Object Instance alone.
      rti.reserveObjectInstanceName(name);
      while (nameReserved == null && !lost) {
         rti.evokeCallback(0.1);
      }
      me = Boolean.TRUE.equals(nameReserved) ? rti.registerObjectInstance(participant, name)
         : rti.registerObjectInstance(participant);
      tellMyName();
      // Listening starts with the interactions, so that whoever is announced below can be heard already.
      rti.subscribeInteractionClass(communication);
      rti.subscribeObjectClassAttributes(participant, attributes);
      System.out.println("* " + name + " joined " + federation + " at " + address
         + "; type a line to say it, end the input to leave");

      BlockingQueue<String> lines = inputLines();
      conversation:
      while (!lost) {
         for (String line; (line = lines.poll()) != null; ) {
            if (line == END_OF_INPUT) {
               break conversation;
            }
            ParameterHandleValueMap said = rti.getParameterHandleValueMapFactory().create(2);
            said.put(sender, encode(name));
            said.put(message, encode(line));
            rti.sendInteraction(communication, said, new byte[0]);
         }
         // The callbacks below run here, on this thread.
         rti.evokeMultipleCallbacks(0.02, 0.1);
      }
      if (lost) {
         return;
      }
      rti.deleteObjectInstance(me, new byte[0]);
      rti.resignFederationExecution(ResignAction.CANCEL_THEN_DELETE_THEN_DIVEST);
      String closed = "";
      try {
         rti.destroyFederationExecution(federation);
         closed = " and closed the room";
      } catch (FederatesCurrentlyJoined | FederationExecutionDoesNotExist e) {
         // Others are still talking, or one who left at the same moment closed the room first.
      }
      rti.disconnect();
      System.out.println("* left " + federation + closed);
   }

   private void tellMyName() throws RTIexception {
      AttributeHandleValueMap myName = rti.getAttributeHandleValueMapFactory().create(1);
      myName.put(nameAttribute, encode(name));
      rti.updateAttributeValues(me, myName, new byte[0]);
   }

   /** The lines of the standard input, read on a thread of their own. */
   private static BlockingQueue<String> inputLines() {
      BlockingQueue<String> lines = new LinkedBlockingQueue<>();
      Thread reader = new Thread(() -> {
         try (BufferedReader input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            for (String line; (line = input.readLine()) != null; ) {
               lines.add(line);
            }
         } catch (IOException e) {
            // The input ended.
         }
         lines.add(END_OF_INPUT);
      }, "input");
      reader.setDaemon(true);
      reader.start();
      return lines;
   }

   // The values are HLAunicodeString (IEEE Std 1516.2-2025). RtiFactory.getEncoderFactory() gives the encoding
   // helpers of the standard for every data type of a FOM.

   private byte[] encode(String text) {
      return encoders.createHLAunicodeString(text).toByteArray();
   }

   private String decode(byte[] value) {
      if (value == null) {
         return "(missing)";
      }
      try {
         return encoders.createHLAunicodeString().decode(value).getValue();
      } catch (DecoderException e) {
         return "(not an HLAunicodeString)";
      }
   }

   // ---- The callbacks of the RTI ----

   @Override
   public void objectInstanceNameReservationSucceeded(String objectInstanceName) {
      nameReserved = true;
   }

   @Override
   public void objectInstanceNameReservationFailed(String objectInstanceName) {
      nameReserved = false;
   }

   @Override
   public void discoverObjectInstance(ObjectInstanceHandle objectInstance, ObjectClassHandle objectClass,
      String objectInstanceName, FederateHandle producingFederate) {
      System.out.println("* " + objectInstanceName + " joined");
      room.put(objectInstance, objectInstanceName);
   }

   @Override
   public void reflectAttributeValues(ObjectInstanceHandle objectInstance, AttributeHandleValueMap attributeValues,
      byte[] userSuppliedTag, TransportationTypeHandle transportationType, FederateHandle producingFederate,
      RegionHandleSet optionalSentRegions) {
      // A participant whose object could not be named after it tells its name here.
      String known = room.get(objectInstance);
      if (known != null && attributeValues.containsKey(nameAttribute)) {
         String told = decode(attributeValues.get(nameAttribute));
         if (!known.equals(told)) {
            System.out.println("* " + known + " is " + told);
            room.put(objectInstance, told);
         }
      }
   }

   @Override
   public void receiveInteraction(InteractionClassHandle interactionClass, ParameterHandleValueMap parameterValues,
      byte[] userSuppliedTag, TransportationTypeHandle transportationType, FederateHandle producingFederate,
      RegionHandleSet optionalSentRegions) {
      System.out.println("<" + decode(parameterValues.get(sender)) + "> " + decode(parameterValues.get(message)));
   }

   @Override
   public void removeObjectInstance(ObjectInstanceHandle objectInstance, byte[] userSuppliedTag,
      FederateHandle producingFederate) {
      String gone = room.remove(objectInstance);
      if (gone != null) {
         System.out.println("* " + gone + " left");
      }
   }

   @Override
   public void provideAttributeValueUpdate(ObjectInstanceHandle objectInstance, AttributeHandleSet attributes,
      byte[] userSuppliedTag) {
      if (objectInstance.equals(me)) {
         try {
            tellMyName();
         } catch (RTIexception e) {
            System.err.println("cannot tell my name: " + e);
         }
      }
   }

   @Override
   public void connectionLost(String faultDescription) {
      System.err.println("* the connection to the RTI is lost: " + faultDescription);
      lost = true;
   }
}
