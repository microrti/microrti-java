package org.microrti.testing;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.NullFederateAmbassador;
import hla.rti1516_2025.exceptions.RTIexception;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.microrti.EmbeddedRti;
import org.microrti.MicroRtiAmbassador;

/**
 * The embedded RTI of one test with the federation executions and the federates the test puts on it.
 * Closing the stage makes every federate leave and lets go of the RTI.
 */
public final class Stage implements AutoCloseable {
   private static final AtomicInteger NAMES = new AtomicInteger();

   public final EmbeddedRti embedded = EmbeddedRti.builder().tickPeriod(Duration.ofMillis(5)).build();
   private final List<Federate> federates = new ArrayList<>();

   /** A name no other federation execution of this virtual machine has. */
   public static String uniqueName() {
      return "Stage-" + NAMES.incrementAndGet();
   }

   /**
    * Creates a federation execution from FOM modules, with a logical time implementation, and returns its
    * name.
    */
   public String federation(String logicalTimeImplementationName, String... fomModules) throws RTIexception {
      String name = uniqueName();
      try (MicroRtiAmbassador creator = embedded.ambassador()) {
         creator.connect(new NullFederateAmbassador(), CallbackModel.HLA_EVOKED);
         creator.createFederationExecution(name, fomModules, logicalTimeImplementationName);
      }
      return name;
   }

   /** Creates a federation execution from the test FOM, with the default logical time, and returns its name. */
   public String fleet() throws RTIexception {
      return federation("HLAfloat64Time", Foms.fleet());
   }

   /** A federate that is connected and not joined. */
   public Federate connect(CallbackModel model) throws RTIexception {
      Federate federate = Federate.connected(embedded, model);
      federates.add(federate);
      return federate;
   }

   /** A federate of the type {@code test} joined to a federation execution. */
   public Federate join(String federation, String name, CallbackModel model) throws RTIexception {
      return join(federation, name, "test", model);
   }

   /** A federate of a given type joined to a federation execution. */
   public Federate join(String federation, String name, String type, CallbackModel model) throws RTIexception {
      Federate federate = connect(model);
      federate.handle = federate.rti.joinFederationExecution(name, type, federation);
      return federate;
   }

   /** A federate of the type {@code test} joined in the model HLA_EVOKED. */
   public Federate join(String federation, String name) throws RTIexception {
      return join(federation, name, CallbackModel.HLA_EVOKED);
   }

   @Override
   public void close() {
      for (Federate federate : federates) {
         federate.leave();
      }
      embedded.close();
   }
}
