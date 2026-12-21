package org.microrti;

import static org.junit.jupiter.api.Assertions.assertEquals;

import hla.rti1516_2025.RtiConfiguration;
import org.junit.jupiter.api.Test;

/** The standard API is on the class path of the tests. */
class ApiTest {
   @Test
   void aConfigurationKeepsItsRtiAddress() {
      assertEquals("localhost:15164", RtiConfiguration.createConfiguration().withRtiAddress("localhost:15164").rtiAddress());
   }
}
