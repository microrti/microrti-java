package org.microrti;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.ResignAction;
import hla.rti1516_2025.exceptions.CouldNotOpenFOM;
import hla.rti1516_2025.exceptions.CouldNotOpenMIM;
import hla.rti1516_2025.exceptions.ErrorReadingFOM;
import hla.rti1516_2025.exceptions.RTIexception;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.microrti.testing.Foms;
import org.microrti.testing.Recorder;

/**
 * The designators of FOM modules of the Java API (12.11.5.1, 12.11.5.3 of IEEE Std 1516.1-2025): a path or a
 * {@code file:} URI names a file of the federate, which the library reads; another URL is read by the RTI.
 */
class FomDesignatorTest {
   private EmbeddedRti embedded;
   private MicroRtiAmbassador rti;
   private int federations;

   @BeforeEach
   void connect() throws Exception {
      embedded = EmbeddedRti.builder().tickPeriod(Duration.ofMillis(5)).build();
      rti = embedded.ambassador();
      rti.connect(new Recorder().ambassador, CallbackModel.HLA_EVOKED);
   }

   @AfterEach
   void close() {
      rti.close();
      embedded.close();
   }

   /** Creates a federation execution from one designator and tells whether its FOM is the test FOM. */
   private boolean createdWithTheFleet(String designator) throws RTIexception {
      String name = "Designated-" + ++federations;
      rti.createFederationExecution(name, designator);
      rti.joinFederationExecution("test", name);
      try {
         return rti.getObjectClassName(rti.getObjectClassHandle("Vehicle.Truck")).equals("HLAobjectRoot.Vehicle.Truck");
      } finally {
         rti.resignFederationExecution(ResignAction.NO_ACTION);
         rti.destroyFederationExecution(name);
      }
   }

   @Test
   void aPathOrAFileUriNamesAFileOfTheFederate() throws Exception {
      Path fleet = Foms.path("Fleet.xml");
      assertTrue(createdWithTheFleet(fleet.toString()));
      assertTrue(createdWithTheFleet(fleet.toUri().toString()), fleet.toUri().toString());
      Path relative = Paths.get("").toAbsolutePath().relativize(fleet.toAbsolutePath());
      assertFalse(relative.isAbsolute());
      assertTrue(createdWithTheFleet(relative.toString()));
      // The RTI reads no URL at all: the library read the files itself and sent their content.
      embedded.setFomUrlPolicy(FomUrlPolicy.refused());
      assertTrue(createdWithTheFleet(fleet.toUri().toString()));
      // Every variant of Create and Join takes the same designators.
      rti.createFederationExecution("Modules", new String[] {fleet.toString()});
      rti.joinFederationExecution("test", "Modules", new String[] {fleet.toUri().toString()});
      rti.resignFederationExecution(ResignAction.NO_ACTION);
      rti.destroyFederationExecution("Modules");
      rti.createFederationExecution("Timed", fleet.toString(), "HLAinteger64Time");
      rti.joinFederationExecution("named", "test", "Timed", new String[] {fleet.toString()});
      assertEquals("HLAinteger64Time", rti.getTimeFactory().getName());
      rti.resignFederationExecution(ResignAction.NO_ACTION);
      rti.destroyFederationExecution("Timed");
   }

   @Test
   void aModuleThatCannotBeReadIsReported(@TempDir Path directory) throws Exception {
      String missing = directory.resolve("Missing.xml").toString();
      CouldNotOpenFOM notFound = assertThrows(CouldNotOpenFOM.class, () -> rti.createFederationExecution("No", missing));
      assertTrue(notFound.getMessage().contains("Missing.xml"), notFound.getMessage());
      assertThrows(CouldNotOpenFOM.class, () -> rti.createFederationExecution("No", directory.toString()));
      assertThrows(CouldNotOpenFOM.class,
         () -> rti.createFederationExecution("No", directory.resolve("Missing.xml").toUri().toString()));
      assertThrows(CouldNotOpenFOM.class, () -> rti.createFederationExecution("No", new String[] {Foms.fleet(), missing}));
      assertThrows(CouldNotOpenFOM.class, () -> rti.createFederationExecution("No", "jar:file:/no/such.jar!/Fleet.xml"));
      // Of a MIM and a FOM module that both cannot be read, the MIM is reported (4.5.5).
      assertThrows(CouldNotOpenMIM.class,
         () -> rti.createFederationExecutionWithMIM("No", new String[] {missing}, missing));
      assertThrows(CouldNotOpenFOM.class,
         () -> rti.createFederationExecutionWithMIM("No", new String[] {missing}, Foms.fleet()));
      rti.createFederationExecution("Joined", Foms.fleet());
      assertThrows(CouldNotOpenFOM.class, () -> rti.joinFederationExecution("test", "Joined", new String[] {missing}));
      // A file that is no FOM module is read and sent: the RTI judges it, not the library.
      Path text = Files.write(directory.resolve("Notes.xml"), "not a module".getBytes());
      assertThrows(ErrorReadingFOM.class, () -> rti.createFederationExecution("No", text.toString()));
      assertThrows(NullPointerException.class, () -> rti.createFederationExecution("No", (String) null));
      rti.destroyFederationExecution("Joined");
   }

