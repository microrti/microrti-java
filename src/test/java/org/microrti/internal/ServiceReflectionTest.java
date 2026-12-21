package org.microrti.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import hla.rti1516_2025.AttributeRegionAssociation;
import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.RTIambassador;
import hla.rti1516_2025.RangeBounds;
import hla.rti1516_2025.exceptions.RTIinternalError;
import hla.rti1516_2025.time.LogicalTime;
import hla.rti1516_2025.time.LogicalTimeInterval;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.microrti.testing.Foms;
import org.microrti.testing.Times;

/**
 * Every generated service, driven through the standard interface against the scripted link: the request it
 * sends is the message of its service, and an exception of the RTI comes out as the class of its name when
 * the signature of the method has it, as {@code RTIinternalError} otherwise.
 */
class ServiceReflectionTest {
   private static MockRti mock;
   /** The request message of each generated method, by signature. */
   private static final Map<String, String> REQUESTS = new HashMap<>();

   @BeforeAll
   static void connect() throws Exception {
      mock = new MockRti().connect(CallbackModel.HLA_EVOKED).join("HLAfloat64Time");
      for (String entry : GeneratedTables.SERVICES) {
         int separator = entry.indexOf('=');
         REQUESTS.put(entry.substring(separator + 1), entry.substring(0, separator));
      }
   }

   /** The signature of a method as the generator writes it. */
   private static String signature(Method method) {
      List<String> types = new ArrayList<>();
      for (Type type : method.getGenericParameterTypes()) {
         types.add(type.getTypeName().replaceAll("(\\w+\\.)+", ""));
      }
      return method.getName() + "(" + String.join(", ", types) + ")";
   }

   /** A valid argument for a parameter of this type. */
   private static Object argument(Method method, Class<?> type) {
      if (type == String.class) {
         // Every text of Create Federation Execution may be a module designator: a file that exists.
         return method.getName().startsWith("createFederationExecution") ? Foms.fleet() : "name";
      }
      if (type == String[].class) {
         return new String[] {Foms.fleet()};
      }
      if (type == byte[].class) {
         return new byte[] {1, 2, 3};
      }
      if (type == boolean.class) {
         return true;
      }
      if (type == java.util.Set.class) {
         return Collections.singleton("name");
      }
      if (type == LogicalTime.class) {
         return Times.floatTime(3.0);
      }
      if (type == LogicalTimeInterval.class) {
         return Times.floatInterval(1.0);
      }
      if (type == RangeBounds.class) {
         return new RangeBounds(1, 2);
      }
      if (type.isEnum()) {
         return type.getEnumConstants()[0];
      }
      byte[] data = {4, 2};
      switch (type.getSimpleName()) {
         case "FederateHandle":
            return new Handles.Federate(data);
         case "ObjectClassHandle":
            return new Handles.ObjectClass(data);
         case "AttributeHandle":
            return new Handles.Attribute(data);
         case "InteractionClassHandle":
            return new Handles.InteractionClass(data);
         case "ParameterHandle":
            return new Handles.Parameter(data);
         case "ObjectInstanceHandle":
            return new Handles.ObjectInstance(data);
         case "DimensionHandle":
            return new Handles.Dimension(data);
         case "RegionHandle":
            return new Handles.Region(data);
         case "TransportationTypeHandle":
            return new Handles.TransportationType(data);
         case "MessageRetractionHandle":
            return new Handles.MessageRetraction(data);
         case "AttributeHandleSet": {
            Containers.AttributeSet set = new Containers.AttributeSet();
            set.add(new Handles.Attribute(data));
            return set;
         }
         case "FederateHandleSet": {
            Containers.FederateSet set = new Containers.FederateSet();
            set.add(new Handles.Federate(data));
            return set;
         }
         case "DimensionHandleSet": {
            Containers.DimensionSet set = new Containers.DimensionSet();
            set.add(new Handles.Dimension(data));
            return set;
         }
         case "RegionHandleSet": {
            Containers.RegionSet set = new Containers.RegionSet();
            set.add(new Handles.Region(data));
            return set;
         }
         case "InteractionClassHandleSet": {
            Containers.InteractionClassSet set = new Containers.InteractionClassSet();
            set.add(new Handles.InteractionClass(data));
            return set;
         }
         case "AttributeHandleValueMap": {
            Containers.AttributeValues map = new Containers.AttributeValues(1);
            map.put(new Handles.Attribute(data), new byte[] {5});
            return map;
         }
         case "ParameterHandleValueMap": {
            Containers.ParameterValues map = new Containers.ParameterValues(1);
            map.put(new Handles.Parameter(data), new byte[] {5});
            return map;
         }
         case "AttributeSetRegionSetPairList": {
            Containers.RegionPairs list = new Containers.RegionPairs(1);
            list.add(new AttributeRegionAssociation(new Containers.AttributeSet(), new Containers.RegionSet()));
            return list;
         }
         default:
            throw new IllegalArgumentException("no sample for " + type);
      }
   }

