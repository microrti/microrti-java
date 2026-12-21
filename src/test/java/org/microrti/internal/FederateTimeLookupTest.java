package org.microrti.internal;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.ResignAction;
import hla.rti1516_2025.exceptions.CouldNotCreateLogicalTimeFactory;
import hla.rti1516_2025.exceptions.FederateNotExecutionMember;
import hla.rti1516_2025.time.LogicalTimeFactory;
import java.io.IOException;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.microrti.internal.time.Float64TimeFactory;
import org.microrti.internal.time.Integer64TimeFactory;
import org.microrti.internal.wire.ProtoWriter;
import org.microrti.testing.Recorder;
import org.microrti.testing.SubclassTimes;
import org.microrti.testing.TickTimes;

/**
 * How the RTI ambassador finds and uses a logical time factory of the federate: whatever classes it makes,
 * past service entries that cannot be loaded, once per name, and with the implementation the native library
 * names with each callback.
 */
class FederateTimeLookupTest {
   private static final String SERVICE = "META-INF/services/" + LogicalTimeFactory.class.getName();

   /** A service entry whose class cannot be linked. */
   private static final String UNLINKABLE = "org.microrti.testing.Unlinkable";

   @TempDir
   Path directory;

   /**
    * A context class loader whose logical time factory services begin with the given entries. It counts the
    * lookups of these services, and the class {@link #UNLINKABLE} fails to link there.
    */
   private static final class Providers extends ClassLoader {
      final URL extra;
      final AtomicInteger lookups = new AtomicInteger();

      Providers(Path directory, String... entries) throws IOException {
         super(FederateTimeLookupTest.class.getClassLoader());
         Path file = Files.createTempFile(directory, "services", ".txt");
         Files.write(file, (String.join("\n", entries) + "\n").getBytes(StandardCharsets.UTF_8));
         this.extra = file.toUri().toURL();
      }

      @Override
      public Enumeration<URL> getResources(String name) throws IOException {
         if (!name.equals(SERVICE)) {
            return super.getResources(name);
         }
         lookups.incrementAndGet();
         List<URL> found = new ArrayList<>();
         found.add(extra);
         found.addAll(Collections.list(super.getResources(name)));
         return Collections.enumeration(found);
      }

