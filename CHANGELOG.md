# Changelog

All notable changes to this project are documented in this file. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project follows
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [0.1.5] - 2026-12-30

### Changed

- On top of the Rust crates 0.8.4 of MicroRTI (they were 0.8.3); the CI tests against the server of that release.
  A federate needs no change.

## [0.1.4] - 2026-12-29

### Changed

- On top of the Rust crates 0.8.3 of MicroRTI (they were 0.8.1); the CI tests against the server of that release.
- Over the network, `evokeCallback` and `evokeMultipleCallbacks` no longer wait a millisecond or two more than asked,
  which limited a federate of the model `HLA_EVOKED` to less than a thousand callbacks a second. A minimum time of zero
  now returns at once when nothing is there: a loop that relied on that wait to leave the processor alone has to give a
  minimum time.
- On the RTI inside the process, registering, updating and deleting object instances no longer takes a time
  proportional to the number of instances of the federation execution, and the memory kept about a federate no longer
  grows with the instances that were deleted.

### Fixed

- `HLAvariableArray` and `HLAfixedArray` of variant records could give or read wrong octets without an exception
  when their first element, or the element their `DataElementFactory` makes, did not have every variant of the
  datatype. In a record, such an array could be decoded as empty. The array now puts together what its elements
  and its factory say, and its octets are those of the datatype as soon as one of them has every variant.
- An array whose factory makes an `HLAvariantRecord` without variants, and that has no element with one, is
  refused with `EncoderException` or `DecoderException` behind another field of a record: nothing tells where it
  starts. **A federate that sends or receives such an array, an empty one for example, must now give the record of
  its factory every variant, with `setVariant`**;
  the octets were right only if no alternative has an octet boundary above 4 (that of an `HLAfloat64BE` is 8).
- An array whose elements cannot be of one datatype is refused.
- Two callbacks in progress that ended the connection of each other's ambassador, or disabled or evoked each
  other's callbacks, waited for each other for ever; so did three or more in a circle, or two of them and a
  thread that was ending one of these connections. The operation that would close the circle no longer waits.
- `System.exit` invoked inside a callback left the federates of the other connections joined on an RTI of the
  network: the library waited for that callback, which never returns, before it closed them. It now closes all
  the connections at the same time, in 2 seconds at most.
- An RTI ambassador whose connection in the model `HLA_IMMEDIATE` was lost, and that connected again before its
  federate was told (the callbacks were disabled, or one was in progress, or a first Connect had failed),
  could receive the first callbacks of the new connection on the thread of the old one. In the model
  `HLA_EVOKED`, callbacks thus came that the federate had not evoked.
- On Java 21 and later, a program could stop for ever when a virtual thread ended a connection while callbacks
  on virtual threads were ending the same one, if these callbacks were as many as the threads that carry the
  virtual threads: by default one per processor, so a single callback in a container with one processor.
- An `EmbeddedRti` that the federate had registered for the scheme `embedded` was replaced by the RTI the
  process shares the first time a Connect named `embedded:` or `EmbeddedRti.shared()` was called.
- `disconnect` and the end of a connection no longer wait for an Evoke that another thread began at the same moment
  and that finds no connection: they lasted as long as its minimum time.
- Over the network on Windows, Connect and the reconnection after a lost connection try again when the system answers
  that it has no local port (error 10055), which it does now and then with thousands of ports free.

## [0.1.3] - 2026-12-24

### Changed

- On top of the Rust crates 0.8.1 of MicroRTI (they were 0.8.0); the CI tests against the server of that
  release.
- The refusal of the element count of an `HLAvariableArray` also names the limit of 65 536 elements without
  octets.
- `SECURITY.md` says how to report a vulnerability privately.

### Fixed

- A thread that evoked the callbacks of an RTI ambassador in a loop could keep every other thread that evoked
  the same one, or disconnected it, waiting for as long as the loop lasted. They now take turns.

## [0.1.2] - 2026-12-23

### Changed

- On top of the Rust crates 0.8.0 of MicroRTI (they were 0.7.2), whose changelog says more; the CI tests against the server of that release.
- `HLAvariableArray`: elements that take no octets (records without fields, for example) decode on the count
  alone, as IEEE 1516.2 4.14.10.5 allows, instead of only while as many octets followed it. One decoded value
  has at most 65 536 such elements, those of fixed arrays, nested arrays and extendable variant records
  included, as in the Rust crates; more is a `DecoderException`.

### Fixed

- A federate ambassador given to several RTI ambassadors is no longer called by two of them at once (12.8):
  their callbacks take turns. A callback that waits for a callback of the same instance on another
  connection, other than by a service of the library, now waits for ever.
- Set Range Bounds with a bound outside 0 to 2^32 - 1 is refused by the RTI, so that an exception with
  precedence over `InvalidRangeBound`, such as `FederateNotExecutionMember` or `InvalidRegion`, is the one
  raised (10.28.5, 1.6).
- Get Dimension Handle Set and Get Range Bounds of a conveyed region raise `SaveInProgress` and
  `RestoreInProgress` during a save and a restore (10.26, 10.27). Each now costs an exchange with the RTI.
- `examples/chat/Chat.java`: a participant who left at the same moment as the last other one ended with
  `FederationExecutionDoesNotExist` when that one destroyed the federation execution first.

## [0.1.1] - 2026-12-22

### Added

- The CI runs the interoperability scenario of MicroRTI (a federate written against the standard Java API)
  with the jar it has just built, against the MicroRTI server (`.github/interop.sh`).
