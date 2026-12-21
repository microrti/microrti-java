package org.microrti.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.RTIambassador;
import hla.rti1516_2025.exceptions.FederateNotExecutionMember;
import hla.rti1516_2025.exceptions.NotConnected;
import hla.rti1516_2025.exceptions.RTIexception;
import hla.rti1516_2025.exceptions.RestoreInProgress;
import hla.rti1516_2025.exceptions.SaveInProgress;
import java.time.Duration;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.microrti.EmbeddedRti;
import org.microrti.MicroRtiAmbassador;

/**
 * One federation execution with the FOM {@code Harbor.xml} on an embedded RTI of its own, and its federates.
 *
 * <p>{@link #told} gives what a federate received since the last time it was asked, once everything the
 * test caused so far has arrived: the federate invokes a service whose answer is a callback to itself and
 * reads its callbacks up to that answer. The callbacks of one federate keep their order, so whatever was
 * caused before the answer was delivered before it. "Nothing arrived" is then a fact a test can assert, in
 * both callback models, without waiting for a time to pass.
 */
public final class HarborFederation implements AutoCloseable {
   /** One service invocation with arguments that are valid in a joined federate. */
   @FunctionalInterface
   public interface Service {
      void invoke(RTIambassador rti) throws Exception;
   }

   /** The callback that ends a reading: the answer to List Federation Executions (4.7, 4.8). */
   private static final String ANSWER = "reportFederationExecutions";
   private static final AtomicInteger NAMES = new AtomicInteger();

   public final EmbeddedRti embedded;
   /** The name of the federation execution. */
   public final String name;
   private final List<Federate> federates = new ArrayList<>();
   private final List<MicroRtiAmbassador> ambassadors = new ArrayList<>();
   private final Map<Federate, Integer> read = new IdentityHashMap<>();

   public HarborFederation() throws RTIexception {
      embedded = EmbeddedRti.builder().tickPeriod(Duration.ofMillis(5)).build();
      name = "Harbor-" + NAMES.incrementAndGet();
      try (MicroRtiAmbassador creator = embedded.ambassador()) {
         creator.connect(new Recorder().ambassador, CallbackModel.HLA_EVOKED);
         creator.createFederationExecution(name, Harbor.fom());
      }
   }

   /** A federate joined in the model {@code HLA_EVOKED}. */
   public Federate join(String federateName) throws RTIexception {
      return join(federateName, CallbackModel.HLA_EVOKED);
   }

   public Federate join(String federateName, CallbackModel model) throws RTIexception {
      Federate federate = Federate.joined(embedded, model, federateName, name);
      federates.add(federate);
      return federate;
   }

   /** A federate that is connected and has not joined. */
   public Federate outsider() throws RTIexception {
      Federate federate = Federate.connected(embedded, CallbackModel.HLA_EVOKED);
      federates.add(federate);
      return federate;
   }

   /** An ambassador that is not connected. */
   public MicroRtiAmbassador unconnected() {
      MicroRtiAmbassador ambassador = embedded.ambassador();
      ambassadors.add(ambassador);
      return ambassador;
   }

   /** Every federate leaves, then the RTI ends. */
   @Override
   public void close() {
      for (Federate federate : federates) {
         federate.leave();
      }
      for (MicroRtiAmbassador ambassador : ambassadors) {
         ambassador.close();
      }
      embedded.close();
   }

   // ---- What a federate received ----

   /**
    * The callbacks the federate received since the last call for it, in the order of delivery, after
    * everything caused so far has arrived.
    */
   public List<Recorder.Event> told(Federate federate) throws Exception {
      int answers = federate.named(ANSWER).size();
      federate.rti.listFederationExecutions();
      federate.await(ANSWER, event -> federate.named(ANSWER).size() > answers);
      List<Recorder.Event> all = federate.recorder.events();
      int from = read.getOrDefault(federate, 0);
      read.put(federate, all.size());
      return all.subList(from, all.size()).stream().filter(event -> !event.name.equals(ANSWER))
         .collect(Collectors.toList());
   }

   /** The names of callbacks, in their order. */
   public static List<String> names(List<Recorder.Event> events) {
      return events.stream().map(event -> event.name).collect(Collectors.toList());
   }

   /** Asserts that the federate received exactly one callback since the last call for it, and returns it. */
   public Recorder.Event one(Federate federate, String callback) throws Exception {
      List<Recorder.Event> events = told(federate);
      assertEquals(List.of(callback), names(events), () -> "callbacks received: " + events);
      return events.get(0);
   }

   /** Asserts that the federate received these callbacks, in this order, since the last call for it. */
   public List<Recorder.Event> exactly(Federate federate, String... callbacks) throws Exception {
      List<Recorder.Event> events = told(federate);
      assertEquals(List.of(callbacks), names(events), () -> "callbacks received: " + events);
      return events;
   }

   /** Asserts that the federate received nothing since the last call for it. */
   public void nothing(Federate federate) throws Exception {
      List<Recorder.Event> events = told(federate);
      assertEquals(List.of(), names(events), () -> "callbacks received: " + events);
   }

   // ---- The exceptions every service has for the state of the federate ----

   /**
    * Asserts that each service raises Not Connected on an ambassador without connection and Federate Not
    * Execution Member on a connected one that has not joined.
    */
   public void assertNeedAJoinedFederate(Map<String, Service> services) throws RTIexception {
      MicroRtiAmbassador closed = unconnected();
      MicroRtiAmbassador connected = outsider().rti;
      for (Map.Entry<String, Service> service : services.entrySet()) {
         assertThrows(NotConnected.class, () -> service.getValue().invoke(closed), service.getKey());
         assertThrows(FederateNotExecutionMember.class, () -> service.getValue().invoke(connected),
            service.getKey());
      }
   }

   /**
    * Saves the federation execution and restores it, with every joined federate doing its part, and asserts
    * that {@code federate} is refused each service with Save In Progress while the save is in progress and
    * with Restore In Progress while the restore is.
    */
   public void assertRefusedDuringSaveAndRestore(Federate federate, Map<String, Service> services)
      throws Exception {
      List<Federate> members = federates.stream().filter(member -> member.handle != null)
         .collect(Collectors.toList());
      String label = "state-" + NAMES.incrementAndGet();
      federate.rti.requestFederationSave(label);
      for (Federate member : members) {
         member.await("initiateFederateSave", event -> label.equals(event.argument(0)));
      }
      for (Map.Entry<String, Service> service : services.entrySet()) {
         assertThrows(SaveInProgress.class, () -> service.getValue().invoke(federate.rti), service.getKey());
      }
      for (Federate member : members) {
         member.rti.federateSaveBegun();
         member.rti.federateSaveComplete();
      }
      for (Federate member : members) {
         member.await("federationSaved");
      }
      federate.rti.requestFederationRestore(label);
      federate.await("requestFederationRestoreSucceeded", event -> label.equals(event.argument(0)));
      for (Federate member : members) {
         member.await("initiateFederateRestore", event -> label.equals(event.argument(0)));
      }
      for (Map.Entry<String, Service> service : services.entrySet()) {
         assertThrows(RestoreInProgress.class, () -> service.getValue().invoke(federate.rti),
            service.getKey());
      }
      for (Federate member : members) {
         member.rti.federateRestoreComplete();
      }
      for (Federate member : members) {
         member.await("federationRestored");
      }
   }
}
