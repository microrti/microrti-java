package org.microrti;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.AdditionalSettingsResultCode;
import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.ConfigurationResult;
import hla.rti1516_2025.FederateHandle;
import hla.rti1516_2025.ObjectInstanceHandle;
import hla.rti1516_2025.RTIambassador;
import hla.rti1516_2025.ResignAction;
import hla.rti1516_2025.RtiConfiguration;
import hla.rti1516_2025.RtiFactory;
import hla.rti1516_2025.RtiFactoryFactory;
import hla.rti1516_2025.auth.AuthorizerFactory;
import hla.rti1516_2025.auth.AuthorizerFactoryFactory;
import hla.rti1516_2025.auth.HLAnoCredentials;
import hla.rti1516_2025.auth.HLAplainTextPassword;
import hla.rti1516_2025.exceptions.AlreadyConnected;
import hla.rti1516_2025.exceptions.ConnectionFailed;
import hla.rti1516_2025.exceptions.FederateIsExecutionMember;
import hla.rti1516_2025.exceptions.NotConnected;
import hla.rti1516_2025.exceptions.RTIinternalError;
import hla.rti1516_2025.exceptions.Unauthorized;
import hla.rti1516_2025.exceptions.UnsupportedCallbackModel;
import java.time.Duration;
import java.util.Collections;
import java.util.ServiceLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.microrti.testing.Federate;
import org.microrti.testing.Fleet;
import org.microrti.testing.Foms;
import org.microrti.testing.Jvm;
import org.microrti.testing.OwnRtiProbe;
import org.microrti.testing.Recorder;

/** Connections: the factory of the standard API, the variants of Connect, RTI addresses, passwords, close. */
class ConnectionTest {
   private static EmbeddedRti quick() {
      return EmbeddedRti.builder().tickPeriod(Duration.ofMillis(5)).build();
   }

   @Test
   void theFactoryIsFoundByTheStandardApi() throws Exception {
      RtiFactory factory = RtiFactoryFactory.getRtiFactory("MicroRTI");
      assertEquals("MicroRTI", factory.rtiName());
      assertTrue(System.getProperty("microrti.project.version").startsWith(factory.rtiVersion()), factory.rtiVersion());
      assertTrue(RtiFactoryFactory.getAvailableRtiFactories().stream().anyMatch(f -> f.rtiName().equals("MicroRTI")));
      RTIambassador ambassador = RtiFactoryFactory.getRtiFactory().getRtiAmbassador();
      assertTrue(ambassador instanceof MicroRtiAmbassador);
      assertEquals("IEEE 1516-2025", ambassador.getHLAversion());
      // The encoder factory is the class of the encoding package, when the build has it.
      try {
         assertNotNull(factory.getEncoderFactory());
      } catch (RTIinternalError e) {
         assertTrue(e.getMessage().contains("org.microrti.internal.encoding.Encoders"), e.getMessage());
         assertThrows(ClassNotFoundException.class, () -> Class.forName("org.microrti.internal.encoding.Encoders"));
      }
   }

   @Test
   void aFederateOfTheStandardApiReachesTheEmbeddedRtiByItsAddress() throws Exception {
      RTIambassador first = RtiFactoryFactory.getRtiFactory("MicroRTI").getRtiAmbassador();
      RTIambassador second = RtiFactoryFactory.getRtiFactory("MicroRTI").getRtiAmbassador();
      ConfigurationResult result = first.connect(new Recorder().ambassador, CallbackModel.HLA_EVOKED,
         RtiConfiguration.createConfiguration().withRtiAddress("embedded:"));
      assertTrue(result.addressUsed);
      second.connect(new Recorder().ambassador, CallbackModel.HLA_IMMEDIATE,
         RtiConfiguration.createConfiguration().withRtiAddress("EMBEDDED:"));
      first.createFederationExecution("Shared by address", Foms.fleet());
      FederateHandle one = first.joinFederationExecution("one", "test", "Shared by address");
      // The same RTI: the second ambassador and the Java object of the shared RTI see the federation.
      second.joinFederationExecution("two", "test", "Shared by address");
      assertEquals("one", second.getFederateName(one));
      try (MicroRtiAmbassador third = EmbeddedRti.shared().ambassador()) {
         third.connect(new Recorder().ambassador, CallbackModel.HLA_EVOKED);
         assertEquals(one, new Object() {
            FederateHandle joinedAndAsked() throws Exception {
               third.joinFederationExecution("three", "test", "Shared by address");
               return third.getFederateHandle("one");
            }
         }.joinedAndAsked());
      }
      first.resignFederationExecution(ResignAction.NO_ACTION);
      second.resignFederationExecution(ResignAction.NO_ACTION);
      first.destroyFederationExecution("Shared by address");
      first.disconnect();
      second.disconnect();
   }

