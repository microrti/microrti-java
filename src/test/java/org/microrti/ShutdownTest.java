package org.microrti;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.CallbackModel;
import java.util.Collections;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.microrti.testing.Jvm;
import org.microrti.testing.ShutdownProbe;

/**
 * The exit of the virtual machine: a federate may still leave as it chooses from its own shutdown hook; what
 * it leaves open is closed by the library afterwards ({@code ReleaseTest}, and over the network
 * {@code NetworkTest}).
 */
class ShutdownTest {
   @ParameterizedTest
   @EnumSource(names = {"HLA_EVOKED", "HLA_IMMEDIATE"})
   void aFederateResignsWithItsOwnActionFromItsShutdownHook(CallbackModel model) throws Exception {
      Jvm.Outcome outcome =
         Jvm.run(Collections.emptyList(), ShutdownProbe.class, model.name(), "embedded", "hook");
      // Delete Objects, chosen by the hook, and not the automatic resign directive No Action: the RTI removed
      // the object, as the other federate saw.
      assertTrue(outcome.output.contains("hook: the owner resigned and disconnected"), outcome.toString());
      assertTrue(outcome.output.contains("hook: the watcher saw the object removed: true"), outcome.toString());
      assertTrue(outcome.output.contains("hook: done"), outcome.toString());
      assertEquals(0, outcome.exitCode, outcome.toString());
   }
}
