/*
 * Copyright 2026 The MicroRTI authors. Licensed under the Apache License, Version 2.0 (see LICENSE).
 */
package org.microrti.internal;

import hla.rti1516_2025.AttributeHandleFactory;
import hla.rti1516_2025.AttributeHandleSetFactory;
import hla.rti1516_2025.AttributeHandleValueMapFactory;
import hla.rti1516_2025.AttributeSetRegionSetPairListFactory;
import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.ConfigurationResult;
import hla.rti1516_2025.DimensionHandleFactory;
import hla.rti1516_2025.DimensionHandleSetFactory;
import hla.rti1516_2025.FederateAmbassador;
import hla.rti1516_2025.FederateHandle;
import hla.rti1516_2025.FederateHandleFactory;
import hla.rti1516_2025.FederateHandleSetFactory;
import hla.rti1516_2025.InteractionClassHandleFactory;
import hla.rti1516_2025.InteractionClassHandleSetFactory;
import hla.rti1516_2025.MessageRetractionHandleFactory;
import hla.rti1516_2025.ObjectClassHandleFactory;
import hla.rti1516_2025.ObjectInstanceHandleFactory;
import hla.rti1516_2025.ParameterHandleFactory;
import hla.rti1516_2025.ParameterHandleValueMapFactory;
import hla.rti1516_2025.RegionHandleFactory;
import hla.rti1516_2025.RegionHandleSetFactory;
import hla.rti1516_2025.ResignAction;
import hla.rti1516_2025.RtiConfiguration;
import hla.rti1516_2025.TransportationTypeHandle;
import hla.rti1516_2025.TransportationTypeHandleFactory;
import hla.rti1516_2025.auth.Credentials;
import hla.rti1516_2025.exceptions.AlreadyConnected;
import hla.rti1516_2025.exceptions.CallNotAllowedFromWithinCallback;
import hla.rti1516_2025.exceptions.ConnectionFailed;
import hla.rti1516_2025.exceptions.CouldNotCreateLogicalTimeFactory;
import hla.rti1516_2025.exceptions.CouldNotDecode;
import hla.rti1516_2025.exceptions.CouldNotOpenFOM;
import hla.rti1516_2025.exceptions.ErrorReadingFOM;
import hla.rti1516_2025.exceptions.FederateAlreadyExecutionMember;
import hla.rti1516_2025.exceptions.FederateInternalError;
import hla.rti1516_2025.exceptions.FederateIsExecutionMember;
import hla.rti1516_2025.exceptions.FederateNameAlreadyInUse;
import hla.rti1516_2025.exceptions.FederateNotExecutionMember;
import hla.rti1516_2025.exceptions.FederateOwnsAttributes;
import hla.rti1516_2025.exceptions.FederationExecutionDoesNotExist;
import hla.rti1516_2025.exceptions.InconsistentFOM;
import hla.rti1516_2025.exceptions.InvalidCredentials;
import hla.rti1516_2025.exceptions.InvalidFOM;
import hla.rti1516_2025.exceptions.InvalidLogicalTime;
import hla.rti1516_2025.exceptions.InvalidLookahead;
import hla.rti1516_2025.exceptions.InvalidResignAction;
import hla.rti1516_2025.exceptions.InvalidTransportationName;
import hla.rti1516_2025.exceptions.NotConnected;
import hla.rti1516_2025.exceptions.OwnershipAcquisitionPending;
import hla.rti1516_2025.exceptions.RTIexception;
import hla.rti1516_2025.exceptions.RTIinternalError;
import hla.rti1516_2025.exceptions.RestoreInProgress;
import hla.rti1516_2025.exceptions.SaveInProgress;
import hla.rti1516_2025.exceptions.Unauthorized;
import hla.rti1516_2025.exceptions.UnsupportedCallbackModel;
import hla.rti1516_2025.time.HLAfloat64Interval;
import hla.rti1516_2025.time.HLAfloat64Time;
import hla.rti1516_2025.time.HLAfloat64TimeFactory;
import hla.rti1516_2025.time.HLAinteger64Interval;
import hla.rti1516_2025.time.HLAinteger64Time;
import hla.rti1516_2025.time.HLAinteger64TimeFactory;
import hla.rti1516_2025.time.LogicalTime;
import hla.rti1516_2025.time.LogicalTimeFactory;
import hla.rti1516_2025.time.LogicalTimeFactoryFactory;
import hla.rti1516_2025.time.LogicalTimeInterval;
import java.lang.ref.Cleaner;
import java.lang.ref.Reference;
import java.util.Iterator;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import org.microrti.internal.time.Float64TimeFactory;
import org.microrti.internal.time.Integer64TimeFactory;
import org.microrti.internal.wire.ProtoReader;
import org.microrti.internal.wire.ProtoWriter;
import org.microrti.internal.wire.WireException;

/**
 * The part of the RTI ambassador that is written by hand: everything with state.
 *
 * <p>The native library keeps the state of the connection (the RTI ambassador of the MicroRTI Rust client):
 * Connect, Disconnect, Join and Resign Federation Execution, Evoke Callback, Evoke Multiple Callbacks,
 * Enable and Disable Callbacks go to it as such. Every other service is a method of the generated subclass
 * {@link RtiAmbassadorImpl}, which encodes a request and exchanges it through {@link #exchange}.
 *
 * <p><b>Callbacks.</b> The native library delivers callbacks inside Evoke Callback and Evoke Multiple
 * Callbacks only, on the Java thread that invoked them, by calling {@link #deliver}. With the callback
 * model HLA_EVOKED that thread is the federate's; with HLA_IMMEDIATE it is a daemon thread of this class,
 * one per connection, that evokes without end. No thread of the native library ever enters Java.
 *
 * <p><b>Release.</b> The native ambassador is released when this object becomes unreachable, which ends its
 * connection as {@link #close} does. A connection in the HLA_IMMEDIATE model keeps the object reachable:
 * its thread delivers to it. Every method that hands {@link #handle} to the native library keeps this object
 * reachable until the native call has returned ({@link Reference#reachabilityFence}): a service, above all a
 * long Evoke, may be the last use of the ambassador, and compiled code would otherwise let it be collected,
 * and its connection closed, while the call still runs.
 */
abstract class AmbassadorBase implements AutoCloseable {
   private static final System.Logger LOG = System.getLogger("org.microrti");

   private static final Cleaner CLEANER = Cleaner.create();

   private static final AtomicLong CONNECTIONS = new AtomicLong();

   private static final AtomicBoolean HOOK = new AtomicBoolean();

   /**
    * System property: {@code false} registers no shutdown hook; the connections then end with the process.
    * Read when the first RTI ambassador is made.
    */
   static final String EXIT_CLOSE = "org.microrti.exit.close";

   /**
    * System property: how long, in milliseconds, the shutdown hook waits for the connections to end before it
    * closes those still open. Read when the virtual machine stops.
    */
   static final String EXIT_GRACE = "org.microrti.exit.grace";

   private static final long DEFAULT_EXIT_GRACE_MILLIS = 2000;