   @Test
   void aRegisteredSchemeReachesItsEmbeddedRti() throws Exception {
      try (EmbeddedRti embedded = quick(); MicroRtiAmbassador inside = embedded.ambassador()) {
         embedded.register("lab-test");
         assertThrows(IllegalArgumentException.class, () -> embedded.register("not a scheme"));
         assertThrows(IllegalArgumentException.class, () -> embedded.register(""));
         inside.connect(new Recorder().ambassador, CallbackModel.HLA_EVOKED);
         inside.createFederationExecution("In the lab", Foms.fleet());
         RTIambassador outside = RtiFactoryFactory.getRtiFactory("MicroRTI").getRtiAmbassador();
         ConfigurationResult result = outside.connect(new Recorder().ambassador, CallbackModel.HLA_EVOKED,
            RtiConfiguration.createConfiguration().withRtiAddress("lab-test:"));
         assertTrue(result.addressUsed);
         outside.joinFederationExecution("test", "In the lab");
         outside.resignFederationExecution(ResignAction.NO_ACTION);
         outside.disconnect();
         // An address whose scheme nothing is registered for reaches nothing.
         ConnectionFailed failed = assertThrows(ConnectionFailed.class,
            () -> outside.connect(new Recorder().ambassador, CallbackModel.HLA_EVOKED,
               RtiConfiguration.createConfiguration().withRtiAddress("no-such-scheme://nowhere")));
         assertTrue(failed.getMessage().contains("no-such-scheme"), failed.getMessage());
         assertFalse(((MicroRtiAmbassador) outside).isConnected());
      }
   }

   @Test
   void everyVariantOfConnectAndWhatTheEmbeddedRtiDidWithTheConfiguration() throws Exception {
      try (EmbeddedRti embedded = quick(); MicroRtiAmbassador rti = embedded.ambassador()) {
         Recorder recorder = new Recorder();
         assertThrows(UnsupportedCallbackModel.class, () -> rti.connect(recorder.ambassador, null));
         assertThrows(NullPointerException.class, () -> rti.connect(null, CallbackModel.HLA_EVOKED));
         ConfigurationResult plain = rti.connect(recorder.ambassador, CallbackModel.HLA_EVOKED);
         assertFalse(plain.configurationUsed);
         assertFalse(plain.addressUsed);
         assertSame(AdditionalSettingsResultCode.SETTINGS_IGNORED, plain.additionalSettingsResultCode);
         assertEquals("", plain.message);
         assertThrows(AlreadyConnected.class, () -> rti.connect(recorder.ambassador, CallbackModel.HLA_EVOKED));
         rti.disconnect();
         rti.disconnect();

         // No network session: the settings of the federate side have no effect, the address reaches
         // nothing, and the RTI ignores the setting meant for it.
         RtiConfiguration configuration = RtiConfiguration.createConfiguration().withRtiAddress("tcp://rti.example")
            .withAdditionalSettings("FED_INT_HEART=5\ncolor=blue\n");
         ConfigurationResult result = rti.connect(recorder.ambassador, CallbackModel.HLA_IMMEDIATE, configuration);
         assertFalse(result.configurationUsed);
         assertFalse(result.addressUsed);
         assertSame(AdditionalSettingsResultCode.SETTINGS_IGNORED, result.additionalSettingsResultCode);
         assertEquals("without effect on the federate side: FED_INT_HEART; additional settings ignored by the RTI: color",
            result.message);
         rti.disconnect();
         rti.connect(recorder.ambassador, CallbackModel.HLA_EVOKED, new HLAnoCredentials());
         rti.disconnect();
         rti.connect(recorder.ambassador, CallbackModel.HLA_EVOKED, configuration, new HLAnoCredentials());
         assertTrue(rti.isConnected());
         rti.disconnect();
         assertFalse(rti.isConnected());
      }
   }

