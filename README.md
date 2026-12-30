# MicroRTI for Java

A federate client for HLA 4 in Java: the standard Java API of IEEE Std 1516.1-2025, package
`hla.rti1516_2025`, on top of the Rust client of [MicroRTI](https://github.com/microrti/microrti) through
the Java Native Interface. A federate written against the standard API only changes its library.

* **every service** of `RTIambassador` (clauses 4 to 10) and every callback of `FederateAmbassador`,
  generated from the Federate Protocol definition files of the standard, each service with exactly the
  exceptions of its signature;
* **the logical times** `HLAinteger64Time` and `HLAfloat64Time`, found by `LogicalTimeFactoryFactory`, and
  **the encoding helpers** of `hla.rti1516_2025.encoding`, given by `RtiFactory.getEncoderFactory()`: both
  are compared octet for octet with the Rust crates of MicroRTI; and **the logical time implementations of
  the federate**, a `LogicalTimeFactory` registered as a service, for an RTI whose federation executions
  use one;
* **any HLA 4 RTI** that speaks the Federate Protocol (12.13), over TCP, TLS, WebSocket or secure
  WebSocket;
* **an RTI inside the process** (`org.microrti.EmbeddedRti`, or the RTI address `embedded:`) for tests,
  demonstrations and simulation campaigns: federates talk to each other without any server;
* both **callback models**, `HLA_EVOKED` and `HLA_IMMEDIATE`;
* **no Java dependency**: the jar holds the API of the standard, this library and its native library.

The library is found by `RtiFactoryFactory` under the name `MicroRTI`. It needs Java 11 or newer.

## Status

Version 0.1.4, on Maven Central as `org.microrti:microrti`, on top of the Rust crates 0.8.3 of MicroRTI. The
published jar holds the native library of eight platforms (see [Building](#building)); a build from this
repository puts the native library of the machine that builds into the jar.

With Maven:

```xml
<dependency>
  <groupId>org.microrti</groupId>
  <artifactId>microrti</artifactId>
  <version>0.1.4</version>
</dependency>
```

With Gradle: `implementation("org.microrti:microrti:0.1.4")`. Nothing else is needed: no Rust, no other
Java library.

## A first federation

Two federates share a federation execution on the RTI inside the process; one sends an interaction, the
other receives it. The program is [`examples/hello/Hello.java`](examples/hello/Hello.java) and runs as it
is:

```sh
./mvnw -q package -DskipTests
java -cp target/microrti-0.1.5-SNAPSHOT.jar examples/hello/Hello.java
```

Its heart, with the standard API alone:

```java
RtiFactory factory = RtiFactoryFactory.getRtiFactory("MicroRTI");
RtiConfiguration embedded = RtiConfiguration.createConfiguration().withRtiAddress("embedded:");
RTIambassador speaker = factory.getRtiAmbassador();
RTIambassador listener = factory.getRtiAmbassador();
speaker.connect(new NullFederateAmbassador(), CallbackModel.HLA_EVOKED, embedded);
listener.connect(heard, CallbackModel.HLA_EVOKED, embedded);

speaker.createFederationExecution("Hello", fom.toString());
speaker.joinFederationExecution("speaker", "example", "Hello");
listener.joinFederationExecution("listener", "example", "Hello");

InteractionClassHandle greeting = speaker.getInteractionClassHandle("Greeting");
ParameterHandle text = speaker.getParameterHandle(greeting, "Text");
speaker.publishInteractionClass(greeting);
listener.subscribeInteractionClass(greeting);

ParameterHandleValueMap values = speaker.getParameterHandleValueMapFactory().create(1);
values.put(text, "hello, federation".getBytes(StandardCharsets.UTF_8));
speaker.sendInteraction(greeting, values, new byte[0]);

while (!heard.greeted) {
   listener.evokeCallback(1.0);   // HLA_EVOKED: the callbacks are delivered here, on this thread
}
```

[`examples/chat/Chat.java`](examples/chat/Chat.java) is a chat room on a federation execution; it encodes its
values with the encoding helpers and shares its room with the `chat` federates of MicroRTI in other
languages:

```sh
microrti --listen tcp://127.0.0.1:15164                        # an RTI, in another terminal
java -cp target/microrti-0.1.5-SNAPSHOT.jar examples/chat/Chat.java --name alice --rti tcp://127.0.0.1:15164
```

## Reaching an RTI

The RTI address of the `RtiConfiguration` given to Connect selects the RTI:

| RTI address | RTI |
| --- | --- |
| `tcp://host:port`, `host:port`, `host` | an HLA 4 RTI over the Federate Protocol on TCP |
| `tls://host:port` | the same over TLS 1.3 |
| `ws://host:port/path`, `wss://host:port/path` | the same over WebSocket and secure WebSocket |
| `embedded:` | the RTI inside this process, created the first time it is named |
| a scheme given to `EmbeddedRti.register` | that embedded RTI |

The additional settings of the configuration take the settings of the Federate Protocol (`FED_TIMEOUT_CONNECT`
and the others) and of TLS (`TLS_TRUST_ANCHORS`...); the `ConfigurationResult` tells what was done with them.
Connect without a configuration reaches the default address, `tcp://localhost:15164`.

`EmbeddedRti` gives more control over an RTI inside the process: a password, the period of its wall-clock
work, an address scheme of its own (`register`, `unregister`), and which FOM modules named by URL it reads.

```java
try (EmbeddedRti rti = EmbeddedRti.builder().password("open sesame").build()) {
   RTIambassador ambassador = rti.ambassador();
   ambassador.connect(federateAmbassador, CallbackModel.HLA_IMMEDIATE, new HLAplainTextPassword("open sesame"));
}
```

## What the standard leaves to the library

The main choices, in short. Every choice with its clause, its reason and the test that proves it, the limits,
the known deviations and the inconsistencies of the Java API noticed on the way are in
[`docs/CONFORMANCE.md`](docs/CONFORMANCE.md).

* **FOM module designators.** The strings given to Create and Join Federation Execution are file paths or
  URIs (12.11.5.1). A path, a `file:` URI and a `jar:` URL (a resource of the class path) name a file of
  the federate: the library reads it and sends its content, which every RTI accepts; a ZIP archive is sent
  as a compressed module. Any other URL (`http:`, `https:`) is sent as it is and read by the RTI, on its
  own host, if it reads URLs of that scheme. The standard does not say whose file a `file:` URI names when
  the federate and the RTI are on different machines; here it is the federate's.
* **Callback threads.** With `HLA_EVOKED`, callbacks run on the thread that invokes Evoke Callback or Evoke
  Multiple Callbacks. With `HLA_IMMEDIATE`, they run on a daemon thread of the ambassador, one per
  connection. Callbacks of one federate never run concurrently, and a callback may invoke any service but
  the six of 12.8. A federate ambassador given to several RTI ambassadors is called by one of them at a
  time. An exception thrown by a callback is reported to the RTI as `FederateInternalError`
  and logged (`System.Logger` `org.microrti`); it does not stop the delivery. A virtual thread that evokes
  keeps the thread that carries it until the evoke returns, callbacks included: as many of them as there are
  processors leave none to the other virtual threads meanwhile.
* **Null arguments.** A null user-supplied tag is the empty tag, as federates written for other libraries
  expect. A null logical time or lookahead, like one of the other time implementation, is no time of the
  federation execution: the RTI refuses it with `InvalidLogicalTime` or `InvalidLookahead`, or with an
  exception listed after these in the signature when one applies (1.6), such as the state of the federate.
  A null resign action given to Resign Federation Execution raises `InvalidResignAction`, and a null
  callback model given to Connect `UnsupportedCallbackModel`, unless `NotConnected`,
  `FederateNotExecutionMember` or `AlreadyConnected` applies, which is listed after them. Any other null
  argument of a service, the resign action of Set Automatic Resign Directive included, is a
  `NullPointerException` that names it. Tags delivered by callbacks are never null.
* **Conveyed regions** (9.1.7) are region handles the library makes from the ranges the Federate Protocol
  carries; they answer Get Dimension Handle Set and Get Range Bounds and nothing else. Each answer asks the
  RTI whether a save or a restore is in progress, which these services refuse.
* **Logical time implementations.** A federation execution uses the logical time implementation named at
  its creation (4.1.5). For `HLAinteger64Time` and `HLAfloat64Time`, Join takes the factories of this library,
  whatever else the class path registers under these names. For any other name, Join takes the
  `LogicalTimeFactory` that `LogicalTimeFactoryFactory` finds under it: a service
  (`META-INF/services/hla.rti1516_2025.time.LogicalTimeFactory`) of the federate's jar, looked up with the
  context class loader of the thread that joins (a service entry that cannot be loaded is passed over), once
  per name and ambassador. Its times are sent as it encodes them (12.13.3.3 f); a value of `HLAinteger64Time`
  or `HLAfloat64Time` is not one of them. The times of a callback are decoded with the implementation the
  Rust client names with it: that of the membership current when the callback was received, also after a
  resignation or a new Join; a callback received while a Join is in flight belongs to that Join (the Rust
  documentation of `callback_time_implementation_name` gives the limits). Without such a factory on the
  class path, Join resigns at once and raises `CouldNotCreateLogicalTimeFactory`, whose cause is the failure
  of the lookup if there was one. The empty name, which the Federate Protocol does not allow in the result of
  Join, is `HLAfloat64Time` (4.5.1 d). The RTI `microrti` itself creates federation executions of the two
  standard implementations only; another RTI may create one of the federate's.
* **Logical times.** The encoded form and the arithmetic are those of the Rust client of MicroRTI, with one
  difference: an interval plus or minus an interval that is not zero is never the same interval, as the
  comment of `LogicalTimeInterval` in the standard API asks, where the Rust client returns the rounded sum.
  `distance`, `makeTime(double)` and `makeInterval(double)` declare no exception in the standard API: a
  distance that does not fit and a NaN fail with an unchecked exception whose cause is the standard one.
* **Encoding helpers.** A handle element and a logical time element are, as in the MIM (clause 11), an array
  of octets that holds the encoded form of the value; an element without a value is the empty array. The
  value is decoded by the factory of the `RTIambassador` the element was made with, which must have joined
  a federation execution. `decode(byte[])` ignores the octets after the value. In a variant record,
  `setVariant` with a null value registers a discriminant without an alternative; there is no counterpart
  of `HLAother`, for which the interface has no method.
* **Extensions.** Every ambassador is an `org.microrti.MicroRtiAmbassador`: `close()` ends the connection
  without Disconnect, whatever the state of the federate, and `isConnected()` tells whether there is one.
  An ambassador that is no longer reachable is closed, except while it is connected in the model
  `HLA_IMMEDIATE`: keep a reference to an ambassador for as long as its federate must stay joined.
* **Stopping the virtual machine.** When the virtual machine stops (the end of `main` with only daemon
  threads left, `System.exit`, Ctrl-C), the library closes the connections still open: each RTI ends the
  session of the federate at once and resigns it with its Automatic Resign Directive (4.1.6), where an RTI
  of the Federate Protocol would otherwise keep the session, and the federate joined, for a reconnection
  (12.13). The library first waits up to 2 seconds for the connections to end, and stops waiting as soon as
  none is open: a shutdown hook of the federate that resigns with the action it chooses and disconnects in
  that time is not disturbed. It then closes all of them at the same time, in 2 seconds at most, also when
  `System.exit` was invoked inside a callback, which never returns.
  `-Dorg.microrti.exit.grace=<milliseconds>` changes the wait;
  `-Dorg.microrti.exit.close=false` (read when the first ambassador is made) registers no hook at all, which
  also leaves the class loader of the library free in an application server. A process that is killed runs
  no hook: its RTI keeps its sessions until they time out.

## Limits

* A thread waiting in Evoke Callback is not woken by `Thread.interrupt()`; give the wait a bound.
* Two threads that evoke callbacks of one ambassador at once take turns: the second waits for the first to
  return, even with a minimum time of zero.
* Disconnect, `close()` and Disable Callbacks return once the callback in progress on another thread has
  returned. When that callback waits for the caller, directly or through others (two callbacks that close
  each other's ambassador), they return while it is still in progress; no other callback follows it. In such
  a circle an Evoke service returns `false` at once, and Connect fails with `RTIinternalError`. A Connect
  that another thread has in progress on the ambassador is not waited for there either: it fails with
  `ConnectionFailed` when the end comes while it opens the connection. A circle through a callback that
  began after the call that waits for it, as when an ambassador has connected again meanwhile, is only taken
  for one after half a second.
* A service waits for the answer of the RTI without a time limit of its own.
* One decoded value has at most 65 536 array elements that take no octets, such as records without fields;
  an array made without a factory and without an element has the octet boundary of
  its count, 4, whatever its element type.
* Authorization is the RTI's: the library presents `Credentials` and has no `Authorizer` of its own.

## Building

A build needs a JDK 11 or newer and [Rust](https://rustup.rs/) 1.88 or newer; Maven comes with the wrapper.

```sh
./mvnw verify
```

compiles the native library (`native/`, with `cargo build --release --locked`, on the crates
`microrti-client` and `microrti-proto` of crates.io that `native/Cargo.toml` names), puts it into the
classes as `org/microrti/native/<os>-<arch>/`, and runs the tests. The network tests and the test of the chat
example with the Rust federate need the `microrti` and `chat` binaries of MicroRTI: they are taken from the
environment variables `MICRORTI_BIN` and `MICRORTI_CHAT_BIN`, or from a checkout of the MicroRTI repository
built next to this one, and skipped otherwise.

* `-Dmicrorti.native.prebuilt=<directory>` does not run cargo and takes the libraries of the directory
  instead, one subdirectory per platform: `linux-x86_64`, `linux-aarch64` (glibc), `linux-musl-x86_64`,
  `linux-musl-aarch64` (musl), `macos-x86_64`, `macos-aarch64`, `windows-x86_64`, `windows-aarch64`. This
  is how the jar for every platform is made.
* At run time, `-Dorg.microrti.native.path=<file>` loads that library file instead of the one in the jar,
  and `-Dorg.microrti.native.directory=<directory>` chooses where the library of the jar is copied to
  before it is loaded (by default the directory of temporary files).
* On a Linux whose C library is musl (Alpine Linux), the loader takes the library of `linux-musl-<arch>`,
  which needs `libgcc_s.so.1` (`apk add libgcc`; the loader says so when it is missing). A build from
  source there needs `RUSTFLAGS="-C target-feature=-crt-static"` (cargo makes no shared library for musl
  otherwise) and puts its library under `linux-<arch>`: name it with `-Dorg.microrti.native.path`.
* `./mvnw verify -Prelease -Dgpg.skip` also makes the sources and javadoc jars that Maven Central asks for.
* To build on a checkout of the MicroRTI crates instead of crates.io (a version not published yet), name
  its crates `microrti-*` in a `[patch.crates-io]` table of `.cargo/config.toml`, which git ignores, and run
  `cargo update -p microrti-client -p microrti-proto` in `native/` first; the `Cargo.lock` this gives names
  them by path and is never committed.

The continuous integration (`.github/workflows/ci.yml`) runs the generator check, `cargo fmt`, clippy and
the minimum Rust version, then `./mvnw verify` on Linux, macOS and Windows, each on x86-64 and ARM64, with
Java 11 and Java 25. Its network tests use the `microrti` server of the MicroRTI release it names; after
the tests, the first federation runs from the jar alone (`.github/try-jar.sh`). On Linux, the jar it builds
also runs the interoperability scenario of MicroRTI, a federate written against the standard Java API
that is kept in the MicroRTI repository (`.github/interop.sh`).

The release workflow (`.github/workflows/release.yml`) builds the library of each of the eight platforms
on that platform (Linux in the images of the Python wheels: glibc 2.28 and newer, musl 1.2), puts them all
into one jar, and tries that jar with nothing but a JDK on every system, on AlmaLinux 8 and on Alpine
Linux; the test suite runs on each of the eight libraries taken out of the jar, on its platform, which is
why each library also holds the scripted link the tests play the RTI on (about 3 % of its size, nothing of
the public API). How a version is made and sent to Maven Central: [`docs/RELEASING.md`](docs/RELEASING.md).

Most of the code under `org/microrti/internal` is generated by `tools/gen_java.py` from `proto/` and the
Java API; see [`AGENTS.md`](AGENTS.md).

## Licence

Apache-2.0, see [`LICENSE`](LICENSE). The Java API in `src/main/java/hla/` and the files of `proto/` are
IEEE material, reprinted with permission from IEEE 1516.1(TM)-2025 (see [`NOTICE`](NOTICE)).
