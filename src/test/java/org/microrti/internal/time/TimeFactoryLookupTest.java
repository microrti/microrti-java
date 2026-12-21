package org.microrti.internal.time;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.time.HLAfloat64Time;
import hla.rti1516_2025.time.HLAfloat64TimeFactory;
import hla.rti1516_2025.time.HLAinteger64Time;
import hla.rti1516_2025.time.HLAinteger64TimeFactory;
import hla.rti1516_2025.time.LogicalTimeFactory;
import hla.rti1516_2025.time.LogicalTimeFactoryFactory;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The two factories are services of {@code LogicalTimeFactory} (12.11.6.24.1 to 12.11.6.24.3). */
class TimeFactoryLookupTest {
   /** A factory interface that no provider implements. */
   private interface UnprovidedFactory extends HLAinteger64TimeFactory {
   }

   @Test
   void theSymbolicNamesFindTheFactories() {
      LogicalTimeFactory<?, ?> integer = LogicalTimeFactoryFactory.getLogicalTimeFactory("HLAinteger64Time");
      assertInstanceOf(Integer64TimeFactory.class, integer);
      assertEquals("HLAinteger64Time", integer.getName());

      LogicalTimeFactory<?, ?> real = LogicalTimeFactoryFactory.getLogicalTimeFactory("HLAfloat64Time");
      assertInstanceOf(Float64TimeFactory.class, real);
      assertEquals("HLAfloat64Time", real.getName());

      assertInstanceOf(Integer64TimeFactory.class,
            LogicalTimeFactoryFactory.getLogicalTimeFactory(HLAinteger64TimeFactory.NAME));
      assertInstanceOf(Float64TimeFactory.class,
            LogicalTimeFactoryFactory.getLogicalTimeFactory(HLAfloat64TimeFactory.NAME));
   }

   @Test
   void theEmptyNameFindsTheFloatFactory() {
      assertInstanceOf(Float64TimeFactory.class, LogicalTimeFactoryFactory.getLogicalTimeFactory(""));
   }

   @Test
   void anotherNameFindsNothing() {
      for (String name : new String[] {"HLAinteger32Time", "hlafloat64time", "HLAFloat64Time", " HLAfloat64Time",
            "HLAfloat64TimeFactory", "org.microrti.internal.time.Float64TimeFactory", " "}) {
         assertNull(LogicalTimeFactoryFactory.getLogicalTimeFactory(name), name);
      }
   }

   @Test
   void theStandardInterfacesFindTheFactories() {
      HLAinteger64TimeFactory integer = LogicalTimeFactoryFactory.getLogicalTimeFactory(HLAinteger64TimeFactory.class);
      assertInstanceOf(Integer64TimeFactory.class, integer);

      HLAfloat64TimeFactory real = LogicalTimeFactoryFactory.getLogicalTimeFactory(HLAfloat64TimeFactory.class);
      assertInstanceOf(Float64TimeFactory.class, real);

      // The implementing classes themselves are a way to ask, too.
      assertEquals(new Integer64TimeFactory(),
            LogicalTimeFactoryFactory.getLogicalTimeFactory(Integer64TimeFactory.class));
      assertEquals(new Float64TimeFactory(), LogicalTimeFactoryFactory.getLogicalTimeFactory(Float64TimeFactory.class));
      assertNull(LogicalTimeFactoryFactory.getLogicalTimeFactory(UnprovidedFactory.class));
   }

   @Test
   void theAvailableFactoriesHoldEachStandardTypeOnce() {
      Set<LogicalTimeFactory<?, ?>> factories = LogicalTimeFactoryFactory.getAvailableLogicalTimeFactories();
      assertTrue(factories.contains(new Integer64TimeFactory()));
      assertTrue(factories.contains(new Float64TimeFactory()));
      assertEquals(1, factories.stream().filter(factory -> factory.getName().equals("HLAinteger64Time")).count());
      assertEquals(1, factories.stream().filter(factory -> factory.getName().equals("HLAfloat64Time")).count());
   }

   @Test
   void aFactoryThatWasFoundMakesValues() throws Exception {
      HLAinteger64TimeFactory integer =
            (HLAinteger64TimeFactory) LogicalTimeFactoryFactory.getLogicalTimeFactory("HLAinteger64Time");
      HLAinteger64Time eight = integer.makeTime(5).add(integer.makeInterval(3));
      assertEquals(8, eight.getValue());
      assertEquals(eight, integer.decodeTime(new byte[] {0, 0, 0, 0, 0, 0, 0, 8}, 0));

      HLAfloat64TimeFactory real = (HLAfloat64TimeFactory) LogicalTimeFactoryFactory.getLogicalTimeFactory("");
      HLAfloat64Time sum = real.makeTime(1.5).add(real.makeInterval(0.25));
      assertEquals(1.75, sum.getValue());
      assertEquals(sum, real.decodeTime(new byte[] {0x3f, (byte) 0xfc, 0, 0, 0, 0, 0, 0}, 0));
   }
}