   @Test
   void servicesNeedAConnection() throws Exception {
      try (EmbeddedRti embedded = quick(); MicroRtiAmbassador rti = embedded.ambassador()) {
         assertFalse(rti.isConnected());
         assertThrows(NotConnected.class, () -> rti.createFederationExecution("Nowhere", Foms.fleet()));
         // Without a connection no module is looked for: Not Connected comes first.
         assertThrows(NotConnected.class, () -> rti.createFederationExecution("Nowhere", "no such file.xml"));
         assertThrows(NotConnected.class,
            () -> rti.createFederationExecutionWithMIM("Nowhere", new String[] {"no such file.xml"}, "no such mim.xml"));
         assertThrows(NotConnected.class, () -> rti.joinFederationExecution("test", "Nowhere"));
         assertThrows(NotConnected.class,
            () -> rti.joinFederationExecution("test", "Nowhere", new String[] {"no such file.xml"}));
         assertThrows(NotConnected.class, () -> rti.resignFederationExecution(ResignAction.NO_ACTION));
         assertThrows(NotConnected.class, () -> rti.getObjectClassHandle("Vehicle"));
         assertThrows(NotConnected.class, rti::getTimeFactory);
         assertThrows(NotConnected.class, rti::getAttributeHandleFactory);
         assertThrows(NotConnected.class, rti::getRegionHandleSetFactory);
         assertFalse(rti.evokeCallback(0.0));
         assertFalse(rti.evokeMultipleCallbacks(0.0, 0.0));
         rti.disableCallbacks();
         rti.enableCallbacks();
         rti.disconnect();
         rti.close();
      }
   }

   @Test
   void aPasswordProtectedRtiWantsItsPassword() throws Exception {
      try (EmbeddedRti embedded = EmbeddedRti.builder().password("open sesame").build();
         MicroRtiAmbassador rti = embedded.ambassador()) {
         Recorder recorder = new Recorder();
         assertThrows(Unauthorized.class, () -> rti.connect(recorder.ambassador, CallbackModel.HLA_EVOKED));
         assertThrows(Unauthorized.class,
            () -> rti.connect(recorder.ambassador, CallbackModel.HLA_EVOKED, new HLAnoCredentials()));
         assertThrows(Unauthorized.class,
            () -> rti.connect(recorder.ambassador, CallbackModel.HLA_EVOKED, new HLAplainTextPassword("guess")));
         assertFalse(rti.isConnected());
         rti.connect(recorder.ambassador, CallbackModel.HLA_EVOKED, new HLAplainTextPassword("open sesame"));
         assertTrue(rti.isConnected());
         rti.createFederationExecution("Guarded", Foms.fleet());
         rti.destroyFederationExecution("Guarded");
         rti.disconnect();
      }
      // An RTI without authorization refuses a federate that presents credentials (12.5).
      try (EmbeddedRti open = quick(); MicroRtiAmbassador rti = open.ambassador()) {
         assertThrows(Unauthorized.class, () -> rti.connect(new Recorder().ambassador, CallbackModel.HLA_EVOKED,
            new HLAplainTextPassword("open sesame")));
      }
   }

   /**
    * The credentials go to the RTI, which judges them: the library registers no authorizer of its own, not
    * even the predefined {@code HLAauthorizer} of 12.11.3.2. A known deviation, written in
    * {@code docs/CONFORMANCE.md}; this test fails when the library gets an authorizer.
    */
   @Test
   void theRtiAuthorizesAndTheLibraryRegistersNoAuthorizer() throws Exception {
      assertNull(AuthorizerFactoryFactory.getAuthorizerFactory("HLAauthorizer"));
      assertFalse(ServiceLoader.load(AuthorizerFactory.class).iterator().hasNext(), "no authorizer factory at all");
      try (EmbeddedRti embedded = EmbeddedRti.builder().password("open sesame").build();
         MicroRtiAmbassador rti = embedded.ambassador()) {
         Recorder recorder = new Recorder();
         assertThrows(Unauthorized.class,
            () -> rti.connect(recorder.ambassador, CallbackModel.HLA_EVOKED, new HLAplainTextPassword("guess")));
         rti.connect(recorder.ambassador, CallbackModel.HLA_EVOKED, new HLAplainTextPassword("open sesame"));
         assertTrue(rti.isConnected());
      }
   }

