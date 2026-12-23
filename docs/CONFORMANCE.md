# Conformance: what MicroRTI for Java claims, its limits, and its choices

No authority certifies an implementation of HLA 4 today, so this library is not certified, and it never
calls itself "HLA Conforming": IEEE 1516.1 clause 13 keeps that label for results certified by a
recognized authority. What it can do is say exactly what it claims and prove it. This page gathers:

* what the library claims, and where the proof of each claim is;
* the limits it declares, and what it adds to the standard API;
* the choices it made where the standard or its Java API leave room: a point they do not settle, or
  settle twice in two different ways. Each choice gives its clause, the question, the answer, the reason
  and a test that fails if the behaviour changes;
* the exceptions that cannot occur, and why;
* its known deviations from the text;
* the inconsistencies of the Java API and of its clause noticed on the way.

The library is the federate side of HLA 4: what a service does is decided by the RTI it connects to. With
MicroRTI, the choices of the RTI are on the [conformance page of MicroRTI](https://github.com/microrti/microrti/blob/main/docs/CONFORMANCE.md);
with another RTI, they are that RTI's. This page is about what happens in the library: the Java API, the
conversion of its arguments and callbacks, the logical times, the encoding helpers, the threads and the
life of an ambassador.

The standard is cited by clause number and paraphrased: its text is licensed and is not reproduced here.
"1516.1" and "1516.2" are IEEE Std 1516.1-2025 and IEEE Std 1516.2-2025; a clause without a prefix is one of
1516.1, whose Annex B is the Java API and 12.11 its mapping. A test is cited by its method name and links to
its file; [`ConformancePageTest`](../src/test/java/org/microrti/ConformancePageTest.java) checks that every test
this page cites exists, so that the page cannot keep citing a test that was renamed or removed.

## What the library claims

* **The Java API of 1516.1** (Annex B, 12.11): the package `hla.rti1516_2025` as the standard publishes it,
  without addition or change, and implementations of its interfaces. Every method of `RTIambassador` and
  every callback of `FederateAmbassador` is implemented; each service sends the request of its service in
  the Federate Protocol (Annex D, 12.13.3.3), each callback hands every field of its message to its
  argument, and each method raises exactly the exceptions of its signature. Proof:
  [`everyMethodOfTheRtiAmbassadorIsImplemented`](../src/test/java/org/microrti/internal/GeneratedCodeTest.java),
  [`everyCallRequestHasItsMethod`](../src/test/java/org/microrti/internal/GeneratedCodeTest.java),
  [`everyCallbackRequestHasItsMethod`](../src/test/java/org/microrti/internal/GeneratedCodeTest.java),
  [`everyGeneratedServiceSendsTheRequestOfItsService`](../src/test/java/org/microrti/internal/ServiceReflectionTest.java),
  [`everyCallbackCarriesEachFieldToItsArgument`](../src/test/java/org/microrti/internal/CallbackTest.java),
  [`everyExceptionOfASignatureIsRaisedAsItsClassAndNoOther`](../src/test/java/org/microrti/internal/ServiceReflectionTest.java).
* **The factory mechanism** (12.11.2): `RtiFactoryFactory` finds the library under the name `MicroRTI`.
  Proof: [`theFactoryIsFoundByTheStandardApi`](../src/test/java/org/microrti/ConnectionTest.java).
* **The standardized time types** (12.4, 12.11.6.24.2): `HLAinteger64Time` and `HLAfloat64Time`, with their
  intervals and factories, registered as services and found by `LogicalTimeFactoryFactory`. Their octets and
  their arithmetic are those of the Rust client of MicroRTI, except one deliberate difference (see the
  choices on logical times). Proof: [`theSymbolicNamesFindTheFactories`](../src/test/java/org/microrti/internal/time/TimeFactoryLookupTest.java),
  [`theIntegerTimeAnswersLikeTheRustClient`](../src/test/java/org/microrti/internal/time/RustVectorsTest.java),
  [`theFloatTimeAnswersLikeTheRustClient`](../src/test/java/org/microrti/internal/time/RustVectorsTest.java).
* **The encoding helpers** (12.11.4.2, 1516.2 4.14): every method of `EncoderFactory`, whose elements give
  the octets of the Rust crates of MicroRTI. Proof: [`everyMethodOfTheFactoryIsCalled`](../src/test/java/org/microrti/internal/encoding/EncodersTest.java),
  [`everyVectorHasACounterpartAndEveryCounterpartAVector`](../src/test/java/org/microrti/internal/encoding/CrossVectorsTest.java).
* **Concurrency and reentrancy** (12.8): services may be invoked from any thread, also while callbacks are
  delivered; in `HLA_EVOKED` the callbacks run on the thread that evokes them; a callback may invoke every
  service but the six of 12.8, which raise `CallNotAllowedFromWithinCallback`. Proof:
  [`manyThreadsInvokeServicesWhileCallbacksAreDelivered`](../src/test/java/org/microrti/ThreadsTest.java),
  [`aCallbackMayInvokeServicesExceptTheSixOf12Point8`](../src/test/java/org/microrti/internal/CallbackTest.java).
  One federate ambassador given to several RTI ambassadors is called by one of them at a time:
  [`oneFederateAmbassadorGivenToTwoConnectionsIsCalledByOneAtATime`](../src/test/java/org/microrti/ThreadsTest.java).
* **The Federate Protocol** (12.13) through the Rust client of MicroRTI, to any HLA 4 RTI that speaks it,
  over TCP, TLS, WebSocket and secure WebSocket, in both callback models. Proof:
  [`twoFederatesThroughTheServer`](../src/test/java/org/microrti/NetworkTest.java).

What is not established: no formal conformance test (clause 13) has been run. The library is tested against
MicroRTI, inside the process and as a server, next to federates written in Rust, Python and C++ (one of them
on a Federate Protocol client of another origin); it has not been run against an RTI of another origin.

## Declared limits

| Area | Limit | Proof |
| --- | --- | --- |
| Logical time (4.1.5, 12.11.6.24.4) | The two standardized time types, and those of the federate: joining a federation execution of another time implementation takes the `LogicalTimeFactory` of that name found on the class path, and raises `CouldNotCreateLogicalTimeFactory` (the join undone) when there is none. MicroRTI itself creates only the two standardized ones and refuses another name at Create; another RTI may offer more. | [`theFactoryOfTheFederateIsFoundByNameAndServesTheFederationExecution`](../src/test/java/org/microrti/internal/FederateTimeFactoryTest.java), [`anImplementationNobodyProvidesIsRefusedAndTheJoinUndone`](../src/test/java/org/microrti/internal/FederateTimeFactoryTest.java) |
| Java and platforms | Java 11 or newer (12.11 bases the API on Java 11). The jar holds the native library of Linux (glibc and musl), macOS and Windows, each on x86-64 and ARM64; on another platform the first use fails with a message that names the platforms the jar holds. The tests run on the three systems, on both architectures, with Java 11 and Java 25. | [`platformsAreNamedAsInTheJar`](../src/test/java/org/microrti/internal/NativeLibraryTest.java), [`aPlatformWithoutALibraryIsToldWhatTheBuildHolds`](../src/test/java/org/microrti/internal/NativeLibraryTest.java), `.github/workflows/ci.yml` |
| Evoke Callback | A thread waiting in Evoke Callback or Evoke Multiple Callbacks is not woken by `Thread.interrupt()`; two threads that evoke the callbacks of one ambassador take turns, even with a minimum time of zero. | not tested |
| Time limit | A service waits for the answer of the RTI without a time limit of its own. | not tested |
| Encoding (1516.2 4.14.10.5) | One decoded value has at most 65 536 array elements that take no octets, those of nested arrays, of fixed arrays and of the alternatives of extendable variant records together (the limit of the Rust crates, to bound what a hostile count can claim); more is a `DecoderException`. An array made without a factory and without an element has the octet boundary of its count, 4, whatever its element type. | [`elementsWithoutOctetsDoNotMakeAHugeCountAcceptable`](../src/test/java/org/microrti/internal/encoding/OpaqueDataAndArraysTest.java), [`theElementsWithoutOctetsOfOneValueCountTogether`](../src/test/java/org/microrti/internal/encoding/OpaqueDataAndArraysTest.java), [`variableArraysWithoutElements`](../src/test/java/org/microrti/internal/encoding/OpaqueDataAndArraysTest.java) |

## What the library adds to the standard API

12.11 has the package `hla.rti1516_2025` furnished as it is, and implementations put their classes in a
package of their own. The additions are in `org.microrti`; a federate that uses only the standard API never
meets them.

| Addition | What it does | Test |
| --- | --- | --- |
| `MicroRtiAmbassador` | Every ambassador is one: `close()` ends the connection without Disconnect, whatever the state of the federate (the RTI resigns a joined federate with its Automatic Resign Directive, 4.1.6), also from inside a callback; `isConnected()` tells whether there is a connection. | [`closeEndsTheConnectionAndTheRtiResignsTheFederate`](../src/test/java/org/microrti/ConnectionTest.java), [`closeInsideACallbackEndsTheConnectionAtOnce`](../src/test/java/org/microrti/internal/CallbackTest.java) |
| `EmbeddedRti`, the address `embedded:` | An RTI inside the process, reached by its own ambassadors, by the RTI address `embedded:` or by an address scheme it registers. | [`aFederateOfTheStandardApiReachesTheEmbeddedRtiByItsAddress`](../src/test/java/org/microrti/ConnectionTest.java), [`aRegisteredSchemeReachesItsEmbeddedRti`](../src/test/java/org/microrti/ConnectionTest.java), [`anUnregisteredSchemeNoLongerReachesItsEmbeddedRti`](../src/test/java/org/microrti/ConnectionTest.java) |
| `FomUrlPolicy` | Which FOM modules named by URL an embedded RTI reads, and its time limit. | [`thePolicyAndTheTimeLimitOfTheUrlsTheRtiReads`](../src/test/java/org/microrti/FomDesignatorTest.java) |
| System properties | `org.microrti.native.path`, `org.microrti.native.directory` (the native library), `org.microrti.exit.grace`, `org.microrti.exit.close` (the exit of the virtual machine); see the README. | [`aLibraryTheSystemRefusesNamesTheDirectoryOfItsCopy`](../src/test/java/org/microrti/internal/LoaderTest.java) |

## Choices where the standard leaves room

### Services and their arguments (12.11.5, 12.11.6, 1.6)

| Clause | Question left open | Choice | Why | Test |
| --- | --- | --- | --- | --- |
| 12.11.5, 12.13.3.3 | An exception that the RTI reports and the Java signature of the service does not declare: the Federate Protocol carries any exception by its name. | `RTIinternalError`, whose message begins with the name of the exception reported. | A Java method raises only what it declares; the name stays readable. | [`everyExceptionOfASignatureIsRaisedAsItsClassAndNoOther`](../src/test/java/org/microrti/internal/ServiceReflectionTest.java) |
| 12.11.6.6 | A null user-supplied tag. | The empty tag. A tag delivered by a callback is never null. | Federates written for other libraries pass null for no tag. | [`aNullTagIsTheEmptyTag`](../src/test/java/org/microrti/FederationTest.java), [`whatHasNoValueIsNull`](../src/test/java/org/microrti/internal/CallbackTest.java) |
| 1.6, clause 8 | A null logical time or lookahead, or one of another time implementation than the federation execution's. | Sent as no time at all, zero octets: the RTI refuses it with `InvalidLogicalTime` or `InvalidLookahead`, or with an exception listed after these when one applies, such as the state of the federate. | By 1.6 the exception listed last wins, and only the RTI knows the states those exceptions describe; the octets of a time of the other implementation have the same length and would be read as a valid time. | [`aMissingOrForeignTimeDoesNotHideAnExceptionListedAfterIt`](../src/test/java/org/microrti/TimeManagementTest.java) |
| 4.12.5, 4.2.5, 1.6 | A null resign action given to Resign Federation Execution, a null callback model given to Connect. | `InvalidResignAction` and `UnsupportedCallbackModel`, unless `NotConnected`, `FederateNotExecutionMember` or `AlreadyConnected` applies, which are listed after them. Whether the federate owns attributes or has an acquisition pending is not considered: it depends on the action, which is missing. | The order of 1.6; the text does not say what a missing action owns. | [`aMissingResignActionComesAfterTheStateOfTheFederate`](../src/test/java/org/microrti/PrecedenceTest.java), [`aMissingCallbackModelComesBeforeAlreadyConnected`](../src/test/java/org/microrti/PrecedenceTest.java) |
| 12.11 (silent) | Any other null argument of a service. | A `NullPointerException` whose message is the name of the argument, before anything is sent; the resign action of Set Automatic Resign Directive included. | The Java convention: a null handle, set or name designates nothing. | [`aNullArgumentIsRefusedByNameBeforeAnythingIsSentUnlessItIsATagOrATime`](../src/test/java/org/microrti/internal/ServiceReflectionTest.java), [`everyVariantOfConnectAndWhatTheEmbeddedRtiDidWithTheConfiguration`](../src/test/java/org/microrti/ConnectionTest.java) |
| 12.11.6.4 | A handle that implements the interface of the standard and was not made by this library. | Accepted, and sent as the octets its `encode` writes. | On the Federate Protocol a handle is its octets; the same octets designate the same thing. | [`aHandleOfAnotherImplementationIsSentAsItsEncoding`](../src/test/java/org/microrti/internal/TypesTest.java) |
| 12.11.6.4, 12.13.3.3 c | Where a handle ends when a handle factory decodes one at an offset: a handle has no length of its own. | Every octet from the offset to the end of the array; none at all is `CouldNotDecode`. A factory that went through Java serialization still decodes. | The encoding helpers give a handle its length (an element count before its octets, 12.11.4.2), so the octets handed to a factory are exactly one handle. | [`everyHandleFactoryDecodesTheHandlesOfItsKind`](../src/test/java/org/microrti/SupportServicesTest.java), [`aFactoryThatWasSerializedStillDecodes`](../src/test/java/org/microrti/internal/TypesTest.java) |
| 9.1.7, 12.13.3.3 c 1 | The Federate Protocol conveys the regions of a reflection or a received interaction as their ranges, not as handles. | The library makes a region handle that holds the ranges. It answers Get Dimension Handle Set and Get Range Bounds (10.26, 10.27) itself, also after encoding and decoding, once the RTI has said, asked with Query Logical Time (8.18), that neither a save nor a restore is in progress; every other service refuses it with the `InvalidRegion` of the RTI. | The RTI knows no handle for such a region; 10.26 and 10.27 are the services 9.1.7 allows on it. | [`regionsFilterInteractionsAndAreConveyed`](../src/test/java/org/microrti/FederationTest.java), [`aConveyedRegionIsItsRanges`](../src/test/java/org/microrti/internal/TypesTest.java), [`aConveyedRegionIsNotReadDuringASaveNorARestore`](../src/test/java/org/microrti/FederationTest.java) |
| 10.28.5, 1.6, 12.11.6.25 | The Java API carries a range bound as a `long`, the Federate Protocol as a 32-bit unsigned number: what a bound outside 0 to 2^32 - 1 becomes. | Sent as a range no dimension has, its lower bound above its upper bound: the RTI refuses it with `InvalidRangeBound`, or with an exception that has precedence over it. The message names the bounds the federate gave. | Every other exception of the service wins over `InvalidRangeBound`, and only the RTI knows whether one applies. | [`rangeBoundsAreUnsigned32BitNumbers`](../src/test/java/org/microrti/internal/TypesTest.java), [`regionsFilterInteractionsAndAreConveyed`](../src/test/java/org/microrti/FederationTest.java) |

### FOM module designators (12.11.5.1, 12.11.5.3, 12.13.3.3 a)

In the Java API a designator is a string, a file path or a URI of a file that holds one module. Over the
Federate Protocol a module travels as a named content, a compressed archive or a URL the RTI reads.

| Clause | Question left open | Choice | Why | Test |
| --- | --- | --- | --- | --- |
| 12.11.5.1, 12.11.5.3 | Whose file a path or a `file:` URI names when the federate and the RTI are on different machines. | The federate's: the library reads it and sends its content, which every RTI accepts. | The Java API has no other way to name a file of the federate; a URL the RTI should read can name it by another scheme. | [`aPathOrAFileUriNamesAFileOfTheFederate`](../src/test/java/org/microrti/FomDesignatorTest.java) |
| 12.11.5.1 | A designator with one letter before a colon (`C:\foms\Chat.xml`). | A path, not a URI: the letter is a drive. | The scheme of a URI has more than one letter in practice; Windows paths must work. | [`aDesignatorWithAOneLetterSchemeIsAPathAndAUrlIsLeftToTheRti`](../src/test/java/org/microrti/internal/TypesTest.java) |
| 12.11.5.1 | A `jar:` URL, as a class loader gives for a resource. | Read by the library through the virtual machine, like a file of the federate. | A module packaged with the federate is the federate's. | [`aModuleInsideAJarIsReadThroughTheVirtualMachine`](../src/test/java/org/microrti/FomDesignatorTest.java) |
| 12.13.3.3 a | A file of the federate that is a ZIP archive. | Sent as a compressed module. | The Federate Protocol has that form; the RTI opens it. | [`aZipArchiveIsSentAsACompressedModule`](../src/test/java/org/microrti/FomDesignatorTest.java) |
| 12.13.3.3 a | Any other URL (`http:`, `https:`...). | Sent as it is: the RTI reads it on its own host, if it reads URLs of that scheme. | The federate may not reach what the RTI reaches, and the RTI decides what it reads. | [`anHttpUrlIsReadByTheRti`](../src/test/java/org/microrti/FomDesignatorTest.java) |
| 4.5.5, 4.11.5 | Which exception a file of the federate the library cannot use gives, and in which order. | `CouldNotOpenFOM` (or `CouldNotOpenMIM`) for a file that cannot be opened, `ErrorReadingFOM` (`ErrorReadingMIM`) for one whose reading fails; a file that is not a module is sent and judged by the RTI. The MIM is read before the modules; `NotConnected` comes before any file is read. | 4.5.5 lists the MIM exceptions after the module ones, and `NotConnected` after both. | [`aModuleThatCannotBeReadIsReported`](../src/test/java/org/microrti/FomDesignatorTest.java), [`servicesNeedAConnection`](../src/test/java/org/microrti/ConnectionTest.java) |
| 4.1.4.2, 4.5, 12.13.3.3 a | The name a module sent by content carries, which the RTI shows as its designator. | The name of the file, without its directories. The designator of the standard MIM, which 4.5 reserves, is therefore recognized on a file of that name. | The directories of the federate's machine mean nothing to the RTI or to the other federates. | [`aFederationExecutionIsCreatedWithAMimOfTheFederate`](../src/test/java/org/microrti/SaveRestoreTest.java) |

### Callbacks and threads (12.8, 4.4, 10.57 to 10.60)

| Clause | Question left open | Choice | Why | Test |
| --- | --- | --- | --- | --- |
| 12.8 | On which thread the callbacks of the model `HLA_IMMEDIATE` run. | A daemon thread of the ambassador, one per connection, which evokes them; no thread of the native library ever enters Java. | A daemon thread does not keep the virtual machine alive, and a Java thread has a name and a class loader. | [`immediateCallbacksRunOnADaemonThreadOfTheAmbassador`](../src/test/java/org/microrti/internal/CallbackTest.java), [`theVirtualMachineStopsWithALiveImmediateConnection`](../src/test/java/org/microrti/internal/ReleaseTest.java) |
| 12.8 | One federate ambassador given to several RTI ambassadors: no two of them may call it at once, but a callback may invoke services on the connection of another one, some of which wait for the callback in progress there. | Their callbacks take turns. While a callback is inside Connect, Disconnect, `close()`, Evoke Callback, Evoke Multiple Callbacks or Disable Callbacks of another RTI ambassador, callbacks of the other connections may run in the instance; the operation returns to the callback once they have. A callback that waits by other means for a callback of the same instance waits for ever. | Two threads never run in the instance at once, and the library never waits in a circle. | [`oneFederateAmbassadorGivenToTwoConnectionsIsCalledByOneAtATime`](../src/test/java/org/microrti/ThreadsTest.java), [`aCallbackMayWaitForTheOtherConnectionOfItsFederateAmbassador`](../src/test/java/org/microrti/ThreadsTest.java), [`aCallbackMayConnectAgainAnAmbassadorWhoseConnectionLostWaitsForIt`](../src/test/java/org/microrti/internal/CallbackTest.java), [`callbacksOfSharedFederateAmbassadorsInvokeServicesOnEachOther`](../src/test/java/org/microrti/ThreadsTest.java) |
| 12.8, 12.13 | A callback that throws: the methods of `FederateAmbassador` declare `FederateInternalError` only. | Whatever it throws, an `Error` included, is reported to the RTI as `FederateInternalError` with its text and logged (`System.Logger` `org.microrti`); the next callbacks are delivered. | A failed callback must not stop the delivery to the federate nor reach the thread that evokes. | [`anExceptionInACallbackIsAFailedCallbackForTheRti`](../src/test/java/org/microrti/internal/CallbackTest.java) |
| 10.57, 10.58 | The pending callback indicator in the model `HLA_IMMEDIATE`, where evoking has no effect. | `false`, at once. | The call delivered nothing. | [`evokeHasNoEffectInTheImmediateModelAndIsRefusedInACallback`](../src/test/java/org/microrti/SupportServicesTest.java) |
| 10.57, 10.58 | Evoke without a connection: the services have no precondition and only `RTIinternalError`. | It waits for its minimum time and returns `false`; a Connect of another thread ends the wait at once, and neither Connect nor `close()` waits for it. | Nothing can be delivered; a waiting evoke must not hold back the connection that would feed it. | [`anEvokeWithoutEndHoldsBackNeitherConnectNorClose`](../src/test/java/org/microrti/LifecycleTest.java), [`servicesNeedAConnection`](../src/test/java/org/microrti/ConnectionTest.java) |
| 10.59, 10.60, 4.3 | Enable Callbacks, Disable Callbacks and Disconnect without a connection: none of their exceptions describes the case. | Accepted, without exception. | There is nothing to undo, and an exception the signature does not have would surprise a federate. | [`servicesNeedAConnection`](../src/test/java/org/microrti/ConnectionTest.java) |
| 10.60 | Disable Callbacks while a callback runs on another thread. | It returns once that callback has returned; no other callback begins after it. | A guard that returns while a callback still runs guards nothing. | [`disableCallbacksWaitsForTheCallbackInProgress`](../src/test/java/org/microrti/internal/CallbackTest.java) |
| 4.4 | When Connection Lost is delivered, and what a service meets after the loss. | Once, like any callback: in `HLA_EVOKED` at the next evoke. A service that meets the lost connection raises `NotConnected`, and the ambassador is no longer connected. | The callback models decide when callbacks run; a lost connection is no connection. | [`connectionLostIsDeliveredOnceAndEndsTheConnection`](../src/test/java/org/microrti/internal/CallbackTest.java), [`aServiceThatMeetsTheLostConnectionLeavesTheAmbassadorNotConnected`](../src/test/java/org/microrti/NetworkTest.java) |

### The life of an ambassador (outside the standard)

The standard API says nothing of an ambassador that its federate forgets, nor of a virtual machine that
stops while federates are connected.

| Clause | Question left open | Choice | Why | Test |
| --- | --- | --- | --- | --- |
| silent | An ambassador nobody can reach any more. | Closed by a `Cleaner`: the RTI resigns its federate with the Automatic Resign Directive (4.1.6). Not while it is connected in the model `HLA_IMMEDIATE` (its thread keeps it), nor while one of its services runs, a long evoke included. | A forgotten federate leaves instead of holding its objects forever; a federate that receives callbacks on its own thread is in use. | [`aForgottenAmbassadorIsReleasedAndItsFederateLeaves`](../src/test/java/org/microrti/internal/ReleaseTest.java), [`anImmediateConnectionKeepsItsAmbassador`](../src/test/java/org/microrti/internal/ReleaseTest.java), [`anAmbassadorWhoseLastUseIsALongEvokeReceivesEveryCallback`](../src/test/java/org/microrti/ReachabilityTest.java) |
| 12.13 | The virtual machine stops with connections open (the end of `main`, `System.exit`, Ctrl-C). | A shutdown hook waits up to 2 seconds for the connections to end, so that a hook of the federate can resign with the action it chooses, then closes those left: the RTI ends their sessions at once and resigns their federates with their directive. | A Federate Protocol RTI otherwise keeps the session, and the federate joined, for a resume (12.13). | [`aFederateResignsWithItsOwnActionFromItsShutdownHook`](../src/test/java/org/microrti/ShutdownTest.java), [`aFederateThatStopsLeavesWithTheResignActionItChose`](../src/test/java/org/microrti/NetworkTest.java), [`anExitAskedInsideACallbackIsNotHeldBack`](../src/test/java/org/microrti/internal/ReleaseTest.java) |
| silent | The thread of the model `HLA_IMMEDIATE` stops otherwise than by the end of its connection. | The connection is closed: the RTI resigns the federate, whose next service raises `NotConnected`. | A federate that hears nothing is worse off than one that is told it is not connected. Tested up to Java 19, where `Thread.stop` still works. | [`anImmediateConnectionWhoseThreadStopsIsClosed`](../src/test/java/org/microrti/LifecycleTest.java) |

### Collections (12.11.6.7, 12.11.6.16, 12.11.6.17, 12.11.6.23)

| Clause | Question left open | Choice | Why | Test |
| --- | --- | --- | --- | --- |
| 12.11.6.7 | A set refuses an incommensurable set given to its methods; `java.util` has `equals` accept any object and never fail. | `addAll`, `containsAll`, `removeAll` and `retainAll` refuse a set of another kind with `IllegalArgumentException`; `equals` never fails, and a set of something else is not equal. | `equals` takes an object, not a set, and `List.indexOf` of a list of sets relies on it. | [`collectionsRefuseWhatDoesNotBelongInThem`](../src/test/java/org/microrti/internal/TypesTest.java), [`aSetIsNeverEqualToASetOfSomethingElseAndSaysSo`](../src/test/java/org/microrti/internal/ContainersTest.java) |
| 12.11.6.16, 12.11.6.17 | A value that enters a map otherwise than by `put`. | Checked whichever way it comes: `setValue` of an entry, `compute`, `computeIfAbsent`, `computeIfPresent`, `merge`, `replace`. A function that gives no value removes the mapping, as for any map. | The clauses forbid null and foreign values in the map, not only in `put`. | [`aValueGetsIntoAMapOnlyIfItBelongsThere`](../src/test/java/org/microrti/internal/ContainersTest.java) |
| 12.11.6.23 | No operation of the list accepts an incommensurate type, and `equals` takes any object. | `contains`, `indexOf`, `lastIndexOf`, `remove`, `containsAll`, `removeAll` and `retainAll` refuse one; the views of `subList` and the list iterators check what they add; `equals` does not fail. | Same reason as for the sets. | [`aListRefusesWhatDoesNotBelongInItWhereverItComesIn`](../src/test/java/org/microrti/internal/ContainersTest.java) |

### Logical times (12.3, 12.4, 12.11.6.24, Annex B)

| Clause | Question left open | Choice | Why | Test |
| --- | --- | --- | --- | --- |
| 12.4.2, Annex B | `HLAfloat64Time`: an interval plus or minus an interval that rounding absorbs. The comment of `LogicalTimeInterval` in the Java API wants a result that differs from the interval when the operand is not zero; 12.4.2 speaks of times. | The neighbour of the interval on the side of the operand (`IllegalTimeArithmetic` if that neighbour is not finite). This is the one difference with the Rust client of MicroRTI, which returns the rounded sum. | The Java API asks it. The arithmetic of intervals is local to the federate: no octet exchanged with the RTI changes. | [`anOperandThatRoundingWouldAbsorbMovesAnIntervalToItsNeighbour`](../src/test/java/org/microrti/internal/time/Float64TimeTest.java), [`theFloatTimeAnswersLikeTheRustClient`](../src/test/java/org/microrti/internal/time/RustVectorsTest.java) |
| 12.4.2 | `HLAfloat64Time`: 12.4.2 makes epsilon always change a time; what of another interval that rounding absorbs? | Any interval that is not zero moves the time, to its neighbour if need be, as in the Rust client. | One rule for every interval: a time plus a positive interval is always later. | [`anyIntervalThatRoundingWouldAbsorbMovesATimeToItsNeighbour`](../src/test/java/org/microrti/internal/time/Float64TimeTest.java) |
| Annex B | `distance`, `makeTime(double)` and `makeInterval(double)` declare no exception, yet a distance may not fit in the type and a NaN is no value. | An unchecked exception whose cause is the standard one: `ArithmeticException` caused by `IllegalTimeArithmetic`, `IllegalArgumentException` caused by `InvalidLogicalTime` or `InvalidLogicalTimeInterval`. | A checked exception cannot be added to the signature; the cause keeps the standard meaning. | [`aDistanceThatDoesNotFitIsAnArithmeticExceptionCausedByIllegalTimeArithmetic`](../src/test/java/org/microrti/internal/time/Integer64TimeTest.java), [`aDistanceThatIsNotFiniteIsAnArithmeticExceptionCausedByIllegalTimeArithmetic`](../src/test/java/org/microrti/internal/time/Float64TimeTest.java), [`aNanIsRefusedWithTheStandardExceptionAsTheCause`](../src/test/java/org/microrti/internal/time/Float64TimeTest.java) |
| 12.4, Table 21 | Values outside the usual ones: NaN, infinities, negative zero, negative times. | A NaN is refused everywhere (made, decoded with `CouldNotDecode`, deserialized); infinities and negative values are accepted, the RTI judges them; `-0.0` equals `0.0` and keeps its sign in the octets. | As in the Rust client: a value is refused only when it is no value. | [`decodingANanIsCouldNotDecode`](../src/test/java/org/microrti/internal/time/Float64TimeTest.java), [`aSerializedNanIsRefused`](../src/test/java/org/microrti/internal/time/Float64TimeTest.java), [`negativeZeroKeepsItsSignAndEqualsZero`](../src/test/java/org/microrti/internal/time/Float64TimeTest.java), [`aMadeValueKeepsItsNumber`](../src/test/java/org/microrti/internal/time/Integer64TimeTest.java) |
| 12.11.6.24 | `decodeTime` and `decodeInterval` take an array and an offset: what of the octets after the value? | The eight octets at the offset are read and the rest is ignored; fewer than eight is `CouldNotDecode`, and an array too short to encode into is `CouldNotEncode`. | The offset implies a longer array. | [`decodingReadsEightBytesAtTheOffset`](../src/test/java/org/microrti/internal/time/Float64TimeTest.java), [`decodingFewerThanEightBytesIsCouldNotDecode`](../src/test/java/org/microrti/internal/time/Integer64TimeTest.java), [`encodingIntoABufferThatIsTooShortIsCouldNotEncode`](../src/test/java/org/microrti/internal/time/Integer64TimeTest.java) |
| 12.3, 12.11.6.24 | The printable form. | The decimal number for `HLAinteger64Time`, `Double.toString` for `HLAfloat64Time` (`1.0E10`). | Only a printable form is asked for. | [`theTextIsTheDecimalNumber`](../src/test/java/org/microrti/internal/time/Integer64TimeTest.java), [`theTextIsThatOfADouble`](../src/test/java/org/microrti/internal/time/Float64TimeTest.java) |
| 12.11.6.24 | Values of another implementation of the standard interfaces. | They are operands like ours, read by `getValue()`; `equals` holds between values of this library only, so that it stays symmetric. A null operand is a `NullPointerException`. | A federate may mix both; equality must not depend on the side it is asked from. | [`anotherImplementationOfTheStandardInterfacesIsAnOperandLikeOurs`](../src/test/java/org/microrti/internal/time/Float64TimeTest.java), [`aNullOperandIsANullPointerException`](../src/test/java/org/microrti/internal/time/Integer64TimeTest.java) |
| 12.11.2, 12.11.6.24.1 | The provider configuration file of the time factories: the clauses name it without the package `time`, where the interface is. | Named after the interface, `hla.rti1516_2025.time.LogicalTimeFactory`. | The service loader that `LogicalTimeFactoryFactory` of the standard uses only reads that name. | [`theSymbolicNamesFindTheFactories`](../src/test/java/org/microrti/internal/time/TimeFactoryLookupTest.java) |
| 12.11.6.24.1 | Another library on the class path registers a factory under one of the standard names. | A federation execution always gets the factory of this library. | Its times are those the native library encodes and the RTI expects; the first factory found is not. | [`aFactoryOfAnotherLibraryRegisteredFirstIsNotTaken`](../src/test/java/org/microrti/internal/JoinTimeFactoryTest.java) |

### Encoding helpers (12.11.4.2, 1516.2 4.14)

The octets are those of the Rust crates of MicroRTI, whose choices are in the section on the encoding of
data of the [conformance page of MicroRTI](https://github.com/microrti/microrti/blob/main/docs/CONFORMANCE.md).
The rows below are what the Java interfaces add.

| Clause | Question left open | Choice | Why | Test |
| --- | --- | --- | --- | --- |
| 1516.2 4.14 | The octets of every datatype, where 4.14 leaves room (padding received, extendable variant records, hostile counts). | Those of the Rust crates of MicroRTI, value for value. | One library, one encoding, whatever the language of the federate. | [`everyVectorHasACounterpartAndEveryCounterpartAVector`](../src/test/java/org/microrti/internal/encoding/CrossVectorsTest.java), [`everyVectorChangedOrCutIsDecodedOrRefused`](../src/test/java/org/microrti/internal/encoding/CrossVectorsTest.java) |
| 1516.2 4.14.10.2, 12.11.4.2 | An enumerator that selects no alternative: the interface has no method for it. | `setVariant` with a null value: the record is then the discriminant alone, and `getValue` fails. | Without it a record with such an enumerator could not be written at all. | [`anEnumeratorWithoutAlternativeIsTheDiscriminantAlone`](../src/test/java/org/microrti/internal/encoding/VariantRecordTest.java) |
| 1516.2 4.14.8, 4.14.10.2 | `HLAother`, which selects the alternative of the enumerators not listed: the interface has no method for it. | Not supported. A decoded discriminant without association is refused by `HLAvariantRecord`; `HLAextendableVariantRecord` keeps its octets and passes them on. | The extendable record states the length of what it skips; the plain record does not. | [`aDiscriminantWithoutVariantIsRefusedWhenDecoding`](../src/test/java/org/microrti/internal/encoding/VariantRecordTest.java), [`anAlternativeThatIsNotKnownIsSkipped`](../src/test/java/org/microrti/internal/encoding/ExtendableVariantRecordTest.java), [`octetsReceivedForAnEnumeratorWithoutAlternativeArePassedOn`](../src/test/java/org/microrti/internal/encoding/ExtendableVariantRecordTest.java) |
| 12.11.4.2 | `setVariant` and `setDiscriminant`: which one selects the variant, and how discriminants are compared. | `setVariant` associates without changing the active discriminant, `setDiscriminant` changes it; discriminants are compared by their octets, copied when the association is made. | The clause names the two methods for the two roles; an element given to `setVariant` may change afterwards. | [`theActiveDiscriminantAndItsValue`](../src/test/java/org/microrti/internal/encoding/VariantRecordTest.java), [`aDiscriminantElementMayBeReusedToGiveSeveralVariants`](../src/test/java/org/microrti/internal/encoding/VariantRecordTest.java) |
| 12.11.4.2, clause 11 | The helpers of handles and logical times: what they hold without a value, and who decodes them. | As in the MIM, an element count and the octets of the value; no value is the empty array, both ways. The value is decoded by the factory of the `RTIambassador` the element was made with, which must have joined; a value whose length is not the count is refused. | The MIM writes an undefined time so; the encoded form of a handle or a time does not say which RTI or time implementation made it. | [`eachHandleElementIsACountAndTheEncodedHandle`](../src/test/java/org/microrti/internal/encoding/HandleAndTimeElementsTest.java), [`anElementWithoutValueIsTheEmptyArray`](../src/test/java/org/microrti/internal/encoding/HandleAndTimeElementsTest.java), [`aHandleThatDoesNotTakeTheAnnouncedOctetsIsRefused`](../src/test/java/org/microrti/internal/encoding/HandleAndTimeElementsTest.java), [`anElementDecodesOnlyWithAnAmbassadorThatHasJoined`](../src/test/java/org/microrti/EncodingIntegrationTest.java) |
| 12.11.4.2 | What `decode(byte[])` does with octets after the value, where `encode()` leaves its position, what `encode(ByteWrapper)` leaves behind when it fails, where alignment counts from. | Octets after the value are ignored; `encode()` gives a wrapper of exactly the encoding, positioned at its start; a failed `encode(ByteWrapper)` writes nothing; padding counts from the origin of the wrapper. | The interfaces say none of it; these are the answers that let elements be nested and reused. | [`theExampleOfTheClause`](../src/test/java/org/microrti/internal/encoding/FixedRecordTest.java), [`aRecordThatCannotBeEncodedLeavesTheWrapperAsItWas`](../src/test/java/org/microrti/internal/encoding/FixedRecordTest.java), [`alignmentCountsFromTheOriginOfTheWrapper`](../src/test/java/org/microrti/internal/encoding/SimpleElementsTest.java) |
| 1516.2 4.14.4, 4.14.5 | Values a Java type can hold and the datatype cannot: a character above 0x7F in `HLAASCIIstring`, half a surrogate pair in `HLAunicodeString`, a number other than 0 and 1 in `HLAboolean`. | Refused: by `setValue` and the factory for the strings, when decoding for all three. `HLAASCIIchar` carries any octet unchecked; floats keep their bit pattern, NaN payload included. | A string holds valid text on both sides; a Java `boolean` has no third value. | [`aCharacterThatIsNotAsciiIsRefusedWhereItIsGiven`](../src/test/java/org/microrti/internal/encoding/StringsTest.java), [`anOctetThatIsNotAsciiIsRefusedWhenDecoding`](../src/test/java/org/microrti/internal/encoding/StringsTest.java), [`halfASurrogatePairIsRefusedBothWays`](../src/test/java/org/microrti/internal/encoding/StringsTest.java), [`aNumberThatIsNoBooleanIsRefused`](../src/test/java/org/microrti/internal/encoding/SimpleElementsTest.java), [`charactersAndBytes`](../src/test/java/org/microrti/internal/encoding/SimpleElementsTest.java), [`floatsOfSixtyFourBits`](../src/test/java/org/microrti/internal/encoding/SimpleElementsTest.java) |
| 12.11.4.2, 12.11.7 | Whether `HLAopaqueData` keeps the array it is given and gives out its own: 12.11.7 has the callee copy what it keeps, for the methods of the ambassadors. | Copied when it is set and when it is read. | The caller may change its array afterwards. | [`opaqueDataKeepsItsOwnOctets`](../src/test/java/org/microrti/internal/encoding/OpaqueDataAndArraysTest.java) |
| 12.11.4.2 | A variable array made without a factory, given more elements to decode than it has. | It decodes into the elements it has, drops those beyond the count, and refuses a larger count. | Without a factory it cannot make elements. | [`anArrayWithoutFactoryDecodesOnlyIntoItsElements`](../src/test/java/org/microrti/internal/encoding/OpaqueDataAndArraysTest.java) |
| 12.11.4.2 | An element of another implementation inside a record or an array: the clause lets any element be a part. | The container pads it to its octet boundary in case it does not align itself, and refuses one that writes beyond its length. | Its octets then follow the layout of 4.14.10. | [`aRecordAlignsElementsOfAnotherImplementation`](../src/test/java/org/microrti/internal/encoding/FixedRecordTest.java), [`anElementOfAnotherImplementationThatOverrunsIsRefused`](../src/test/java/org/microrti/internal/encoding/FixedRecordTest.java) |

## Exceptions that cannot occur

| Exception | Services | Why it cannot occur | Test |
| --- | --- | --- | --- |
| `InvalidOrderType`, `InvalidServiceGroup` | 10.18, 10.29 | A Java enumeration holds only valid values, and a null argument is a `NullPointerException`. | [`aNullArgumentIsRefusedByNameBeforeAnythingIsSentUnlessItIsATagOrATime`](../src/test/java/org/microrti/internal/ServiceReflectionTest.java) |
| `UnsupportedCallbackModel` | 4.2 | Raised for a null callback model only: the library supports both models. | [`aMissingCallbackModelComesBeforeAlreadyConnected`](../src/test/java/org/microrti/PrecedenceTest.java) |
| `CouldNotCreateLogicalTimeFactory` (Join) | 4.11 | With MicroRTI: a federation execution has one of the two standardized time types, which the library has, because Create refuses any other name. With another RTI it occurs when the class path has no `LogicalTimeFactory` of the name the RTI gives (see the limits). | [`anImplementationNobodyProvidesIsRefusedAndTheJoinUndone`](../src/test/java/org/microrti/internal/FederateTimeFactoryTest.java) |

## Known deviations

| Clause | What the text asks | What the library does, and why | Test |
| --- | --- | --- | --- |
| 4.5.5, 4.11.5, 1.6 | An exception listed later wins: `FederationExecutionAlreadyExists` and `Unauthorized` over `CouldNotOpenFOM` in Create, `SaveInProgress`, `RestoreInProgress`, `FederateAlreadyExecutionMember` and `Unauthorized` over it in Join. | A module file of the federate that cannot be opened or read is reported before anything is sent, so ahead of those exceptions, which only the RTI can know. The file has to be read to be sent. `NotConnected` and `CallNotAllowedFromWithinCallback` do come first. | [`aDesignatorWithAOneLetterSchemeIsAPathAndAUrlIsLeftToTheRti`](../src/test/java/org/microrti/internal/TypesTest.java) (nothing is sent) |
| 12.11.3.2 | An RTI implementation provides the predefined authorizer `HLAauthorizer`, registered as a service. | The library registers no authorizer: the RTI it connects to authorizes the credentials the federate presents (MicroRTI: `HLAplainTextPassword`, see its page). | [`theRtiAuthorizesAndTheLibraryRegistersNoAuthorizer`](../src/test/java/org/microrti/ConnectionTest.java) |

## Inconsistencies noticed in the standard

Editorial points, without effect on the behaviour above, noted so that nobody has to find them again:

* The Java API comments Federation Not Restored as 4.29; the text, and the C++ API, place it in 4.32.
* 12.11.2 and 12.11.6.24.1 name the provider configuration file of the time factories without the package
  `time` of the interface (see the choices on logical times).
* 12.11.6.24.3 shows a method `getLogicalTimeFactories()`; the class the standard provides has
  `getAvailableLogicalTimeFactories()`.
* 12.4.1 and 12.4.2 name the classes `HLAInteger64Time`, `HLAInteger64TimeInterval`, `HLAFloat64TimeInterval`
  and interval factories; the Java API has `HLAinteger64Interval`, `HLAfloat64Interval` and one factory per
  time type.
* 12.11 bases the Java API on Java 11; 12.11.6 assumes Java 5 and speaks of the Java 2 Collections framework.
* 12.11.6.7 lists sets of handles for four kinds of handles; the Java API also has `InteractionClassHandleSet`.
* For the registration of the predefined authorizer factory, 12.11.3.2 points to 12.11.6.24.1, which
  registers time factories; authorizers are registered by 12.11.3.1.
* Table 22 of 12.11.4.2 gives `byte[]` as the Java type of the helpers of handles and logical times, whose
  interfaces carry handles and times; it names `HLAbyte` as the helper of `HLAlogicalTimeInterval`, and
  spells `HLAASCIIstring` with a capital S.
* 12.11.6.24 describes the `hashCode()` of `LogicalTimeInterval` in terms of `LogicalTime` instances.
* 12.11.6.3 gives the example of `name()` as a C++ wide string literal.
* 10.26 and 10.27 list a save and a restore in progress among their exceptions, not among their
  preconditions.

## How this page is kept true

* [`ConformancePageTest`](../src/test/java/org/microrti/ConformancePageTest.java) reads this page: every test it
  links must be a test method, not disabled, of the class of the linked file; every row of the tables of
  choices, exceptions and deviations must cite one; the other links of the page must lead somewhere, and
  the README must link here.
* A change that settles one of these points differently changes its test, and so this page. The tests of
  the known deviations fail when a deviation is corrected.
* The [`README`](../README.md) says what the standard leaves to the library in short; the conformance page
  of MicroRTI says what the RTI does.