   /** How long the shutdown hook waits for the RTIs to answer when it closes the connections, in seconds. */
   private static final double EXIT_CLOSE_SECONDS = 2.0;

   /** The numbers of the native ambassadors not released yet, for the shutdown hook to look at. */
   private static final Set<Long> HANDLES = ConcurrentHashMap.newKeySet();

   /** How long the thread of the HLA_IMMEDIATE model stays in the native library at a time, in seconds. */
   private static final double SLICE = 0.2;

   /** The number of the native ambassador. */
   final long handle;

   /**
    * Held outside any callback by who asks for the turn or has it ({@link #takeTurn}). A virtual thread that waits
    * inside the native library keeps the thread that carries it, which the one that has the turn may need to go
    * on: here it does not, and one of them at most waits there.
    */
   private final ReentrantLock outside = new ReentrantLock();

   /** The connections whose callbacks may still arrive, by number. */
   private final ConcurrentHashMap<Long, Connection> connections = new ConcurrentHashMap<>();

   private final AtomicReference<Connection> current = new AtomicReference<>();

   /**
    * The connection of the callback in progress, if any. Callbacks of one ambassador never run concurrently;
    * whether the calling thread is the one delivering is the native library's to say.
    */
   private volatile Connection deliveringConnection;

   /**
    * The logical time implementation of the latest join, which {@link #getTimeFactory} returns and the
    * services encode and decode their times with.
    */
   private volatile LogicalTimeFactory<?, ?> timeFactory;

   /**
    * The logical time implementation of the callback in progress, which its times are decoded with: the one
    * the native library names with the callback, that of the Join the callback belongs to (also while that
    * Join is returning here, and after a resignation). Read and written only by the thread delivering it.
    */
   private LogicalTimeFactory<?, ?> callbackTimeFactory;

   /** The logical time factories found for this ambassador, by the name the RTI gave. */
   private final ConcurrentHashMap<String, LogicalTimeFactory<?, ?>> factories = new ConcurrentHashMap<>();

   private final Handles.AttributeFactory attributeHandles = new Handles.AttributeFactory(this);
   private final Handles.DimensionFactory dimensionHandles = new Handles.DimensionFactory(this);
   private final Handles.FederateFactory federateHandles = new Handles.FederateFactory(this);
   private final Handles.InteractionClassFactory interactionClassHandles = new Handles.InteractionClassFactory(this);
   private final Handles.MessageRetractionFactory messageRetractionHandles = new Handles.MessageRetractionFactory(this);
   private final Handles.ObjectClassFactory objectClassHandles = new Handles.ObjectClassFactory(this);
   private final Handles.ObjectInstanceFactory objectInstanceHandles = new Handles.ObjectInstanceFactory(this);
   private final Handles.ParameterFactory parameterHandles = new Handles.ParameterFactory(this);
   private final Handles.RegionFactory regionHandles = new Handles.RegionFactory(this);
   private final Handles.TransportationTypeFactory transportationTypeHandles =
      new Handles.TransportationTypeFactory(this);

   /** One connection: what Connect was given, and its thread in the HLA_IMMEDIATE model. */
   private static final class Connection {
      final long id;
      final FederateAmbassador federate;
      /** Keeps two connections given the same federate ambassador from calling it at once (12.8). */
      final FederateGate gate;
      final boolean immediate;
      /** What Close and Disconnect wait for: the thread of the HLA_IMMEDIATE model. */
      volatile Thread thread;
      /** Guarded by this object: a Disconnect is in progress; the connection is over. */
      boolean paused;
      boolean ended;

      Connection(long id, FederateAmbassador federate, boolean immediate) {
         this.id = id;
         this.federate = federate;
         this.gate = FederateGate.of(federate);
         this.immediate = immediate;
      }
   }

   /**
    * The task of the thread of a connection in the HLA_IMMEDIATE model. A thread that has ended keeps its
    * task on recent virtual machines (Java 25 does, Java 11 does not): the task forgets the ambassador when
    * it ends, so that whoever keeps the thread does not keep the ambassador from being released.
    */
   private static final class ImmediateDelivery implements Runnable {
      private AmbassadorBase ambassador;
      private Connection connection;

      ImmediateDelivery(AmbassadorBase ambassador, Connection connection) {
         this.ambassador = ambassador;
         this.connection = connection;
      }

      @Override
      public void run() {
         try {
            ambassador.deliverImmediately(connection);
         } finally {
            ambassador = null;
            connection = null;
         }
      }
   }

   /** Releases the native ambassador; holds nothing of the Java object. */
   private static final class Release implements Runnable {
      private final long handle;

      Release(long handle) {
         this.handle = handle;
      }