   @Test
   void closeEndsTheConnectionAndTheRtiResignsTheFederate() throws Exception {
      try (EmbeddedRti embedded = quick()) {
         Federate creator = Federate.connected(embedded, CallbackModel.HLA_EVOKED);
         creator.rti.createFederationExecution("Closing", Foms.fleet());
         Federate leaving = Federate.joined(embedded, CallbackModel.HLA_EVOKED, "leaving", "Closing");
         Federate watcher = Federate.joined(embedded, CallbackModel.HLA_EVOKED, "watcher", "Closing");
         Fleet fleet = new Fleet(leaving.rti);
         leaving.rti.publishObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name));
         watcher.rti.subscribeObjectClassAttributes(fleet.vehicle, fleet.attributes(fleet.name));
         leaving.rti.setAutomaticResignDirective(ResignAction.DELETE_OBJECTS);
         ObjectInstanceHandle car = leaving.rti.registerObjectInstance(fleet.vehicle);
         assertEquals(car, watcher.await("discoverObjectInstance").argument(0));
         // Disconnect is refused while joined; close is not, and the RTI resigns the federate as a lost one.
         assertThrows(FederateIsExecutionMember.class, leaving.rti::disconnect);
         leaving.rti.close();
         assertFalse(leaving.rti.isConnected());
         assertEquals(car, watcher.await("removeObjectInstance").argument(0));
         assertThrows(NotConnected.class, () -> leaving.rti.getObjectClassHandle("Vehicle"));
         assertTrue(leaving.named("connectionLost").isEmpty(), "nothing was lost");
         leaving.rti.close();
         // The ambassador connects again and takes its name back.
         leaving.rti.connect(leaving.recorder.ambassador, CallbackModel.HLA_IMMEDIATE);
         leaving.rti.joinFederationExecution("leaving", "test", "Closing");
         // A block closes its ambassador at its end.
         MicroRtiAmbassador scoped;
         try (MicroRtiAmbassador inBlock = embedded.ambassador()) {
            scoped = inBlock;
            inBlock.connect(new Recorder().ambassador, CallbackModel.HLA_IMMEDIATE);
            inBlock.joinFederationExecution("scoped", "test", "Closing");
         }
         assertFalse(scoped.isConnected());
         leaving.leave();
         watcher.leave();
         creator.rti.destroyFederationExecution("Closing");
         creator.leave();
      }
   }

   @Test
   void anUnregisteredSchemeNoLongerReachesItsEmbeddedRti() throws Exception {
      try (EmbeddedRti first = quick(); EmbeddedRti second = quick()) {
         RTIambassador outside = RtiFactoryFactory.getRtiFactory("MicroRTI").getRtiAmbassador();
         RtiConfiguration lab = RtiConfiguration.createConfiguration().withRtiAddress("lab-gone://here");
         first.register("lab-gone");
         assertTrue(outside.connect(new Recorder().ambassador, CallbackModel.HLA_EVOKED, lab).addressUsed);
         outside.disconnect();
         assertTrue(first.unregister("LAB-GONE"), "schemes are case insensitive");
         assertFalse(first.unregister("lab-gone"), "already removed");
         ConnectionFailed failed = assertThrows(ConnectionFailed.class,
            () -> outside.connect(new Recorder().ambassador, CallbackModel.HLA_EVOKED, lab));
         assertTrue(failed.getMessage().contains("lab-gone"), failed.getMessage());

         // A scheme another RTI registered since is not the first one's to remove.
         first.register("lab-taken");
         second.register("lab-taken");
         assertFalse(first.unregister("lab-taken"));
         assertTrue(second.unregister("lab-taken"));
         assertThrows(NullPointerException.class, () -> first.unregister(null));
      }
      // The address embedded: reaches the process-wide RTI again after its scheme was removed.
      assertTrue(EmbeddedRti.shared().unregister("embedded"));
      RTIambassador shared = RtiFactoryFactory.getRtiFactory("MicroRTI").getRtiAmbassador();
      ConfigurationResult result = shared.connect(new Recorder().ambassador, CallbackModel.HLA_EVOKED,
         RtiConfiguration.createConfiguration().withRtiAddress("embedded:"));
      assertTrue(result.addressUsed);
      shared.disconnect();
   }

   /** An RTI the federate registers for the scheme {@code embedded} keeps it: the shared one does not take over. */
   @ParameterizedTest
   @ValueSource(strings = {"address", "shared"})
   void anRtiOfTheFederateKeepsTheSchemeEmbedded(String first) throws Exception {
      Jvm.Outcome outcome = Jvm.run(Collections.emptyList(), OwnRtiProbe.class, first);
      assertEquals(0, outcome.exitCode, outcome.toString());
      assertTrue(outcome.output.contains("reached its own RTI"), outcome.toString());
   }
}
