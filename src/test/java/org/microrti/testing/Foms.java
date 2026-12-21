package org.microrti.testing;

import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.nio.file.Paths;

/** The FOM modules of the tests, as files. */
public final class Foms {
   private Foms() {
   }

   /** The path of a module of {@code src/test/resources/fom}. */
   public static Path path(String name) {
      URL url = Foms.class.getResource("/fom/" + name);
      if (url == null) {
         throw new IllegalStateException("no test resource fom/" + name);
      }
      try {
         return Paths.get(url.toURI());
      } catch (URISyntaxException e) {
         throw new IllegalStateException(e);
      }
   }

   /** The test FOM: vehicles, a dimension, receive order and timestamp order. */
   public static String fleet() {
      return path("Fleet.xml").toString();
   }
}