      @Override
      public void run() {
         HANDLES.remove(handle);
         try {
            Native.ambassadorFree(handle);
         } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.DEBUG, "could not release an RTI ambassador", e);
         }
      }
   }

   AmbassadorBase(long handle) {
      this.handle = handle;
      HANDLES.add(handle);
      CLEANER.register(this, new Release(handle));
      closeConnectionsAtExit();
   }

   /**
    * When the virtual machine stops, the connections still open are ended in order, so that each RTI sees
    * its federates leave at once and resigns them with their Automatic Resign Directive (4.1.6). Without it a
    * connection would end with the process, without the end of its session, and an RTI of the Federate
    * Protocol would keep the session, and the federate joined, for a reconnection (12.13).
    *
    * <p>The shutdown hooks of the federate run at the same time as this one, and may still use their
    * ambassadors: to resign with an action of their own, to disconnect. So the connections are closed only
    * once a grace period has passed ({@link #EXIT_GRACE}), or as soon as none is open any more. They are then
    * closed all at the same time, in a bounded time and without waiting for a callback: one that invoked
    * {@code System.exit} never returns, and must not leave the federates of the other connections joined.
    */
   private static void closeConnectionsAtExit() {
      if (!HOOK.compareAndSet(false, true)) {
         return;
      }
      if ("false".equalsIgnoreCase(System.getProperty(EXIT_CLOSE, "true").trim())) {
         return;
      }
      Thread hook = new Thread(() -> {
         long deadline = System.nanoTime() + exitGraceMillis() * 1_000_000;
         while (anyConnected()) {
            if (System.nanoTime() - deadline >= 0) {
               break;
            }
            try {
               Thread.sleep(10);
            } catch (InterruptedException e) {
               Thread.currentThread().interrupt();
               break;
            }
         }
         if (!anyConnected()) {
            return;
         }
         try {
            Native.endConnections(EXIT_CLOSE_SECONDS);
         } catch (RuntimeException e) {
            // Nothing left to tell.
         }
      }, "microrti-exit");
      try {
         Runtime.getRuntime().addShutdownHook(hook);
      } catch (IllegalStateException | SecurityException e) {
         // The virtual machine is stopping already, or forbids hooks: the connections end with the process.
      }
   }

   private static long exitGraceMillis() {
      String value = System.getProperty(EXIT_GRACE);
      if (value == null) {
         return DEFAULT_EXIT_GRACE_MILLIS;
      }
      try {
         return Math.max(0, Math.min(Long.parseLong(value.trim()), Long.MAX_VALUE / 1_000_000 / 2));
      } catch (NumberFormatException e) {
         LOG.log(System.Logger.Level.WARNING, EXIT_GRACE + " is no number of milliseconds: " + value);
         return DEFAULT_EXIT_GRACE_MILLIS;
      }
   }

   /** True while an RTI ambassador of this library is connected. */
   private static boolean anyConnected() {
      for (long handle : HANDLES) {
         try {
            if (Native.state(handle) != 0) {
               return true;
            }
         } catch (RuntimeException e) {
            // Released meanwhile.
         }
      }
      return false;
   }

   // ---- State ----

   private int state() {
      try {
         return Native.state(handle);
      } catch (NativeException e) {
         return 0;
      } finally {
         Reference.reachabilityFence(this);
      }
   }

   /** True while connected to an RTI. Also notices a fault of the connection. An extension of the library. */
   public final boolean isConnected() {
      return state() != 0;
   }

   final void requireConnected() throws NotConnected {
      if (state() == 0) {
         throw new NotConnected("not connected to an RTI");
      }
   }

   final void requireJoined() throws NotConnected, FederateNotExecutionMember {
      int state = state();
      if (state == 0) {
         throw new NotConnected("not connected to an RTI");
      }
      if (state == 1) {
         throw new FederateNotExecutionMember("not joined to a federation execution");
      }
   }

   private boolean inCallback() {
      try {
         return Native.withinCallback(handle);
      } catch (NativeException e) {
         return false;
      } finally {
         Reference.reachabilityFence(this);
      }
   }

   // ---- Exceptions ----

   private static <E extends RTIexception> void raise(RTIexception exception, Class<E> type) throws E {
      if (type.isInstance(exception)) {
         throw type.cast(exception);
      }
   }

   /** The error for an exception the signature of a service does not allow. */
   static RTIinternalError unexpected(NativeException exception) {
      if (exception.name().equals("RTIinternalError")) {
         return new RTIinternalError(exception.details());
      }
      return new RTIinternalError(exception.getMessage());
   }

   /** The error for a message of the RTI that cannot be read. */
   static RTIinternalError malformed(WireException exception) {
      return new RTIinternalError("malformed message from the RTI: " + exception.getMessage(), exception);
   }

   // ---- The exchange of the generated services ----

   /**
    * Sends a {@code CallRequest} and returns the response message when it is the alternative
    * {@code responseField} of {@code CallResponse}.
    *
    * @throws NativeException the exception the RTI or the library raised
    * @throws WireException the response cannot be read, or belongs to another service
    */
   final ProtoReader exchange(ProtoWriter request, int responseField) throws WireException {
      ProtoReader response;
      try {
         response = new ProtoReader(Native.call(handle, request.toByteArray()));
      } finally {
         Reference.reachabilityFence(this);
      }
      ProtoReader found = null;
      for (int field; (field = response.next()) != 0; ) {
         if (field == 1) {
            ProtoReader exception = response.message();
            String name = "";
            String details = "";
            for (int part; (part = exception.next()) != 0; ) {
               if (part == 1) {
                  name = exception.string();
               } else if (part == 2) {
                  details = exception.string();
               } else {
                  exception.skip();
               }
            }
            throw new NativeException(name.isEmpty() ? "RTIinternalError" : name, details);
         } else if (field == responseField) {
            found = response.message();
         } else {
            response.skip();
         }
      }
      if (found == null) {
         throw new WireException("the RTI answered with the response of another service");
      }
      return found;
   }

   /**
    * What the RTI refuses during a save or a restore (10.26, 10.27), and without a membership, for a service
    * the library answers itself: whether a save or a restore is in progress is the RTI's to say. Asked with
    * Query Logical Time (8.18), whose exceptions are these and which changes nothing; its answer is not
    * read. The service itself, given a region the RTI does not know, would be a failure in the reports of the
    * Management Object Model.
    */
   final void requireNoSaveNorRestore(int request, int response)
      throws SaveInProgress, RestoreInProgress, FederateNotExecutionMember, NotConnected, RTIinternalError {
      requireJoined();
      try {
         ProtoWriter w = new ProtoWriter(8);
         w.end(w.begin(request));
         exchange(w, response);
      } catch (NativeException e) {
         RTIexception exception = Exceptions.create(e.name(), e.details());
         raise(exception, SaveInProgress.class);
         raise(exception, RestoreInProgress.class);
         raise(exception, FederateNotExecutionMember.class);
         raise(exception, NotConnected.class);
         throw unexpected(e);
      } catch (WireException e) {
         throw malformed(e);
      }
   }

   // ---- Logical times ----

   private static final Integer64TimeFactory INTEGER64_TIMES = new Integer64TimeFactory();

   private static final Float64TimeFactory FLOAT64_TIMES = new Float64TimeFactory();

   /** The most service entries a lookup passes over because they cannot be loaded. */
   private static final int MOST_BROKEN_ENTRIES = 64;

   /** A logical time factory looked up by name: the factory, or null with the first failure met, if any. */
   private static final class Lookup {
      final LogicalTimeFactory<?, ?> factory;
      final Throwable failure;

      Lookup(LogicalTimeFactory<?, ?> factory, Throwable failure) {
         this.factory = factory;
         this.failure = failure;
      }
   }

   /**
    * The factory for the logical time implementation of a federation execution. The two standard
    * implementations are those of this library, not looked up as a service: another library on the class
    * path may register a factory under the same name, and its times would neither be those the native
    * library encodes nor be refused by it. The empty name, which the Federate Protocol does not allow in the
    * result of Join (12.13.3.3 b of IEEE Std 1516.1-2025), is the default of 4.5.1 d, {@code HLAfloat64Time},
    * as {@link LogicalTimeFactoryFactory} reads it. Any other implementation is the federate's own (4.1.5):
    * its factory is the {@link ServiceLoader} service of the context class loader of the calling thread whose
    * name it is, as {@link LogicalTimeFactoryFactory} finds it, except that an entry that cannot be loaded or
    * named is passed over instead of ending the lookup. Its times travel as the bytes it encodes.
    */
   @SuppressWarnings("rawtypes")
   private static Lookup lookUp(String name) {
      switch (name) {
         case HLAinteger64TimeFactory.NAME:
            return new Lookup(INTEGER64_TIMES, null);
         case "":
         case HLAfloat64TimeFactory.NAME:
            return new Lookup(FLOAT64_TIMES, null);
         default:
            break;
      }
      Throwable failure = null;
      try {
         Iterator<LogicalTimeFactory> providers = ServiceLoader.load(LogicalTimeFactory.class).iterator();
         for (int broken = 0; broken < MOST_BROKEN_ENTRIES; ) {
            try {
               if (!providers.hasNext()) {
                  break;
               }
               LogicalTimeFactory<?, ?> factory = providers.next();
               if (name.equals(factory.getName())) {
                  return new Lookup(factory, null);
               }
            } catch (VirtualMachineError e) {
               throw e;
            } catch (Throwable e) {
               // An entry whose class is missing or cannot be linked, a provider that fails: the next one.
               LOG.log(System.Logger.Level.WARNING, "a logical time factory of the class path is passed over", e);
               if (failure == null) {
                  failure = e;
               }
               broken++;
            }
         }
      } catch (VirtualMachineError e) {
         throw e;
      } catch (Throwable e) {
         if (failure == null) {
            failure = e;
         }
      }
      return new Lookup(null, failure);
   }

   /**
    * What is sent for a time or an interval the library cannot send: no bytes, which are no logical time of
    * any representation. The RTI refuses it with {@link InvalidLogicalTime} or {@link InvalidLookahead}, or
    * with an exception listed after these in the signature of the service when one applies, such as the
    * state of the federate (1.6 of IEEE Std 1516.1-2025: the exception listed last has precedence). Only
    * the RTI knows that state, so the library does not refuse such a time itself.
    */
   private static final byte[] NOT_A_TIME = new byte[0];

   /**
    * The encoded form of a timestamp. One that is missing, of another time implementation than the
    * federation's, or that cannot be encoded is sent as {@link #NOT_A_TIME}: the time of another
    * implementation may have the length of a time of this one, and its bytes would be read as one. With an
    * implementation of the federate's own, whose classes the library does not know, that is a value of
    * {@code HLAinteger64Time} or {@code HLAfloat64Time}; any other is the federate's to encode.
    */
   final byte[] timeBytes(LogicalTime<?, ?> time) {
      if (time == null) {
         return NOT_A_TIME;
      }
      LogicalTimeFactory<?, ?> factory = timeFactory;
      boolean standard = time instanceof HLAinteger64Time || time instanceof HLAfloat64Time;
      if ((factory == INTEGER64_TIMES && !(time instanceof HLAinteger64Time))
         || (factory == FLOAT64_TIMES && !(time instanceof HLAfloat64Time))
         || (factory != null && factory != INTEGER64_TIMES && factory != FLOAT64_TIMES && standard)) {
         return NOT_A_TIME;
      }
      try {
         byte[] encoded = new byte[time.encodedLength()];
         time.encode(encoded, 0);
         return encoded;
      } catch (RTIexception | RuntimeException e) {
         return NOT_A_TIME;
      }
   }

   /** The encoded form of a lookahead, or {@link #NOT_A_TIME} for one the library cannot send. */
   final byte[] intervalBytes(LogicalTimeInterval<?> interval) {
      if (interval == null) {
         return NOT_A_TIME;
      }
      LogicalTimeFactory<?, ?> factory = timeFactory;
      boolean standard = interval instanceof HLAinteger64Interval || interval instanceof HLAfloat64Interval;
      if ((factory == INTEGER64_TIMES && !(interval instanceof HLAinteger64Interval))
         || (factory == FLOAT64_TIMES && !(interval instanceof HLAfloat64Interval))
         || (factory != null && factory != INTEGER64_TIMES && factory != FLOAT64_TIMES && standard)) {
         return NOT_A_TIME;
      }
      try {
         byte[] encoded = new byte[interval.encodedLength()];
         interval.encode(encoded, 0);
         return encoded;
      } catch (RTIexception | RuntimeException e) {
         return NOT_A_TIME;
      }
   }

   /** The logical time with this encoded form, in the time implementation of the federation execution. */
   final LogicalTime<?, ?> time(byte[] encoded) throws WireException {
      return decodeTime(timeFactory, encoded);
   }

   /** The logical time with this encoded form, in the time implementation of the callback in progress. */
   final LogicalTime<?, ?> callbackTime(byte[] encoded) throws WireException {
      return decodeTime(callbackTimeFactory, encoded);
   }

   private static LogicalTime<?, ?> decodeTime(LogicalTimeFactory<?, ?> factory, byte[] encoded)
      throws WireException {
      if (factory == null) {
         throw new WireException("a logical time without a joined federation execution");
      }
      try {
         return factory.decodeTime(encoded, 0);
      } catch (CouldNotDecode | RuntimeException e) {
         throw new WireException("a logical time that " + factory.getName() + " cannot decode: " + e);
      }
   }

   /**
    * The factory of the logical time implementation the native library names with a callback, or null
    * without one: the one a Join of this ambassador found for that name, or found now (a callback delivered
    * while the Java side of its Join has not found it yet).
    */
   private LogicalTimeFactory<?, ?> factoryOfCallback(String name) {
      if (name == null) {
         return null;
      }
      LogicalTimeFactory<?, ?> factory = factories.get(name);
      if (factory == null) {
         factory = lookUp(name).factory;
         if (factory != null) {
            factories.putIfAbsent(name, factory);
         }
      }
      return factory;
   }

   /** The interval with this encoded form, in the time implementation of the federation execution. */
   final LogicalTimeInterval<?> interval(byte[] encoded) throws WireException {
      LogicalTimeFactory<?, ?> factory = timeFactory;
      if (factory == null) {
         throw new WireException("a logical time interval without a joined federation execution");
      }
      try {
         return factory.decodeInterval(encoded, 0);
      } catch (CouldNotDecode | RuntimeException e) {
         throw new WireException("an interval that " + factory.getName() + " cannot decode: " + e);
      }
   }

   // ---- Connect and Disconnect (4.2, 4.3) ----

   public final ConfigurationResult connect(FederateAmbassador federateAmbassador, CallbackModel callbackModel)
      throws Unauthorized, ConnectionFailed, UnsupportedCallbackModel, AlreadyConnected,
      CallNotAllowedFromWithinCallback, RTIinternalError {
      try {
         return connect(federateAmbassador, callbackModel, null, null, false);
      } catch (InvalidCredentials e) {
         throw new RTIinternalError("InvalidCredentials: " + e.getMessage());
      }
   }

   public final ConfigurationResult connect(FederateAmbassador federateAmbassador, CallbackModel callbackModel,
      RtiConfiguration configuration)
      throws Unauthorized, ConnectionFailed, UnsupportedCallbackModel, AlreadyConnected,
      CallNotAllowedFromWithinCallback, RTIinternalError {
      Objects.requireNonNull(configuration, "configuration");
      try {
         return connect(federateAmbassador, callbackModel, configuration, null, false);
      } catch (InvalidCredentials e) {
         throw new RTIinternalError("InvalidCredentials: " + e.getMessage());
      }
   }

   public final ConfigurationResult connect(FederateAmbassador federateAmbassador, CallbackModel callbackModel,
      Credentials credentials)
      throws Unauthorized, InvalidCredentials, ConnectionFailed, UnsupportedCallbackModel, AlreadyConnected,
      CallNotAllowedFromWithinCallback, RTIinternalError {
      Objects.requireNonNull(credentials, "credentials");
      return connect(federateAmbassador, callbackModel, null, credentials, true);
   }

   public final ConfigurationResult connect(FederateAmbassador federateAmbassador, CallbackModel callbackModel,
      RtiConfiguration configuration, Credentials credentials)
      throws Unauthorized, InvalidCredentials, ConnectionFailed, UnsupportedCallbackModel, AlreadyConnected,
      CallNotAllowedFromWithinCallback, RTIinternalError {
      Objects.requireNonNull(configuration, "configuration");
      Objects.requireNonNull(credentials, "credentials");
      return connect(federateAmbassador, callbackModel, configuration, credentials, true);
   }

   private ConfigurationResult connect(FederateAmbassador federateAmbassador, CallbackModel callbackModel,
      RtiConfiguration configuration, Credentials credentials, boolean withCredentials)
      throws Unauthorized, InvalidCredentials, ConnectionFailed, UnsupportedCallbackModel, AlreadyConnected,
      CallNotAllowedFromWithinCallback, RTIinternalError {
      if (inCallback()) {
         throw new CallNotAllowedFromWithinCallback("Connect cannot be invoked from within a callback");
      }
      Objects.requireNonNull(federateAmbassador, "federateAmbassador");
      if (callbackModel == null) {
         // 4.2.5: Already Connected is listed after Unsupported Callback Model, and has precedence (1.6).
         if (isConnected()) {
            throw new AlreadyConnected("this RTI ambassador is already connected");
         }
         throw new UnsupportedCallbackModel("the callback model is null");
      }
      byte[] configurationBytes = null;
      if (configuration != null) {
         ProtoWriter w = new ProtoWriter(64);
         w.string(1, text(configuration.configurationName()));
         w.string(2, text(configuration.rtiAddress()));
         w.string(3, text(configuration.additionalSettings()));
         configurationBytes = w.toByteArray();
      }
      byte[] credentialsBytes = null;
      if (withCredentials) {
         ProtoWriter w = new ProtoWriter(64);
         w.string(1, text(credentials.getType()));
         byte[] data = credentials.getData();
         w.bytes(2, data == null ? new byte[0] : data);
         credentialsBytes = w.toByteArray();
      }
      FederateGate gate = FederateGate.stepOut();
      if (!takeTurn()) {
         FederateGate.stepIn(gate);
         // As in the native library: a connected ambassador refuses, whoever waits for whom (4.2.5).
         if (hasConnection()) {
            throw new AlreadyConnected("this RTI ambassador is already connected");
         }
         throw new RTIinternalError(
            "the callback in progress of this RTI ambassador waits for the one that invokes Connect");
      }
      try {
         Connection connection = new Connection(CONNECTIONS.incrementAndGet(), federateAmbassador,
            callbackModel == CallbackModel.HLA_IMMEDIATE);
         // Known before the native library can deliver its first callback.
         connections.put(connection.id, connection);
         byte[] result;
         try {
            result = Native.connect(handle, this, connection.id, configurationBytes, credentialsBytes);
         } catch (NativeException e) {
            connections.remove(connection.id);
            RTIexception exception = Exceptions.create(e.name(), e.details());
            raise(exception, Unauthorized.class);
            raise(exception, InvalidCredentials.class);
            raise(exception, ConnectionFailed.class);
            raise(exception, UnsupportedCallbackModel.class);
            raise(exception, AlreadyConnected.class);
            raise(exception, CallNotAllowedFromWithinCallback.class);
            throw unexpected(e);
         } finally {
            Reference.reachabilityFence(this);
         }
         // A connection that was lost and whose Connection Lost was never delivered ends here.
         Connection previous = current.getAndSet(connection);
         if (previous != null) {
            end(previous);
         }
         if (connection.immediate) {
            Thread thread = new Thread(new ImmediateDelivery(this, connection), "microrti-callbacks-" + connection.id);
            thread.setDaemon(true);
            connection.thread = thread;
            thread.start();
         }
         try {
            ProtoReader r = new ProtoReader(result);
            boolean configurationUsed = false;
            boolean addressUsed = false;
            int code = 0;
            String message = "";
            for (int field; (field = r.next()) != 0; ) {
               switch (field) {
                  case 1:
                     configurationUsed = r.bool();
                     break;
                  case 2:
                     addressUsed = r.bool();
                     break;
                  case 3:
                     code = r.int32();
                     break;
                  case 4:
                     message = r.string();
                     break;
                  default:
                     r.skip();
               }
            }
            return new ConfigurationResult(configurationUsed, addressUsed, Enums.additionalSettingsResultCode(code),
               message);
         } catch (WireException e) {
            throw malformed(e);
         }
      } finally {
         leaveTurn(true);
         FederateGate.stepIn(gate);
      }
   }

   private static String text(String value) {
      return value == null ? "" : value;
   }

   public final void disconnect() throws FederateIsExecutionMember, CallNotAllowedFromWithinCallback, RTIinternalError {
      if (inCallback()) {
         throw new CallNotAllowedFromWithinCallback("Disconnect cannot be invoked from within a callback");
      }
      FederateGate gate = FederateGate.stepOut();
      boolean turn = takeTurn();
      try {
         Connection connection = current.get();
         pause(connection, true);
         boolean over;
         try {
            over = Native.disconnect(handle, turn);
         } catch (NativeException e) {
            pause(connection, false);
            RTIexception exception = Exceptions.create(e.name(), e.details());
            raise(exception, FederateIsExecutionMember.class);
            raise(exception, CallNotAllowedFromWithinCallback.class);
            throw unexpected(e);
         } finally {
            Reference.reachabilityFence(this);
         }
         if (connection != null) {
            end(connection);
            if (turn && over) {
               awaitThread(connection);
            }
         }
      } finally {
         leaveTurn(turn);
         FederateGate.stepIn(gate);
      }
   }

   /**
    * Waits for the end of a Connect, a Disconnect or a Close of another thread, which one of them at a time does
    * outside the callbacks. The native library keeps the turn: it knows what that thread waits for.
    *
    * @return false, without the turn, when that thread waits for a callback that waits for the calling one,
    *         directly or through others
    */
   private boolean takeTurn() {
      // Nobody waits for a thread that delivers no callback and has no turn yet: no circle to look for. One that
      // delivers a callback keeps its carrier anyway, and waits where the circle is seen.
      if (!Native.delivering()) {
         outside.lock();
      }
      boolean taken = false;
      try {
         taken = Native.takeTurn(handle);
         return taken;
      } finally {
         if (!taken) {
            leaveOutside();
         }
         Reference.reachabilityFence(this);
      }
   }

   private void leaveTurn(boolean taken) {
      if (taken) {
         try {
            Native.leaveTurn(handle);
         } finally {
            leaveOutside();
            Reference.reachabilityFence(this);
         }
      }
   }

   private void leaveOutside() {
      if (outside.isHeldByCurrentThread()) {
         outside.unlock();
      }
   }

   private boolean hasConnection() {
      try {
         return Native.hasConnection(handle);
      } finally {
         Reference.reachabilityFence(this);
      }
   }

   /**
    * Ends the connection without the Disconnect service, whatever the state of the federate. An extension
    * of the library, not a service of the standard.
    *
    * <p>The RTI sees the connection end as it would see it lost: a federate still joined is resigned by
    * the RTI with its Automatic Resign Directive (4.1.6, 4.12). The federate ambassador does not receive
    * Connection Lost. Never fails, and does nothing when not connected. Unlike Disconnect it may be invoked
    * from within a callback: no other callback is delivered then. Invoked while a Connect or a Disconnect of
    * another thread is in progress, it ends the connection once that one has returned; an evoke without a
    * connection holds back neither. The ambassador may connect again.
    *
    * <p>Invoked while another thread is inside a callback of this ambassador, it returns once that callback has
    * returned, as Disconnect does. Only a callback of another ambassador that this callback waits for, directly
    * or through others (two callbacks that close the ambassador of each other), does not wait: the connection
    * is ended all the same and no other callback is delivered, but the one in progress still runs.
    */
   @Override
   public final void close() {
      if (inCallback()) {
         Connection connection = deliveringConnection;
         closeNative(false);
         if (connection != null) {
            end(connection);
         }
         return;
      }
      FederateGate gate = FederateGate.stepOut();
      boolean turn = takeTurn();
      try {
         Connection connection = current.get();
         pause(connection, true);
         boolean over = closeNative(turn);
         if (connection != null) {
            end(connection);
            if (turn && over) {
               awaitThread(connection);
            }
         }
      } finally {
         leaveTurn(turn);
         FederateGate.stepIn(gate);
      }
   }

   /** Returns whether no callback of the connection is in progress any more. */
   private boolean closeNative(boolean turn) {
      try {
         return Native.close(handle, turn);
      } catch (NativeException e) {
         LOG.log(System.Logger.Level.DEBUG, "could not close an RTI ambassador", e);
         return false;
      } finally {
         Reference.reachabilityFence(this);
      }
   }

   private static void pause(Connection connection, boolean paused) {
      if (connection != null) {
         synchronized (connection) {
            connection.paused = paused;
            connection.notifyAll();
         }
      }
   }

   private void end(Connection connection) {
      synchronized (connection) {
         connection.ended = true;
         connection.notifyAll();
      }
      connections.remove(connection.id, connection);
      current.compareAndSet(connection, null);
   }

   /** Waits for the thread of the HLA_IMMEDIATE model to end; it does as soon as it leaves the library. */
   private static void awaitThread(Connection connection) {
      Thread thread = connection.thread;
      if (thread == null || thread == Thread.currentThread()) {
         return;
      }
      try {
         thread.join(5000);
      } catch (InterruptedException e) {
         Thread.currentThread().interrupt();
      }
   }

   // ---- Join and Resign (4.11, 4.12) ----

   public final FederateHandle joinFederationExecution(String federateType, String federationName)
      throws CouldNotCreateLogicalTimeFactory, FederationExecutionDoesNotExist, SaveInProgress, RestoreInProgress,
      FederateAlreadyExecutionMember, Unauthorized, NotConnected, CallNotAllowedFromWithinCallback,
      RTIinternalError {
      try {
         return join(null, federateType, federationName, null);
      } catch (FederateNameAlreadyInUse | InconsistentFOM | InvalidFOM | ErrorReadingFOM | CouldNotOpenFOM e) {
         throw new RTIinternalError(e.name() + ": " + e.getMessage());
      }
   }

   public final FederateHandle joinFederationExecution(String federateType, String federationName,
      String[] additionalFomModules)
      throws CouldNotCreateLogicalTimeFactory, FederationExecutionDoesNotExist, InconsistentFOM, InvalidFOM,
      ErrorReadingFOM, CouldNotOpenFOM, SaveInProgress, RestoreInProgress, FederateAlreadyExecutionMember,
      Unauthorized, NotConnected, CallNotAllowedFromWithinCallback, RTIinternalError {
      Objects.requireNonNull(additionalFomModules, "additionalFomModules");
      try {
         return join(null, federateType, federationName, additionalFomModules);
      } catch (FederateNameAlreadyInUse e) {
         throw new RTIinternalError(e.name() + ": " + e.getMessage());
      }
   }

   public final FederateHandle joinFederationExecution(String federateName, String federateType,
      String federationName)
      throws CouldNotCreateLogicalTimeFactory, FederateNameAlreadyInUse, FederationExecutionDoesNotExist,
      SaveInProgress, RestoreInProgress, FederateAlreadyExecutionMember, Unauthorized, NotConnected,
      CallNotAllowedFromWithinCallback, RTIinternalError {
      Objects.requireNonNull(federateName, "federateName");
      try {
         return join(federateName, federateType, federationName, null);
      } catch (InconsistentFOM | InvalidFOM | ErrorReadingFOM | CouldNotOpenFOM e) {
         throw new RTIinternalError(e.name() + ": " + e.getMessage());
      }
   }

   public final FederateHandle joinFederationExecution(String federateName, String federateType,
      String federationName, String[] additionalFomModules)
      throws CouldNotCreateLogicalTimeFactory, FederateNameAlreadyInUse, FederationExecutionDoesNotExist,
      InconsistentFOM, InvalidFOM, ErrorReadingFOM, CouldNotOpenFOM, SaveInProgress, RestoreInProgress,
      FederateAlreadyExecutionMember, Unauthorized, NotConnected, CallNotAllowedFromWithinCallback,
      RTIinternalError {
      Objects.requireNonNull(federateName, "federateName");
      Objects.requireNonNull(additionalFomModules, "additionalFomModules");
      return join(federateName, federateType, federationName, additionalFomModules);
   }

   private FederateHandle join(String federateName, String federateType, String federationName, String[] modules)
      throws CouldNotCreateLogicalTimeFactory, FederateNameAlreadyInUse, FederationExecutionDoesNotExist,
      InconsistentFOM, InvalidFOM, ErrorReadingFOM, CouldNotOpenFOM, SaveInProgress, RestoreInProgress,
      FederateAlreadyExecutionMember, Unauthorized, NotConnected, CallNotAllowedFromWithinCallback,
      RTIinternalError {
      // Refused before a module file is read (12.8); without a connection nothing is read either.
      if (inCallback()) {
         throw new CallNotAllowedFromWithinCallback(
            "Join Federation Execution cannot be invoked from within a callback");
      }
      Objects.requireNonNull(federateType, "federateType");
      Objects.requireNonNull(federationName, "federationName");
      byte[] moduleBytes = null;
      if (modules != null) {
         requireConnected();
         ProtoWriter w = new ProtoWriter(1024);
         for (FomModules.Module module : FomModules.foms(modules)) {
            FomModules.put(w, 1, module);
         }
         moduleBytes = w.toByteArray();
      }
      byte[] federate = null;
      String timeName = "";
      byte[] result;
      try {
         result = Native.join(handle, federateName, federateType, federationName, moduleBytes);
      } catch (NativeException e) {
         RTIexception exception = Exceptions.create(e.name(), e.details());
         raise(exception, CouldNotCreateLogicalTimeFactory.class);
         raise(exception, FederateNameAlreadyInUse.class);
         raise(exception, FederationExecutionDoesNotExist.class);
         raise(exception, InconsistentFOM.class);
         raise(exception, InvalidFOM.class);
         raise(exception, ErrorReadingFOM.class);
         raise(exception, CouldNotOpenFOM.class);
         raise(exception, SaveInProgress.class);
         raise(exception, RestoreInProgress.class);
         raise(exception, FederateAlreadyExecutionMember.class);
         raise(exception, Unauthorized.class);
         raise(exception, NotConnected.class);
         raise(exception, CallNotAllowedFromWithinCallback.class);
         throw unexpected(e);
      } finally {
         Reference.reachabilityFence(this);
      }
      try {
         ProtoReader r = new ProtoReader(result);
         for (int field; (field = r.next()) != 0; ) {
            if (field == 1) {
               federate = Codec.data(r.message());
            } else if (field == 2) {
               timeName = r.string();
            } else {
               r.skip();
            }
         }
         if (federate == null) {
            throw new WireException("a join result without a federate handle");
         }
      } catch (WireException e) {
         throw malformed(e);
      }
      // The native library joins a federation execution of any logical time implementation (4.1.5), and
      // names with each callback the implementation its times are in: a callback delivered before this
      // assignment finds the factory by that name itself.
      Lookup lookup = lookUp(timeName);
      LogicalTimeFactory<?, ?> factory = lookup.factory;
      if (factory == null) {
         // The RTI considers the federate joined, but this ambassador cannot serve it: undo the join.
         try {
            Native.resign(handle, Enums.resignAction(ResignAction.NO_ACTION));
         } catch (NativeException e) {
            LOG.log(System.Logger.Level.WARNING, "could not resign after a join that cannot be used", e);
         } finally {
            Reference.reachabilityFence(this);
         }
         throw new CouldNotCreateLogicalTimeFactory("the federation execution uses the logical time implementation "
            + timeName + ", for which neither this library nor the class path has a LogicalTimeFactory",
            lookup.failure);
      }
      factories.put(timeName, factory);
      timeFactory = factory;
      return new Handles.Federate(federate);
   }

   public final void resignFederationExecution(ResignAction resignAction)
      throws InvalidResignAction, OwnershipAcquisitionPending, FederateOwnsAttributes, FederateNotExecutionMember,
      NotConnected, CallNotAllowedFromWithinCallback, RTIinternalError {
      if (inCallback()) {
         throw new CallNotAllowedFromWithinCallback(
            "Resign Federation Execution cannot be invoked from within a callback");
      }
      if (resignAction == null) {
         // 4.12.5: Invalid Resign Action is listed first; the state of the federate (Federate Not Execution
         // Member, Not Connected) has precedence (1.6). Whether the federate owns attributes or has an
         // acquisition pending (b, c) depends on the action, which is missing: the standard does not say,
         // and the action is what is invalid.
         requireJoined();
         throw new InvalidResignAction("the resign action is null");
      }
      try {
         Native.resign(handle, Enums.resignAction(resignAction));
      } catch (NativeException e) {
         RTIexception exception = Exceptions.create(e.name(), e.details());
         raise(exception, InvalidResignAction.class);
         raise(exception, OwnershipAcquisitionPending.class);
         raise(exception, FederateOwnsAttributes.class);
         raise(exception, FederateNotExecutionMember.class);
         raise(exception, NotConnected.class);
         raise(exception, CallNotAllowedFromWithinCallback.class);
         throw unexpected(e);
      } finally {
         Reference.reachabilityFence(this);
      }
   }

   // ---- Callback delivery (10.57 to 10.60) ----

   public final boolean evokeCallback(double approximateMinimumTimeInSeconds)
      throws CallNotAllowedFromWithinCallback, RTIinternalError {
      return evoke(approximateMinimumTimeInSeconds, 0.0, false);
   }

   public final boolean evokeMultipleCallbacks(double approximateMinimumTimeInSeconds,
      double approximateMaximumTimeInSeconds)
      throws CallNotAllowedFromWithinCallback, RTIinternalError {
      return evoke(approximateMinimumTimeInSeconds, approximateMaximumTimeInSeconds, true);
   }

   private boolean evoke(double minimum, double maximum, boolean multiple)
      throws CallNotAllowedFromWithinCallback, RTIinternalError {
      if (inCallback()) {
         throw new CallNotAllowedFromWithinCallback("Evoke Callback cannot be invoked from within a callback");
      }
      Connection connection = current.get();
      if (connection != null && connection.immediate) {
         // Without effect in the HLA_IMMEDIATE model: the thread of the connection delivers.
         return false;
      }
      FederateGate gate = FederateGate.stepOut();
      try {
         return multiple
            ? Native.evokeMultipleCallbacks(handle, minimum, maximum)
            : Native.evokeCallback(handle, minimum);
      } catch (NativeException e) {
         RTIexception exception = Exceptions.create(e.name(), e.details());
         raise(exception, CallNotAllowedFromWithinCallback.class);
         throw unexpected(e);
      } finally {
         // The federate ambassador receives its callbacks through this object, held weakly by the native
         // library: it must outlive the evoke even when the evoke is its last use.
         Reference.reachabilityFence(this);
         FederateGate.stepIn(gate);
      }
   }

   public final void enableCallbacks() throws SaveInProgress, RestoreInProgress, RTIinternalError {
      try {
         Native.enableCallbacks(handle);
      } catch (NativeException e) {
         RTIexception exception = Exceptions.create(e.name(), e.details());
         raise(exception, SaveInProgress.class);
         raise(exception, RestoreInProgress.class);
         throw unexpected(e);
      } finally {
         Reference.reachabilityFence(this);
      }
   }

   public final void disableCallbacks() throws SaveInProgress, RestoreInProgress, RTIinternalError {
      // Waits for the callback in progress on another thread; within a callback of its own there is none.
      FederateGate gate = inCallback() ? null : FederateGate.stepOut();
      try {
         Native.disableCallbacks(handle);
      } catch (NativeException e) {
         RTIexception exception = Exceptions.create(e.name(), e.details());
         raise(exception, SaveInProgress.class);
         raise(exception, RestoreInProgress.class);
         throw unexpected(e);
      } finally {
         Reference.reachabilityFence(this);
         FederateGate.stepIn(gate);
      }
   }

   /**
    * The body of the thread of a connection in the HLA_IMMEDIATE model. Whatever stops it but the end of its
    * connection, an exception of the native library or an error of the virtual machine, ends the connection
    * as well: nothing else would deliver its callbacks, and a federate that hears nothing is worse off than
    * one that its RTI resigns with its Automatic Resign Directive and that meets Not Connected at its next
    * service.
    */
   private void deliverImmediately(Connection connection) {
      boolean over = false;
      try {
         while (true) {
            synchronized (connection) {
               while (connection.paused && !connection.ended) {
                  try {
                     connection.wait();
                  } catch (InterruptedException e) {
                     // Only the end of the connection stops this thread.
                  }
               }
               if (connection.ended) {
                  over = true;
                  return;
               }
            }
            Native.evokeMultipleCallbacks(handle, SLICE, SLICE);
         }
      } catch (RuntimeException | Error e) {
         LOG.log(System.Logger.Level.WARNING, "the callback thread of an RTI ambassador stops; its connection is closed",
            e);
         throw e;
      } finally {
         if (!over) {
            stopped(connection);
         }
         Reference.reachabilityFence(this);
      }
   }

   /** Ends a connection whose thread stopped; closes it in the native library unless it has ended already. */
   private void stopped(Connection connection) {
      // Who ends the connection from here on has the turn, which this thread is about to wait for: it does not
      // wait for this thread.
      connection.thread = null;
      if (hasEnded(connection)) {
         return;
      }
      boolean turn = takeTurn();
      try {
         if (!hasEnded(connection)) {
            // Neither Close, Disconnect nor Connection Lost ended it meanwhile: it is the native connection.
            closeNative(turn);
            end(connection);
         }
      } finally {
         leaveTurn(turn);
      }
   }

   private static boolean hasEnded(Connection connection) {
      synchronized (connection) {
         return connection.ended;
      }
   }

   /**
    * Called by the native library, inside Evoke Callback or Evoke Multiple Callbacks, with one callback
    * request of the connection {@code connectionId} and the name of the logical time implementation its times
    * are in (null before the first Join of the connection).
    *
    * @return null when the federate ambassador returned, else the description of its failure, which the
    *         RTI is told as {@code FederateInternalError}. Nothing is ever thrown into the native library.
    */
   final String deliver(long connectionId, byte[] request, String timeName) {
      Connection connection = connections.get(connectionId);
      if (connection == null) {
         return "the connection of this callback has ended";
      }
      boolean lost = false;
      deliveringConnection = connection;
      try {
         callbackTimeFactory = factoryOfCallback(timeName);
         ProtoReader reader = new ProtoReader(request);
         int field = reader.next();
         if (field == 0) {
            return "callback request without an alternative";
         }
         lost = field == CallbackDispatcher.CONNECTION_LOST;
         connection.gate.enter();
         try {
            CallbackDispatcher.dispatch(this, connection.federate, field, reader.message());
         } finally {
            connection.gate.exit();
         }
         return null;
      } catch (FederateInternalError e) {
         LOG.log(System.Logger.Level.WARNING, "a callback failed", e);
         return text(e.getMessage());
      } catch (Throwable e) {
         LOG.log(System.Logger.Level.WARNING, "a callback failed", e);
         return e.toString();
      } finally {
         deliveringConnection = null;
         callbackTimeFactory = null;
         if (lost) {
            // The connection is over, whether the RTI or the library reported it (4.4).
            end(connection);
         }
      }
   }

   // ---- The factories and the other API-specific services ----

   public final AttributeHandleFactory getAttributeHandleFactory() throws FederateNotExecutionMember, NotConnected {
      requireJoined();
      return attributeHandles;
   }

   public final AttributeHandleSetFactory getAttributeHandleSetFactory()
      throws FederateNotExecutionMember, NotConnected {
      requireJoined();
      return Containers.ATTRIBUTE_SETS;
   }

   public final AttributeHandleValueMapFactory getAttributeHandleValueMapFactory()
      throws FederateNotExecutionMember, NotConnected {
      requireJoined();
      return Containers.ATTRIBUTE_VALUES;
   }

   public final AttributeSetRegionSetPairListFactory getAttributeSetRegionSetPairListFactory()
      throws FederateNotExecutionMember, NotConnected {
      requireJoined();
      return Containers.REGION_PAIRS;
   }

   public final DimensionHandleFactory getDimensionHandleFactory() throws FederateNotExecutionMember, NotConnected {
      requireJoined();
      return dimensionHandles;
   }

   public final DimensionHandleSetFactory getDimensionHandleSetFactory()
      throws FederateNotExecutionMember, NotConnected {
      requireJoined();
      return Containers.DIMENSION_SETS;
   }

   public final FederateHandleFactory getFederateHandleFactory() throws FederateNotExecutionMember, NotConnected {
      requireJoined();
      return federateHandles;
   }

   public final FederateHandleSetFactory getFederateHandleSetFactory()
      throws FederateNotExecutionMember, NotConnected {
      requireJoined();
      return Containers.FEDERATE_SETS;
   }

   public final InteractionClassHandleFactory getInteractionClassHandleFactory()
      throws FederateNotExecutionMember, NotConnected {
      requireJoined();
      return interactionClassHandles;
   }

   public final InteractionClassHandleSetFactory getInteractionClassHandleSetFactory()
      throws FederateNotExecutionMember, NotConnected {
      requireJoined();
      return Containers.INTERACTION_CLASS_SETS;
   }

   public final ObjectClassHandleFactory getObjectClassHandleFactory()
      throws FederateNotExecutionMember, NotConnected {
      requireJoined();
      return objectClassHandles;
   }

   public final ObjectInstanceHandleFactory getObjectInstanceHandleFactory()
      throws FederateNotExecutionMember, NotConnected {
      requireJoined();
      return objectInstanceHandles;
   }

   public final ParameterHandleFactory getParameterHandleFactory() throws FederateNotExecutionMember, NotConnected {
      requireJoined();
      return parameterHandles;
   }

   public final ParameterHandleValueMapFactory getParameterHandleValueMapFactory()
      throws FederateNotExecutionMember, NotConnected {
      requireJoined();
      return Containers.PARAMETER_VALUES;
   }

   public final RegionHandleSetFactory getRegionHandleSetFactory() throws FederateNotExecutionMember, NotConnected {
      requireJoined();
      return Containers.REGION_SETS;
   }

   public final TransportationTypeHandleFactory getTransportationTypeHandleFactory()
      throws FederateNotExecutionMember, NotConnected {
      requireJoined();
      return transportationTypeHandles;
   }

   public final RegionHandleFactory getRegionHandleFactory() throws FederateNotExecutionMember, NotConnected {
      requireJoined();
      return regionHandles;
   }

   public final MessageRetractionHandleFactory getMessageRetractionHandleFactory()
      throws FederateNotExecutionMember, NotConnected {
      requireJoined();
      return messageRetractionHandles;
   }

   /** The version of the standard this API implements. */
   public final String getHLAversion() {
      return Native.hlaVersion();
   }

   /** The logical time implementation of the federation execution the federate is joined to. */
   public final LogicalTimeFactory<?, ?> getTimeFactory() throws FederateNotExecutionMember, NotConnected {
      requireJoined();
      LogicalTimeFactory<?, ?> factory = timeFactory;
      if (factory == null) {
         throw new FederateNotExecutionMember("not joined to a federation execution");
      }
      return factory;
   }

   /** Get Transportation Type Handle (10.21), implemented by the generated subclass. */
   public abstract TransportationTypeHandle getTransportationTypeHandle(String transportationTypeName)
      throws InvalidTransportationName, FederateNotExecutionMember, NotConnected, RTIinternalError;

   /** The handle of one of the two transportation types every RTI has (12.11.6.19). */
   final TransportationTypeHandle standardTransportationType(String name) throws RTIinternalError {
      try {
         return getTransportationTypeHandle(name);
      } catch (InvalidTransportationName | FederateNotExecutionMember | NotConnected e) {
         throw new RTIinternalError(e.name() + ": " + e.getMessage());
      }
   }
}
