package org.microrti.testing;

import hla.rti1516_2025.FederateAmbassador;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

/**
 * A federate ambassador that keeps every callback, in the order of delivery: the name of the method, its
 * arguments and the thread that delivered it. A hook can act inside each callback.
 */
public final class Recorder implements InvocationHandler {
   /** One callback as it was delivered. */
   public static final class Event {
      public final String name;
      public final Object[] arguments;
      public final Thread thread;

      Event(String name, Object[] arguments, Thread thread) {
         this.name = name;
         this.arguments = arguments;
         this.thread = thread;
      }

      /** The argument at a position, as the type the caller expects. */
      @SuppressWarnings("unchecked")
      public <T> T argument(int index) {
         return (T) arguments[index];
      }

      @Override
      public String toString() {
         return name + java.util.Arrays.deepToString(arguments);
      }
   }

   /** What a test does inside a callback. */
   public interface Hook {
      void on(Event event) throws Exception;
   }

   private final List<Event> events = new ArrayList<>();
   private volatile Hook hook;

   /** The federate ambassador to give to Connect. */
   public final FederateAmbassador ambassador = (FederateAmbassador) Proxy.newProxyInstance(
      Recorder.class.getClassLoader(), new Class<?>[] {FederateAmbassador.class}, this);

   /** Runs {@code hook} inside every callback from now on; null for none. */
   public void hook(Hook hook) {
      this.hook = hook;
   }

   @Override
   public Object invoke(Object proxy, Method method, Object[] arguments) throws Throwable {
      if (method.getDeclaringClass() == Object.class) {
         switch (method.getName()) {
            case "equals":
               return proxy == arguments[0];
            case "hashCode":
               return System.identityHashCode(proxy);
            default:
               return "Recorder";
         }
      }
      Event event = new Event(method.getName(), arguments == null ? new Object[0] : arguments, Thread.currentThread());
      synchronized (this) {
         events.add(event);
         notifyAll();
      }
      Hook current = hook;
      if (current != null) {
         current.on(event);
      }
      return null;
   }

   /** Every callback so far. */
   public synchronized List<Event> events() {
      return new ArrayList<>(events);
   }

   /** The callbacks so far with this method name. */
   public synchronized List<Event> named(String name) {
      List<Event> found = new ArrayList<>();
      for (Event event : events) {
         if (event.name.equals(name)) {
            found.add(event);
         }
      }
      return found;
   }

   /** Waits up to {@code millis} for one more callback to arrive. */
   public synchronized void awaitMore(int known, long millis) throws InterruptedException {
      if (events.size() <= known) {
         wait(millis);
      }
   }

   /** How many callbacks arrived so far. */
   public synchronized int count() {
      return events.size();
   }
}
