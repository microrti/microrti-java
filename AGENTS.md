# Guidance for coding agents

This repository is developed with the help of AI coding agents, under human direction and review. This
file tells an agent what it needs before changing anything. Human contributors: the same rules apply.

## What this is

MicroRTI for Java: the standard Java API of HLA 4 (IEEE Std 1516.1-2025, package `hla.rti1516_2025`)
implemented on the Rust crate `microrti-client` of [MicroRTI](https://github.com/microrti/microrti) through
the Java Native Interface. The Rust client does the work and keeps the state of the connection; this
repository encodes and decodes the Federate Protocol messages in Java and carries callbacks into Java.

| Path | Role |
| --- | --- |
| `src/main/java/hla/` | the Java API of the standard, IEEE material: **never edited** |
| `proto/`, `tools/hla4_clauses.json` | inputs of the generator, copied from the MicroRTI repository |
| `native/` | the Rust crate `microrti-java` (cdylib): the native methods of `org.microrti.internal.Native`; `waiting.rs` knows who waits for whose callback, `link.rs` closes the connections at the end of the virtual machine |
| `src/main/java/org/microrti/` | the public additions: `EmbeddedRti`, `FomUrlPolicy`, `MicroRtiAmbassador` |
| `.../internal/AmbassadorBase.java` | everything with state: Connect, Disconnect, Join, Resign, callback delivery, release |
| `.../internal/RtiAmbassadorImpl.java`, `CallbackDispatcher.java`, `Enums.java`, `Exceptions.java`, `Handles.java`, `src/test/.../GeneratedTables.java` | **generated** by `tools/gen_java.py` |
| `.../internal/FederateGate.java` | one callback at a time in a federate ambassador that several RTI ambassadors share; an operation that waits for a callback leaves the gate first (`stepOut`) |
| `.../internal/Codec.java`, `Containers.java`, `ConveyedRegion.java`, `FomModules.java`, `Handle.java`, `wire/` | conversions, collections, module designators, the protobuf wire format |
| `.../internal/time/`, `.../internal/encoding/` | the logical times and the encoding helpers, in Java |
| `examples/` | programs a user runs from their source file; the tests run them too |
| `tools/rust-vectors/` | prints the cross vectors of the tests (`rust-vectors.txt`) with the Rust crates of MicroRTI; its `Cargo.toml` says how |

## Commands

```sh
python3 tools/gen_java.py                 # regenerate; `--check` only compares
(cd native && cargo fmt && cargo clippy --all-targets --locked -- -D warnings)
./mvnw -B verify                          # builds the native library, compiles, runs every test
./mvnw -B test -Dtest=CallbackTest        # one test class while iterating
```

All of them must pass before a change is proposed. Report the real `Tests run:` totals; never state that a
test passes without having run it. After a change of `native/Cargo.toml`, run `cargo build` once without
`--locked` and commit `Cargo.lock`.

## Rules that are easy to break

* **The boundary is bytes.** A native method takes and returns scalars, strings and serialized Federate
  Protocol messages; it never walks a Java object. A handle (`long`) is a number of a registry of the
  native library, never an address: an unknown or released number raises an exception.
* **Nothing panics, nothing is `unsafe`.** Every native method is declared with `native_method!` of the
  `jni` crate, which exports it and catches panics; an error leaves as the one Java exception
  `NativeException` (name of a standard exception and details). No `unwrap`, `expect` or `panic!` on
  anything that comes from Java or from the network.
* **No thread of the native library enters Java.** Callbacks are delivered inside Evoke Callback and Evoke
  Multiple Callbacks, on the Java thread that invoked them; the model `HLA_IMMEDIATE` is a Java daemon
  thread that evokes, through `Native.serve`, which serves the connection of that thread and no later one. The
  Rust client is always connected in its EVOKED model.
* **No Java exception crosses the native library.** `AmbassadorBase.deliver` catches everything and returns
  the failure as text; the Rust client reports it to the RTI as `FederateInternalError`.
* **The Rust client keeps the state.** Connect, Disconnect, Join, Resign, Evoke Callback, Evoke Multiple
  Callbacks, Enable and Disable Callbacks go through its typed methods; do not rebuild its state machine in
  Java. Every other service is a `CallRequest` exchanged by the raw call of the Rust client
  (`RtiAmbassador::call_raw`); callbacks arrive as the `CallbackRequest` messages the RTI sent
  (`RtiAmbassador::connect_raw`), each with the name of the logical time implementation of its times
  (`RtiAmbassador::callback_time_implementation_name`), which Java decodes them with. Join goes through
  `RtiAmbassador::join_raw`, which accepts any implementation: Java finds the factory, or resigns. Whether a
  thread is delivering a callback is the Rust client's to say (`Native.withinCallback`).
* **Nothing waits for a callback out of sight.** Whatever waits for the callback in progress of an ambassador,
  or for the turn of a thread that does (`AmbassadorBase.takeTurn`), is a `Wait` of `native/src/waiting.rs`,
  which is refused when it would close a circle. A `Wait` names what it waits for and says nothing when it does
  not wait: a circle that is none makes a `close()` return too early. The shutdown hook waits for no callback:
  one of them may be what stops the virtual machine.
* **A virtual thread that waits in the native library keeps its carrier.** What it waits for must not need
  one. A callback on a virtual thread never gives up its own; who has the turn outside a callback waits in the
  native library only, and joins a thread, takes a lock or enters a monitor once it has left the turn. Threads
  outside any callback wait for the turn in Java, all but one.
* **The native library holds no strong reference to a Java object.** The receiver of the callbacks is a
  weak reference: an ambassador nobody can reach is released by its `Cleaner`.
* **The conformance page follows the code.** `docs/CONFORMANCE.md` gives each choice made where the
  standard is silent, and each known deviation, with the test that proves it. A change that settles one
  differently changes its row and its test; a test of a known deviation fails when it is corrected.
* **Generated files are not edited by hand.** Change `tools/gen_java.py`, run it, commit the result.
  `GeneratedCodeTest` fails when a generated file is stale and when a service, a callback or an exception
  of the standard has no Java counterpart.
* **Every service raises exactly the exceptions of its signature.** An exception of the RTI the signature
  does not have becomes `RTIinternalError` naming it. `ServiceReflectionTest` checks every method.
* **No Java dependency at run time.** The protobuf wire format is the two classes of `internal/wire`.
* **Portable.** No assumption on paths, separators, `file:` URLs or line ends; the native library is
  loaded on Linux, macOS and Windows, x86-64 and ARM64 (`NativeLoader`).
* **The standard's prose is licensed.** Cite clause numbers ("see 8.8"); never paste text of the standard
  into code, comments, docs or tests. When the standard is silent or contradicts itself, say so where the
  choice is made.
* **Third-party material stays out.** Do not add files from another RTI product or another HLA client, and
  do not describe the internal behaviour of one.
* **Tests prove behaviour.** Drive real behaviour through the public API; each service gets its normal
  case and the exceptions it can raise. A test must fail when the code is wrong: prefer a positive witness
  to a bare "nothing happened". Never weaken or delete a test to get a green run. No fixed ports, no sleeps
  a loaded machine can stretch past a deadline.
* **The scripted link of the tests ships.** The release runs the whole suite on the libraries it puts into
  the jar, the tests that play the RTI through the natives `mock*` included: do not move `test-util` or
  those natives behind a feature, which would leave those tests on a library that is not shipped (what it
  costs: `docs/RELEASING.md`).
* **The dependency on MicroRTI is a crates.io version** in `native/Cargo.toml`. A local checkout is used
  through `.cargo/config.toml`, which is ignored by git; never commit a path dependency, nor the
  `Cargo.lock` such a redirection gives (`docs/RELEASING.md`).

## Tests

| Tests | What they drive |
| --- | --- |
| `internal/ServiceReflectionTest`, `CallbackTest`, `TypesTest`, `ContainersTest`, `JoinTimeFactoryTest`, `FederateTimeFactoryTest`, `FederateTimeLookupTest` | every service, exception and callback against the scripted link of the native library, where the test plays the RTI (the last two an RTI whose federation execution uses a time implementation of the federate, `testing/TickTimes`, `testing/SubclassTimes`) |
| `FederationTest`, `ConnectionTest`, `FomDesignatorTest`, `ThreadsTest`, `PrecedenceTest`, `LifecycleTest`, `internal/CircleTest` | federates of one process on an embedded RTI |
| `internal/ReleaseTest`, `ReachabilityTest`, `ShutdownTest` | release by the `Cleaner`, released numbers, an ambassador kept while a service runs, the exit of the virtual machine (in a child process) |
| `NetworkTest`, `ExamplesTest` | the real `microrti` server on every transport, the examples, the `chat` federate written in Rust |
| `ConformancePageTest` | `docs/CONFORMANCE.md`: every test it cites runs, every row of its choices, exceptions and deviations cites one |

The last row needs the binaries of MicroRTI (`MICRORTI_BIN`, `MICRORTI_CHAT_BIN`, or a checkout built next
to this repository) and is skipped without them. Run it after any change to `AmbassadorBase.java`, to
`native/` or to the examples.
