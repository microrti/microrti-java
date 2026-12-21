/*
 * Copyright 2026 The MicroRTI authors. Licensed under the Apache License, Version 2.0 (see LICENSE).
 */
package org.microrti.internal;

import hla.rti1516_2025.exceptions.CouldNotOpenFOM;
import hla.rti1516_2025.exceptions.CouldNotOpenMIM;
import hla.rti1516_2025.exceptions.ErrorReadingFOM;
import hla.rti1516_2025.exceptions.ErrorReadingMIM;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import org.microrti.internal.wire.ProtoWriter;

/**
 * The designators of FOM modules and MIMs of Create and Join Federation Execution.
 *
 * <p>In the Java API a designator is a string: a file path or a URI of a file that holds one module
 * (12.11.5.1, 12.11.5.3 of IEEE Std 1516.1-2025). Over the Federate Protocol a module travels as its
 * content, as a ZIP archive or as a URL the RTI reads (12.13.3.3 a). The string is taken as follows:
 *
 * <ul>
 * <li>a path without a scheme, a one-letter scheme being a drive ({@code C:\foms\Chat.xml}): a file of the
 * machine of the federate. The library reads it and sends its name and content, which every RTI accepts;</li>
 * <li>a {@code file:} URI: the same, a file of the machine of the federate;</li>
 * <li>a {@code jar:} URL, as the class loader gives for a resource inside a jar: read by the library through
 * the Java virtual machine;</li>
 * <li>any other URI ({@code http:}, {@code https:}...): sent as it is. The RTI reads it, on its own host,
 * if it reads URLs of that scheme.</li>
 * </ul>
 *
 * <p>A file that starts as a ZIP archive is sent as a compressed module. The standard does not say whether
 * a {@code file:} URI names a file of the federate or of the RTI when they are on different machines; the
 * Java API has no other way to name a local file by URI, so the federate's file is meant here.
 */
final class FomModules {
   private FomModules() {
   }

   /** One module, ready to be sent. */
   static final class Module {
      private final String name;
      private final byte[] content;
      private final String url;

      private Module(String name, byte[] content, String url) {
         this.name = name;
         this.content = content;
         this.url = url;
      }

      private boolean isArchive() {
         return content.length >= 4 && content[0] == 'P' && content[1] == 'K' && content[2] == 3 && content[3] == 4;
      }
   }

   /** Why a module could not be made ready. */
   private static final class Unreadable extends Exception {
      private static final long serialVersionUID = 1L;

      /** True when the resource was opened and reading it failed. */
      final boolean reading;

      Unreadable(boolean reading, String message) {
         super(message);
         this.reading = reading;
      }
   }

   private static boolean hasScheme(String designator) {
      int colon = designator.indexOf(':');
      if (colon < 2 || !isLetter(designator.charAt(0))) {
         return false;
      }
      for (int i = 1; i < colon; i++) {
         char c = designator.charAt(i);
         if (!isLetter(c) && !(c >= '0' && c <= '9') && c != '+' && c != '-' && c != '.') {
            return false;
         }
      }
      return true;
   }

   private static boolean isLetter(char c) {
      return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
   }

   private static Module resolve(String designator) throws Unreadable {
      if (designator == null) {
         throw new Unreadable(false, "the designator of a module is null");
      }
      if (!hasScheme(designator)) {
         return file(designator, designator);
      }
      String scheme = designator.substring(0, designator.indexOf(':')).toLowerCase(java.util.Locale.ROOT);
      if (scheme.equals("file")) {
         try {
            URI uri = new URI(designator);
            String path;
            try {
               path = Paths.get(uri).toString();
            } catch (IllegalArgumentException | java.nio.file.FileSystemNotFoundException e) {
               // A relative file URI, such as file:Chat.xml.
               path = uri.getSchemeSpecificPart();
            }
            return file(designator, path);
         } catch (URISyntaxException e) {
            throw new Unreadable(false, designator + ": " + e.getMessage());
         }
      }
      if (scheme.equals("jar")) {
         InputStream in;
         try {
            URLConnection connection = new URL(designator).openConnection();
            // Without the cache of jar files, the jar is closed with the stream: Windows locks an open file.
            connection.setUseCaches(false);
            in = connection.getInputStream();
         } catch (IOException | RuntimeException e) {
            throw new Unreadable(false, designator + ": " + e);
         }
         try (InputStream stream = in) {
            String name = designator.substring(designator.lastIndexOf('/') + 1);
            return new Module(name.isEmpty() ? designator : name, stream.readAllBytes(), null);
         } catch (IOException e) {
            throw new Unreadable(true, designator + ": " + e);
         }
      }
      return new Module(null, null, designator);
   }

   private static Module file(String designator, String location) throws Unreadable {
      Path path;
      InputStream in;
      try {
         path = Paths.get(location);
         if (Files.isDirectory(path)) {
            throw new Unreadable(false, designator + ": is a directory");
         }
         in = Files.newInputStream(path);
      } catch (IOException | InvalidPathException | SecurityException e) {
         throw new Unreadable(false, designator + ": " + e);
      }
      try (InputStream stream = in) {
         Path name = path.getFileName();
         return new Module(name == null ? designator : name.toString(), stream.readAllBytes(), null);
      } catch (IOException e) {
         throw new Unreadable(true, designator + ": " + e);
      }
   }

   /** A FOM module; a file that cannot be read is reported as Create and Join report it. */
   static Module fom(String designator) throws CouldNotOpenFOM, ErrorReadingFOM {
      try {
         return resolve(designator);
      } catch (Unreadable e) {
         if (e.reading) {
            throw new ErrorReadingFOM(e.getMessage());
         }
         throw new CouldNotOpenFOM(e.getMessage());
      }
   }

   /** The FOM modules of a set, in the order given. */
   static Module[] foms(String[] designators) throws CouldNotOpenFOM, ErrorReadingFOM {
      Module[] modules = new Module[designators.length];
      for (int i = 0; i < designators.length; i++) {
         modules[i] = fom(designators[i]);
      }
      return modules;
   }

   /** A MIM; a file that cannot be read is reported as Create reports it. */
   static Module mim(String designator) throws CouldNotOpenMIM, ErrorReadingMIM {
      try {
         return resolve(designator);
      } catch (Unreadable e) {
         if (e.reading) {
            throw new ErrorReadingMIM(e.getMessage());
         }
         throw new CouldNotOpenMIM(e.getMessage());
      }
   }

   /** Writes a {@code FomModule} message. */
   static void put(ProtoWriter w, int field, Module module) {
      int mark = w.begin(field);
      if (module.url != null) {
         w.stringAlways(3, module.url);
      } else if (module.isArchive()) {
         w.bytesAlways(2, module.content);
      } else {
         int file = w.begin(1);
         w.string(1, module.name);
         w.bytes(2, module.content);
         w.end(file);
      }
      w.end(mark);
   }

   /** Writes a {@code FomModuleSet} message. */
   static void putSet(ProtoWriter w, int field, Module[] modules) {
      int mark = w.begin(field);
      for (Module module : modules) {
         put(w, 1, module);
      }
      w.end(mark);
   }
}
