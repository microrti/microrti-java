package org.microrti.testing;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.exceptions.RTIexception;
import java.util.ArrayList;
import java.util.List;

/**
 * The callbacks of one federate read in the order of their delivery, each of them once: what a test reads
 * here it does not read again, unlike {@link Federate#await(String)}, which looks at every callback so far.
 *
 * <p>With the embedded RTI the callbacks a service causes at the other federates are queued for them when
 * the service returns. In the model HLA_EVOKED, {@link #rest()} therefore tells exactly what has happened;
 * in the model HLA_IMMEDIATE it tells what the thread of the connection has delivered so far.
 */
public final class Inbox {
   public final Federate federate;
   private int taken;

   public Inbox(Federate federate) {
      this.federate = federate;
   }

   /** Waits for the next callback and takes it. */
   public Recorder.Event next() throws Exception {
      long deadline = System.nanoTime() + Federate.WAIT_MILLIS * 1_000_000;
      while (true) {
         List<Recorder.Event> events = federate.recorder.events();
         if (events.size() > taken) {
            return events.get(taken++);
         }
         if (System.nanoTime() > deadline) {
            throw new AssertionError("no callback within " + Federate.WAIT_MILLIS + " ms; received: " + events);
         }
         if (federate.model == CallbackModel.HLA_EVOKED) {
            federate.rti.evokeCallback(0.05);
         } else {
            federate.recorder.awaitMore(events.size(), 50);
         }
      }
   }

   /** Waits for the next callback and takes it; it is this method of the federate ambassador. */
   public Recorder.Event next(String name) throws Exception {
      Recorder.Event event = next();
      if (!event.name.equals(name)) {
         throw new AssertionError("expected " + name + ", received " + event + " among "
            + federate.recorder.events());
      }
      return event;
   }

   /** Takes callbacks until one is this method of the federate ambassador, and returns that one. */
   public Recorder.Event skipTo(String name) throws Exception {
      while (true) {
         Recorder.Event event = next();
         if (event.name.equals(name)) {
            return event;
         }
      }
   }

   /** Takes every callback that has arrived: in the model HLA_EVOKED, after evoking what is pending. */
   public List<Recorder.Event> rest() throws RTIexception {
      federate.pump();
      List<Recorder.Event> events = federate.recorder.events();
      List<Recorder.Event> fresh = new ArrayList<>(events.subList(taken, events.size()));
      taken = events.size();
      return fresh;
   }

   /** The method names of {@link #rest()}. */
   public List<String> names() throws RTIexception {
      List<String> names = new ArrayList<>();
      for (Recorder.Event event : rest()) {
         names.add(event.name);
      }
      return names;
   }
}