   private static Object[] arguments(Method method) {
      Class<?>[] types = method.getParameterTypes();
      Object[] arguments = new Object[types.length];
      for (int i = 0; i < types.length; i++) {
         arguments[i] = argument(method, types[i]);
      }
      return arguments;
   }

   @Test
   void everyGeneratedServiceSendsTheRequestOfItsService() throws Exception {
      int invoked = 0;
      for (Method method : RTIambassador.class.getDeclaredMethods()) {
         String request = REQUESTS.get(signature(method));
         if (request == null) {
            continue;
         }
         // Without a script the link answers every service with a response its method accepts: a returned
         // handle has the bytes 00 00 00 01, a returned time is zero.
         try {
            Object result = method.invoke(mock.rti, arguments(method));
            if (method.getReturnType() != void.class) {
               assertNotNull(result, signature(method));
            }
         } catch (InvocationTargetException e) {
            fail(signature(method) + ": " + e.getCause());
         }
         assertEquals(Collections.singletonList(request), mock.takeRequests(), signature(method));
         invoked++;
      }
      assertEquals(GeneratedTables.SERVICES.length, invoked);
   }

   @Test
   void everyExceptionOfASignatureIsRaisedAsItsClassAndNoOther() throws Exception {
      int raised = 0;
      for (Method method : RTIambassador.class.getDeclaredMethods()) {
         if (!REQUESTS.containsKey(signature(method))) {
            continue;
         }
         List<String> allowed = new ArrayList<>();
         for (Class<?> exception : method.getExceptionTypes()) {
            allowed.add(exception.getSimpleName());
            mock.pushException(exception.getSimpleName(), "the reason");
            try {
               method.invoke(mock.rti, arguments(method));
               fail(signature(method) + " did not raise " + exception.getSimpleName());
            } catch (InvocationTargetException e) {
               assertSame(exception, e.getCause().getClass(), signature(method));
               assertEquals("the reason", e.getCause().getMessage(), signature(method));
            }
            raised++;
         }
         // An exception the signature does not have, of the standard or not, is an internal error that
         // names it.
         for (String foreign : new String[] {"InvalidRegion", "AttributeNotOwned", "NoSuchException"}) {
            if (allowed.contains(foreign)) {
               continue;
            }
            mock.pushException(foreign, "the reason");
            try {
               method.invoke(mock.rti, arguments(method));
               fail(signature(method) + " did not raise");
            } catch (InvocationTargetException e) {
               assertSame(RTIinternalError.class, e.getCause().getClass(), signature(method));
               assertEquals(foreign + ": the reason", e.getCause().getMessage(), signature(method));
            }
            break;
         }
         mock.takeRequests();
      }
      assertTrue(raised > 1000, "exceptions raised: " + raised);
   }

   /**
    * A null argument of a generated service is a {@code NullPointerException} that names it, raised before
    * anything is sent, except where the library gives null a meaning: a null tag is the empty tag, and a null
    * logical time or lookahead is sent as no time at all, for the RTI to refuse with the exception of the
    * signature that has precedence (1.6). The standard API says nothing of null arguments.
    */
   @Test
   void aNullArgumentIsRefusedByNameBeforeAnythingIsSentUnlessItIsATagOrATime() throws Exception {
      int refused = 0;
      int sent = 0;
      for (Method method : RTIambassador.class.getDeclaredMethods()) {
         String request = REQUESTS.get(signature(method));
         if (request == null) {
            continue;
         }
         Class<?>[] types = method.getParameterTypes();
         for (int index = 0; index < types.length; index++) {
            if (types[index].isPrimitive()) {
               continue;
            }
            Object[] arguments = arguments(method);
            arguments[index] = null;
            String what = signature(method) + ", argument " + index + " null";
            boolean meaningful = types[index] == byte[].class || types[index] == LogicalTime.class
               || types[index] == LogicalTimeInterval.class;
            try {
               method.invoke(mock.rti, arguments);
               assertTrue(meaningful, what + " was accepted");
               assertEquals(Collections.singletonList(request), mock.takeRequests(), what);
               sent++;
            } catch (InvocationTargetException e) {
               assertFalse(meaningful, what + ": " + e.getCause());
               assertSame(NullPointerException.class, e.getCause().getClass(), what);
               String name = e.getCause().getMessage();
               assertTrue(name != null && name.matches("[a-z][A-Za-z0-9]*"), what + ": the message is " + name);
               assertEquals(Collections.emptyList(), mock.takeRequests(), what + ": nothing is sent");
               refused++;
            }
         }
      }
      assertTrue(refused > 200, "null arguments refused: " + refused);
      assertTrue(sent > 30, "null tags and times sent: " + sent);
   }
}
