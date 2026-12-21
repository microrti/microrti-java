package org.microrti.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.time.HLAinteger64Time;
import hla.rti1516_2025.time.LogicalTimeFactory;
import hla.rti1516_2025.time.LogicalTimeFactoryFactory;
import java.io.IOException;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.microrti.internal.time.Float64TimeFactory;
import org.microrti.internal.time.Integer64TimeFactory;
import org.microrti.internal.wire.ProtoWriter;
import org.microrti.testing.Federate;
import org.microrti.testing.ForeignIntegerTimes;
import org.microrti.testing.Recorder;

/**
 * The logical time implementation of a federation execution, as the RTI ambassador takes it at Join: always
 * one of this library, and in place before a callback of that federation execution is decoded.
 */
class JoinTimeFactoryTest {
   private static final String SERVICE = "META-INF/services/" + LogicalTimeFactory.class.getName();

   @TempDir
   Path directory;

   /**
    * A class loader that finds a foreign {@code HLAinteger64Time} factory before every other one, and that
    * may hold back whoever looks factories up until the test lets it go.
    */
   private static final class Shadowing extends ClassLoader {
      final URL services;
      final CountDownLatch entered = new CountDownLatch(1);
      final CountDownLatch release;

      Shadowing(URL services, boolean holding) {
         super(JoinTimeFactoryTest.class.getClassLoader());
         this.services = services;
         this.release = new CountDownLatch(holding ? 1 : 0);
      }

      @Override
      public Enumeration<URL> getResources(String name) throws IOException {
         if (!name.equals(SERVICE)) {
            return super.getResources(name);
         }
         entered.countDown();
         try {
            release.await(Federate.WAIT_MILLIS, TimeUnit.MILLISECONDS);
         } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
         }
         List<URL> found = new ArrayList<>();
         found.add(services);
         found.addAll(Collections.list(super.getResources(name)));
         return Collections.enumeration(found);
      }
   }

   private Shadowing shadowing(boolean holding) throws IOException {
      Path file = directory.resolve("services");
      Files.write(file, (ForeignIntegerTimes.class.getName() + "\n").getBytes(StandardCharsets.UTF_8));
      return new Shadowing(file.toUri().toURL(), holding);
   }

   /** A Time Advance Grant callback with this integer time. */
   private static byte[] grant(long time) {
      ProtoWriter w = new ProtoWriter(32);
      Codec.data(w, 1, ByteBuffer.allocate(8).putLong(time).array());
      return w.toByteArray();
   }

   @Test
   void aFactoryOfAnotherLibraryRegisteredFirstIsNotTaken() throws Exception {
      Shadowing loader = shadowing(false);
      Thread thread = Thread.currentThread();
      ClassLoader before = thread.getContextClassLoader();
      MockRti integers = new MockRti().connect(CallbackModel.HLA_EVOKED);
      MockRti floats = new MockRti().connect(CallbackModel.HLA_EVOKED);
      thread.setContextClassLoader(loader);
      try {
         // The standard lookup finds the foreign factory first: that is the situation of the test.
         assertSame(ForeignIntegerTimes.class,
            LogicalTimeFactoryFactory.getLogicalTimeFactory(HLAinteger64Time.class.getSimpleName()).getClass());
         integers.join("HLAinteger64Time");
         floats.join("HLAfloat64Time");
      } finally {
         thread.setContextClassLoader(before);
      }
      assertSame(Integer64TimeFactory.class, integers.rti.getTimeFactory().getClass());
      assertSame(Float64TimeFactory.class, floats.rti.getTimeFactory().getClass());
      // The callbacks are decoded by the factory of the library as well.
      integers.pushCallback("TimeAdvanceGrant", grant(7));
      integers.rti.evokeCallback(1.0);
      Recorder.Event granted = integers.recorder.named("timeAdvanceGrant").get(0);
      assertSame(new Integer64TimeFactory().makeTime(0).getClass(), granted.argument(0).getClass());
      assertEquals(7, granted.<HLAinteger64Time>argument(0).getValue());
      assertEquals(Collections.singletonList("ok"), integers.callbackResponses());
   }

   /**
    * The native library delivers the callbacks it received during a Join once that Join has its outcome
    * there; the Java side must know the logical time implementation by then. The lookup of the factories
    * is held back here, which keeps the Java side of the Join from finishing for as long as the test wants
    * when it uses that lookup.
    */
   @Test
   void aCallbackThatArrivesAsJoinReturnsIsDecodedWithTheTimeOfThatJoin() throws Exception {
      Shadowing loader = shadowing(true);
      MockRti mock = new MockRti().connect(CallbackModel.HLA_IMMEDIATE);
      List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
      Thread joining = new Thread(() -> {
         try {
            mock.join("HLAinteger64Time");
         } catch (Throwable e) {
            failures.add(e);
         }
      }, "joining");
      joining.setContextClassLoader(loader);
      joining.start();
      long deadline = System.nanoTime() + Federate.WAIT_MILLIS * 1_000_000;
      while (loader.entered.getCount() > 0 && joining.isAlive()) {
         assertTrue(System.nanoTime() < deadline, "the join neither ends nor looks factories up");
         Thread.sleep(5);
      }
      mock.pushCallback("TimeAdvanceGrant", grant(42));
      try {
         while (mock.callbackResponses().isEmpty()) {
            assertTrue(System.nanoTime() < deadline, "the callback is answered");
            mock.recorder.awaitMore(mock.recorder.count(), 20);
         }
      } finally {
         loader.release.countDown();
         joining.join(Federate.WAIT_MILLIS);
      }
      assertEquals(Collections.emptyList(), failures);
      assertEquals(Collections.singletonList("ok"), mock.callbackResponses());
      Recorder.Event granted = mock.recorder.named("timeAdvanceGrant").get(0);
      assertEquals(42, granted.<HLAinteger64Time>argument(0).getValue());
      mock.rti.close();
   }
}