   @Test
   void aModuleInsideAJarIsReadThroughTheVirtualMachine(@TempDir Path directory) throws Exception {
      Path jar = directory.resolve("foms with space.jar");
      try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(jar))) {
         out.putNextEntry(new ZipEntry("foms/Fleet.xml"));
         out.write(Files.readAllBytes(Foms.path("Fleet.xml")));
         out.closeEntry();
      }
      try (URLClassLoader loader = new URLClassLoader(new URL[] {jar.toUri().toURL()}, null)) {
         URL resource = loader.getResource("foms/Fleet.xml");
         assertEquals("jar", resource.getProtocol());
         assertTrue(createdWithTheFleet(resource.toString()), resource.toString());
      }
   }

   @Test
   void aZipArchiveIsSentAsACompressedModule(@TempDir Path directory) throws Exception {
      Path archive = directory.resolve("Fleet.zip");
      try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(archive))) {
         out.putNextEntry(new ZipEntry("Fleet.xml"));
         out.write(Files.readAllBytes(Foms.path("Fleet.xml")));
         out.closeEntry();
      }
      assertTrue(createdWithTheFleet(archive.toString()));
   }

   @Test
   void anHttpUrlIsReadByTheRti() throws Exception {
      byte[] module = Files.readAllBytes(Foms.path("Fleet.xml"));
      HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      server.createContext("/foms/Fleet.xml", exchange -> {
         exchange.sendResponseHeaders(200, module.length);
         try (OutputStream body = exchange.getResponseBody()) {
            body.write(module);
         }
      });
      server.start();
      try {
         String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/foms/Fleet.xml";
         assertTrue(createdWithTheFleet(url));
         assertThrows(CouldNotOpenFOM.class, () -> createdWithTheFleet(url.replace("Fleet.xml", "Missing.xml")));
         // The RTI reads the URL, not the library: its policy decides.
         embedded.setFomUrlPolicy(FomUrlPolicy.refused());
         assertThrows(CouldNotOpenFOM.class, () -> createdWithTheFleet(url));
         embedded.setFomUrlPolicy(FomUrlPolicy.unrestricted());
         assertTrue(createdWithTheFleet(url));
         // A URL of a scheme the RTI does not read is refused by the RTI.
         assertThrows(CouldNotOpenFOM.class, () -> createdWithTheFleet("gopher://127.0.0.1/Fleet.xml"));
      } finally {
         server.stop(0);
      }
   }

   @Test
   void thePolicyAndTheTimeLimitOfTheUrlsTheRtiReads(@TempDir Path directory) throws IOException {
      assertTrue(embedded.fomUrlPolicy().isUnrestricted());
      assertEquals("unrestricted", embedded.fomUrlPolicy().toString());
      embedded.setFomUrlPolicy(FomUrlPolicy.refused());
      assertTrue(embedded.fomUrlPolicy().isRefused());
      assertEquals(FomUrlPolicy.refused(), embedded.fomUrlPolicy());
      FomUrlPolicy inDirectory = FomUrlPolicy.directory(directory);
      embedded.setFomUrlPolicy(inDirectory);
      assertEquals(inDirectory, embedded.fomUrlPolicy());
      assertEquals(directory.toRealPath(), embedded.fomUrlPolicy().directoryPath());
      assertFalse(inDirectory.isRefused() || inDirectory.isUnrestricted());
      assertThrows(IOException.class, () -> FomUrlPolicy.directory(directory.resolve("missing")));
      assertThrows(IOException.class,
         () -> FomUrlPolicy.directory(Files.write(directory.resolve("file.txt"), new byte[0])));

      assertEquals(Duration.ofSeconds(30), embedded.fomUrlTimeout());
      embedded.setFomUrlTimeout(Duration.ofMillis(2500));
      assertEquals(Duration.ofMillis(2500), embedded.fomUrlTimeout());
      assertEquals(inDirectory, embedded.fomUrlPolicy(), "the time limit leaves the policy");
      assertThrows(IllegalArgumentException.class, () -> embedded.setFomUrlTimeout(Duration.ofSeconds(-1)));
   }
}