      @Override
      protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
         if (name.equals(UNLINKABLE)) {
            throw new NoClassDefFoundError("org/microrti/testing/MissingSuperclass");
         }
         return super.loadClass(name, resolve);
      }
   }

   private interface Body {
      void run() throws Exception;
   }

   /** Runs {@code body} with {@code loader} as the context class loader of this thread. */
   private static void with(ClassLoader loader, Body body) throws Exception {
      Thread thread = Thread.currentThread();
      ClassLoader before = thread.getContextClassLoader();
      thread.setContextClassLoader(loader);
      try {
         body.run();
      } finally {
         thread.setContextClassLoader(before);
      }
   }

   private static void join(MockRti mock, String timeName) throws Exception {
      mock.pushJoinReply(timeName);
      mock.rti.joinFederationExecution("Mock", "test", "Scripted");
   }

   private static byte[] grant(byte[] time) {
      ProtoWriter w = new ProtoWriter(32);
      Codec.data(w, 1, time);
      return w.toByteArray();
   }

   @Test
   void aTimeOfTheFederateIsSentWhateverClassesItsFactoryMakes() throws Exception {
      Providers providers = new Providers(directory, SubclassTimes.class.getName());
      MockRti mock = new MockRti().connect(CallbackModel.HLA_EVOKED);
      with(providers, () -> join(mock, SubclassTimes.NAME));
      SubclassTimes factory = (SubclassTimes) mock.rti.getTimeFactory();
      // Its initial time is of a subclass and its zero interval null: its other values are still its own.
      assertArrayEquals(ByteBuffer.allocate(8).putLong(42).array(), mock.rti.timeBytes(factory.makeTime(42)));
      assertEquals(8, mock.rti.timeBytes(factory.makeInitial()).length);
      assertArrayEquals(TickTimes.encoded(3), mock.rti.intervalBytes(TickTimes.interval(3)));
      // A value of one of the two standard implementations is no time of it.
      assertEquals(0, mock.rti.timeBytes(new Integer64TimeFactory().makeTime(42)).length);
      assertEquals(0, mock.rti.timeBytes(new Float64TimeFactory().makeTime(42)).length);
      assertEquals(0, mock.rti.intervalBytes(new Float64TimeFactory().makeInterval(1.0)).length);
      mock.rti.close();
   }

   @Test
   void anEntryThatCannotBeLoadedDoesNotHideTheFactoryOfTheFederate() throws Exception {
      for (String broken : new String[] {UNLINKABLE, "org.microrti.testing.DoesNotExist"}) {
         MockRti mock = new MockRti().connect(CallbackModel.HLA_EVOKED);
         with(new Providers(directory, broken), () -> join(mock, TickTimes.NAME));
         assertSame(TickTimes.class, mock.rti.getTimeFactory().getClass(), broken);
         assertEquals(Collections.singletonList("JoinFederationExecutionWithNameRequest"), mock.takeRequests());
         mock.rti.close();
      }
   }

   @Test
   void aLookupThatFailsRefusesTheJoinWithItsCauseAndResigns() throws Exception {
      MockRti mock = new MockRti().connect(CallbackModel.HLA_EVOKED);
      CouldNotCreateLogicalTimeFactory refused = assertThrows(CouldNotCreateLogicalTimeFactory.class,
         () -> with(new Providers(directory, UNLINKABLE), () -> join(mock, "TestNowhereTime")));
      assertTrue(refused.getMessage().contains("TestNowhereTime"), refused.getMessage());
      assertInstanceOf(NoClassDefFoundError.class, refused.getCause());
      assertEquals(Arrays.asList("JoinFederationExecutionWithNameRequest", "ResignFederationExecutionRequest"),
         mock.takeRequests());
      assertThrows(FederateNotExecutionMember.class, mock.rti::getTimeFactory);
      mock.rti.close();
   }

   /**
    * A callback the RTI sent before the federate resigned and joined a federation execution of another
    * implementation is decoded with the factory of its own membership, found once at its Join: not looked
    * up again where the class path cannot give it.
    */
   @Test
   void aCallbackOfAPreviousMembershipIsDecodedWithTheFactoryOfThatMembership() throws Exception {
      MockRti mock = new MockRti().connect(CallbackModel.HLA_EVOKED).join(TickTimes.NAME);
      mock.pushCallback("TimeAdvanceGrant", grant(TickTimes.encoded(7)));
      mock.rti.resignFederationExecution(ResignAction.NO_ACTION);
      join(mock, "HLAinteger64Time");
      Providers providers = new Providers(directory, UNLINKABLE);
      with(providers, () -> mock.rti.evokeCallback(1.0));
      assertEquals(Collections.singletonList("ok"), mock.callbackResponses());
      Recorder.Event granted = mock.recorder.named("timeAdvanceGrant").get(0);
      assertEquals(7, granted.<TickTimes.Time>argument(0).ticks);
      assertEquals(0, providers.lookups.get());
      // The ambassador delivers the next callback, of the new membership.
      mock.pushCallback("TimeAdvanceGrant", grant(ByteBuffer.allocate(8).putLong(8).array()));
      mock.rti.evokeCallback(1.0);
      assertEquals(Arrays.asList("ok", "ok"), mock.callbackResponses());
      mock.rti.close();
   }

   /**
    * The empty name, which the Federate Protocol does not allow in the result of Join, is the default of
    * 4.5.1 d: the {@code HLAfloat64Time} of this library, not one looked up on the class path, and the
    * callbacks are decoded without looking anything up.
    */
   @Test
   void theEmptyNameIsTheHLAfloat64TimeOfThisLibrary() throws Exception {
      MockRti standard = new MockRti().connect(CallbackModel.HLA_EVOKED).join("HLAfloat64Time");
      Providers providers = new Providers(directory);
      MockRti mock = new MockRti().connect(CallbackModel.HLA_EVOKED);
      with(providers, () -> {
         join(mock, "");
         assertSame(standard.rti.getTimeFactory(), mock.rti.getTimeFactory());
         for (int i = 0; i < 5; i++) {
            mock.pushCallback("TimeAdvanceGrant", grant(ByteBuffer.allocate(8).putDouble(i).array()));
            mock.rti.evokeCallback(1.0);
         }
      });
      assertEquals(Collections.nCopies(5, "ok"), mock.callbackResponses());
      assertEquals(0, providers.lookups.get());
      assertSame(Float64TimeFactory.class, mock.rti.getTimeFactory().getClass());
      standard.rti.close();
      mock.rti.close();
   }
}
