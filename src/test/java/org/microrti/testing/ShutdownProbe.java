package org.microrti.testing;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.NullFederateAmbassador;
import hla.rti1516_2025.ObjectInstanceHandle;
import hla.rti1516_2025.ResignAction;
import hla.rti1516_2025.RtiConfiguration;
import hla.rti1516_2025.RtiFactoryFactory;
import hla.rti1516_2025.exceptions.RTIexception;
import org.microrti.EmbeddedRti;
import org.microrti.MicroRtiAmbassador;

/**
 * A federate that leaves from its own shutdown hook, run in a virtual machine of its own by the tests of
 * the exit: the resign action it chooses there must be the one the RTI applies, not the automatic resign
 * directive (4.1.6, 4.12).
 *
 * <p>Arguments: the callback model ({@code HLA_EVOKED} or {@code HLA_IMMEDIATE}); the RTI ({@code embedded}
 * for an RTI inside this process, else an RTI address); {@code hook} for a federate that resigns with
 * Delete Objects from its shutdown hook while its automatic resign directive is No Action, {@code no-hook}
 * for one that leaves nothing but its automatic resign directive, Delete Objects.
 *
 * <p>The federate registers one object instance, prints {@code registered}, and asks the virtual machine to
 * stop (after a line on its standard input when it uses an RTI address, so that the test can watch the
 * object first). With the RTI inside this process a second federate watches the object and tells whether
 * it was removed.
 */
public final class ShutdownProbe {
   private ShutdownProbe() {
   }

   private static void say(String line) {
      System.out.println(line);
      System.out.flush();
   }

   private static MicroRtiAmbassador connect(EmbeddedRti embedded, String address, CallbackModel model)
      throws RTIexception {
      if (embedded != null) {
         MicroRtiAmbassador rti = embedded.ambassador();
         rti.connect(new NullFederateAmbassador(), model);
         return rti;
      }
      MicroRtiAmbassador rti = (MicroRtiAmbassador) RtiFactoryFactory.getRtiFactory("MicroRTI").getRtiAmbassador();
      rti.connect(new NullFederateAmbassador(), model, RtiConfiguration.createConfiguration().withRtiAddress(address));
      return rti;
   }

   public static void main(String[] arguments) throws Exception {
      CallbackModel model = CallbackModel.valueOf(arguments[0]);
      String address = arguments[1];
      boolean hook = arguments[2].equals("hook");
      EmbeddedRti embedded = address.equals("embedded") ? new EmbeddedRti() : null;
      MicroRtiAmbassador owner = connect(embedded, address, model);
      if (embedded != null) {
         owner.createFederationExecution("Shutdown", Foms.fleet());
      }
      owner.joinFederationExecution("owner", "test", "Shutdown");
      Fleet fleet = new Fleet(owner);
      owner.setAutomaticResignDirective(hook ? ResignAction.NO_ACTION : ResignAction.DELETE_OBJECTS);
      owner.publishObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name));
      ObjectInstanceHandle car = owner.registerObjectInstance(fleet.vehicle);
      Federate watcher = null;
      if (embedded != null) {
         watcher = Federate.joined(embedded, CallbackModel.HLA_EVOKED, "watcher", "Shutdown");
         watcher.rti.subscribeObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name));
         watcher.await("discoverObjectInstance");
      }
      Federate watching = watcher;
      if (hook) {
         Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
               owner.resignFederationExecution(ResignAction.DELETE_OBJECTS);
               owner.disconnect();
               say("hook: the owner resigned and disconnected");
               if (watching != null) {
                  Recorder.Event removed = watching.await("removeObjectInstance");
                  say("hook: the watcher saw the object removed: " + car.equals(removed.argument(0)));
                  watching.rti.resignFederationExecution(ResignAction.NO_ACTION);
                  watching.rti.disconnect();
               }
               say("hook: done");
            } catch (Throwable e) {
               say("hook: " + e);
            }
         }, "federate hook"));
      }
      say("registered");
      if (embedded == null) {
         System.in.read();
      }
      say("exiting");
      System.exit(0);
   }
}