- `docs/CONFORMANCE.md`: what the library claims and its limits, the choices it made where the standard or
  its Java API leave room, each with its clause, its reason and the test that proves it, its known
  deviations and the inconsistencies of the Java API noticed on the way. A test fails when the page cites a
  test that no longer exists.
- Logical time implementations of the federate (IEEE Std 1516.1-2025, 4.1.5): Join takes a federation
  execution whose implementation is neither `HLAinteger64Time` nor `HLAfloat64Time` when the class path has
  a `LogicalTimeFactory` of that name (a service of the context class loader; an entry that cannot be
  loaded is passed over), found once per name; its times are sent as the factory encodes them, a value of
  `HLAinteger64Time` or `HLAfloat64Time` is not, and they are decoded with it. Without one, Join resigns
  and raises `CouldNotCreateLogicalTimeFactory`, as before, with the failure of the lookup as its cause.
  Needs `microrti-client` 0.7.2 (`RtiAmbassador::join_raw`).

### Changed

- The logical times of a callback are decoded with the implementation the Rust client names with that
  callback (`RtiAmbassador::callback_time_implementation_name`): the one of the membership current when the
  callback was received, also after a resignation and when the federate has joined again since; a callback
  received during a Join belongs to that Join. The callbacks no longer wait for the Java side of a Join in
  progress to know that implementation.
- A Join result with the empty logical time implementation name, which the Federate Protocol does not
  allow, is `HLAfloat64Time` of this library (the default of 4.5.1 d).
- A tag `vX.Y.Z` publishes the version on Maven Central without a person: the release workflow sends the
  tried and signed files to the Central Portal, which publishes them once validated (`docs/RELEASING.md`).
- The release workflow runs the test suite on the two libraries for musl too, in Alpine Linux containers;
  they were only tried with `Hello`. Each of the eight libraries of the jar now passes the suite on its
  platform before the jar is sent.

## [0.1.0] - 2026-12-21

The first version, for Java 11 or newer, on top of the Rust crates 0.7.1 of MicroRTI (`microrti-client`,
`microrti-proto`).

### Added

- The standard Java API of HLA 4 (IEEE Std 1516.1-2025, package `hla.rti1516_2025`): `RtiFactory` found by
  `RtiFactoryFactory` under the name `MicroRTI`, and an `RTIambassador` with every service of clauses 4 to
  10, each with exactly the exceptions of its signature.
- Every callback of `FederateAmbassador`, in the callback models `HLA_EVOKED` and `HLA_IMMEDIATE`. The
  callbacks of one federate never run concurrently; an exception thrown by a callback is reported to the
  RTI as `FederateInternalError`.
- The logical times `HLAinteger64Time` and `HLAfloat64Time`, found by `LogicalTimeFactoryFactory`. A
  federation execution always gets the factories of this library, whatever else the class path registers
  under the same names.
- The encoding helpers of the standard, every element of `hla.rti1516_2025.encoding`, given by
  `RtiFactory.getEncoderFactory()`.
- Connections to any HLA 4 RTI over the Federate Protocol: TCP, TLS, WebSocket and secure WebSocket,
  selected by the RTI address.
- `org.microrti.EmbeddedRti`: an RTI inside the process, reached by its ambassadors, by the RTI address
  `embedded:` or by an address scheme of its own (`register`, and `unregister`, after which the scheme no
  longer reaches the RTI nor keeps it alive); a password, the period of its wall-clock work and the policy
  for the FOM modules named by URL (`FomUrlPolicy`).
- `org.microrti.MicroRtiAmbassador`: `close()` and `isConnected()`, on every ambassador. An ambassador that
  is no longer reachable is closed, except while it is connected in the model `HLA_IMMEDIATE`; it is never
  closed while one of its services runs, a long Evoke included.
- The connections still open when the virtual machine stops are closed, after a grace period in which the
  shutdown hooks of the federate may still resign and disconnect (`org.microrti.exit.grace`,
  `org.microrti.exit.close`).
- A connection whose `HLA_IMMEDIATE` callback thread stops otherwise than with its end is closed: the RTI
  resigns the federate with its Automatic Resign Directive, and the next service raises `NotConnected`.
- FOM module designators: file paths, `file:` URIs and `jar:` URLs are read by the library, other URLs by
  the RTI. A jar of FOM modules is not kept open once its module is read.
- Null arguments: a null user-supplied tag is the empty tag; a null logical time or lookahead, like one of
  the other time implementation, goes to the RTI as no time, so that the exception follows the precedence
  of 1.6.
- The collections of the API check every element that enters them, whichever way it comes, and refuse
  one of another kind where 12.11.6.7 and 12.11.6.23 ask it; their `equals` never throws.
- One jar for eight platforms, with the native library of each: Linux x86-64 and ARM64 with glibc 2.28 or
  newer, or with musl (Alpine Linux, which needs `libgcc`), macOS ARM64 and x86-64, Windows x86-64 and
  ARM64. Nothing to compile: the loader copies the library of the platform out of the jar, to the
  directory of temporary files or to `-Dorg.microrti.native.directory`, or loads
  `-Dorg.microrti.native.path`. It says why a library cannot be loaded at every attempt, and a second class
  loader of the jar loads a copy of its own.
- A build from source puts the native library of the machine that builds into the jar;
  `-Dmicrorti.native.prebuilt` takes libraries built elsewhere, as the release does.
- No dependency at run time; `Automatic-Module-Name: org.microrti`; sources and javadoc jars.
- The examples `examples/hello` and `examples/chat`.
