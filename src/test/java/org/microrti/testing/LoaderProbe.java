package org.microrti.testing;

import hla.rti1516_2025.RtiFactory;
import hla.rti1516_2025.RtiFactoryFactory;
import org.microrti.EmbeddedRti;

/**
 * A user of the library on a platform it has no native library for, run in a virtual machine of its own by
 * the tests of the loader (with {@code -Dos.arch} naming another processor): every attempt must tell why.
 */
public final class LoaderProbe {
   private LoaderProbe() {
   }

   public static void main(String[] arguments) throws Exception {
      RtiFactory factory = RtiFactoryFactory.getRtiFactory("MicroRTI");
      System.out.println("version: " + factory.rtiVersion());
      for (int attempt = 1; attempt <= 2; attempt++) {
         try {
            factory.getRtiAmbassador();
            System.out.println("ambassador " + attempt + ": created");
         } catch (Exception e) {
            System.out.println("ambassador " + attempt + ": " + e.getMessage());
         }
      }
      try {
         new EmbeddedRti().close();
         System.out.println("embedded: created");
      } catch (LinkageError e) {
         System.out.println("embedded: " + e.getMessage());
      }
   }
}
