package org.microrti.testing;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.FederateHandle;
import hla.rti1516_2025.ResignAction;
import hla.rti1516_2025.exceptions.RTIexception;
import java.util.List;
import java.util.function.Predicate;
import org.microrti.EmbeddedRti;
import org.microrti.MicroRtiAmbassador;

/** One federate of a test: an RTI ambassador, its recorder and helpers that wait for callbacks. */
public final class Federate {
   /** Longest time a test waits for something that must happen. Only a failing test waits that long. */
   public static final long WAIT_MILLIS = 20_000;

   public final MicroRtiAmbassador rti;
   public final Recorder recorder = new Recorder();
   public final CallbackModel model;
   public FederateHandle handle;

   public Federate(MicroRtiAmbassador rti, CallbackModel model) {
      this.rti = rti;
      this.model = model;
   }

   /** A federate connected to an embedded RTI. */
   public static Federate connected(EmbeddedRti embedded, CallbackModel model) throws RTIexception {
      Federate federate = new Federate(embedded.ambassador(), model);
      federate.rti.connect(federate.recorder.ambassador, model);
      return federate;
   }

   /** A federate connected and joined to a federation execution that exists. */
   public static Federate joined(EmbeddedRti embedded, CallbackModel model, String name, String federation)
      throws RTIexception {
      Federate federate = connected(embedded, model);
      federate.handle = federate.rti.joinFederationExecution(name, "test", federation);
      return federate;
   }

   /** Lets the callbacks that are there arrive: evokes them in the EVOKED model. */
   public void pump() throws RTIexception {
      if (model == CallbackModel.HLA_EVOKED) {
         while (rti.evokeMultipleCallbacks(0.0, 0.05)) {
            // More are pending.
         }
      }
   }

   /**
    * Waits for a callback with this method name that satisfies the condition, among those not seen by an
    * earlier call with the same name, and returns it.
    */
   public Recorder.Event await(String name, Predicate<Recorder.Event> condition) throws Exception {
      long deadline = System.nanoTime() + WAIT_MILLIS * 1_000_000;
      while (true) {
         int known = recorder.count();
         for (Recorder.Event event : recorder.named(name)) {
            if (condition.test(event)) {
               return event;
            }
         }
         if (System.nanoTime() > deadline) {
            throw new AssertionError("no callback " + name + " within " + WAIT_MILLIS + " ms; received: "
               + recorder.events());
         }
         if (model == CallbackModel.HLA_EVOKED) {
            rti.evokeCallback(0.05);
         } else {
            recorder.awaitMore(known, 50);
         }
      }
   }

   /** Waits for the first callback with this method name. */
   public Recorder.Event await(String name) throws Exception {
      return await(name, event -> true);
   }

   /** Waits for the first callback with this method name and returns one of its arguments. */
   public <T> T awaitArgument(String name, int index) throws Exception {
      return await(name).argument(index);
   }

   /** The callbacks so far with this method name. */
   public List<Recorder.Event> named(String name) {
      return recorder.named(name);
   }

   /** Resigns and disconnects, whatever state the federate is in. */
   public void leave() {
      try {
         rti.resignFederationExecution(ResignAction.DELETE_OBJECTS_THEN_DIVEST);
      } catch (RTIexception | RuntimeException e) {
         // Not joined.
      }
      rti.close();
   }

   /** Waits until a thread waits to enter a federate ambassador that another thread is in. */
   public static void awaitAtTheGate() throws InterruptedException {
      long deadline = System.nanoTime() + WAIT_MILLIS * 1_000_000;
      while (true) {
         for (StackTraceElement[] stack : Thread.getAllStackTraces().values()) {
            for (StackTraceElement frame : stack) {
               if (frame.getClassName().endsWith(".FederateGate") && frame.getMethodName().equals("enter")) {
                  return;
               }
            }
         }
         if (System.nanoTime() > deadline) {
            throw new AssertionError("no thread waits for the federate ambassador");
         }
         Thread.sleep(2);
      }
   }
}
