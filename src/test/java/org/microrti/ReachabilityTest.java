package org.microrti;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.microrti.testing.Jvm;
import org.microrti.testing.LastUseProbe;

/**
 * An RTI ambassador stays reachable while one of its services runs, even when that service is its last use:
 * the release of an unreachable ambassador must never cut a connection that is in use.
 */
class ReachabilityTest {
   /**
    * The probe compiles its federate and the ambassador before their first run ({@code -Xcomp}, restricted to
    * those methods so that the virtual machine starts at once): compiled code lets go of an object after its
    * last use, which the interpreter never does, so the test does not depend on a warm-up.
    */
   @Test
   void anAmbassadorWhoseLastUseIsALongEvokeReceivesEveryCallback() throws Exception {
      Jvm.Outcome outcome = Jvm.run(Arrays.asList("-Xcomp", "-XX:CompileCommand=quiet",
         "-XX:CompileCommand=compileonly,org.microrti.testing.LastUseProbe::listen",
         "-XX:CompileCommand=compileonly,org.microrti.internal.AmbassadorBase::*"), LastUseProbe.class);
      assertTrue(outcome.output.contains("received 20 of 20"), outcome.toString());
      assertTrue(outcome.output.contains("collected during the evoke: false"), outcome.toString());
      assertEquals(0, outcome.exitCode, outcome.toString());
   }
}
