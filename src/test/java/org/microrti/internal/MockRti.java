package org.microrti.internal;

import hla.rti1516_2025.CallbackModel;
import hla.rti1516_2025.FederateAmbassador;
import hla.rti1516_2025.exceptions.RTIexception;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.microrti.internal.wire.ProtoReader;
import org.microrti.internal.wire.ProtoWriter;
import org.microrti.internal.wire.WireException;
import org.microrti.testing.Recorder;

/**
 * An RTI ambassador on the scripted link of the native library: every call is answered with an empty
 * success response unless the test scripts another one, the requests are recorded, and the test plays the
 * RTI for callbacks and faults. It serves one connection, and another one after {@link #renew}.
 */
final class MockRti {
   final RtiAmbassadorImpl rti = new RtiAmbassadorImpl(Native.mockNew());
   final Recorder recorder = new Recorder();

   /** Connects with the recorder as federate ambassador. */
   MockRti connect(CallbackModel model) throws RTIexception {
      return connect(recorder.ambassador, model);
   }

   MockRti connect(FederateAmbassador federate, CallbackModel model) throws RTIexception {
      rti.connect(federate, model);
      takeRequests();
      return this;
   }

   /** Joins a federation execution whose logical time implementation has this name. */
   MockRti join(String timeName) throws RTIexception {
      pushJoinReply(timeName);
      rti.joinFederationExecution("Mock", "test", "Scripted");
      takeRequests();
      return this;
   }

   /** Scripts the answer to the next Join: joined to a federation execution using this time implementation. */
   void pushJoinReply(String timeName) {
      ProtoWriter w = new ProtoWriter(64);
      int response = w.begin(ProtoFiles.alternative("CallResponse", "JoinFederationExecutionWithNameResponse"));
      int result = w.begin(1);
      Codec.data(w, 1, new byte[] {0, 0, 0, 1});
      w.string(2, timeName);
      w.end(result);
      w.end(response);
      Native.mockPushReply(rti.handle, w.toByteArray());
   }

   void pushException(String name, String details) {
      Native.mockPushException(rti.handle, name, details);
   }

   void pushReply(byte[] response) {
      Native.mockPushReply(rti.handle, response);
   }

   /** Queues a callback: the alternative of {@code CallbackRequest} with this message type. */
   void pushCallback(String message, byte[] body) {
      ProtoWriter w = new ProtoWriter(64 + body.length);
      w.bytesAlways(ProtoFiles.alternative("CallbackRequest", message), body);
      Native.mockPushCallback(rti.handle, w.toByteArray());
   }

   void loseConnection(String fault) {
      Native.mockLoseConnection(rti.handle, fault);
   }

   /** An RTI for the next connection, once this one is over. */
   void renew() {
      Native.mockRenew(rti.handle);
   }

   /** The names of the request messages received since the last time. */
   List<String> takeRequests() {
      String names = Native.mockTakeRequests(rti.handle);
      return names.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(names.split("\n")));
   }

   /** The callback responses so far: {@code ok}, or the exception name, a colon and the details. */
   List<String> callbackResponses() throws WireException {
      List<String> responses = new ArrayList<>();
      ByteBuffer buffer = ByteBuffer.wrap(Native.mockCallbackResponses(rti.handle));
      while (buffer.hasRemaining()) {
         byte[] message = new byte[buffer.getInt()];
         buffer.get(message);
         ProtoReader r = new ProtoReader(message);
         String response = "?";
         for (int field; (field = r.next()) != 0; ) {
            if (field == 1) {
               r.skip();
               response = "ok";
            } else if (field == 2) {
               ProtoReader failure = r.message();
               String name = "";
               String details = "";
               for (int part; (part = failure.next()) != 0; ) {
                  if (part == 1) {
                     name = failure.string();
                  } else if (part == 2) {
                     details = failure.string();
                  } else {
                     failure.skip();
                  }
               }
               response = name + ": " + details;
            } else {
               r.skip();
            }
         }
         responses.add(response);
      }
      return responses;
   }
}
