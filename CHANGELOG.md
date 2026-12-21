# Changelog

All notable changes to this project are documented in this file. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project follows
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

The first version, on top of the MicroRTI Rust crates 0.7.1.

### Added

- The standard Java API of HLA 4 (IEEE Std 1516.1-2025, package `hla.rti1516_2025`): `RtiFactory` found by
  `RtiFactoryFactory` under the name `MicroRTI`, and an `RTIambassador` with every service of clauses 4 to
  10, each with exactly the exceptions of its signature.
- Every callback of `FederateAmbassador`, in the callback models `HLA_EVOKED` and `HLA_IMMEDIATE`.
- The logical times `HLAinteger64Time` and `HLAfloat64Time`, found by `LogicalTimeFactoryFactory`.
- The encoding helpers of the standard, every element of `hla.rti1516_2025.encoding`, given by
  `RtiFactory.getEncoderFactory()`.
- Connections to any HLA 4 RTI over the Federate Protocol: TCP, TLS, WebSocket and secure WebSocket,
  selected by the RTI address.
- `org.microrti.EmbeddedRti`: an RTI inside the process, reached by its ambassadors, by the RTI address
  `embedded:` or by an address scheme of its own; a password, the period of its wall-clock work and the
  policy for the FOM modules named by URL (`FomUrlPolicy`).
- `org.microrti.MicroRtiAmbassador`: `close()` and `isConnected()`, on every ambassador.
- `EmbeddedRti.unregister(scheme)`: the address scheme no longer reaches the RTI nor keeps it alive.
- The connections still open when the virtual machine stops are closed, after a grace period in which the
  shutdown hooks of the federate may still resign and disconnect (`org.microrti.exit.grace`,
  `org.microrti.exit.close`).
- FOM module designators: file paths, `file:` URIs and `jar:` URLs are read by the library, other URLs by
  the RTI.
- The native library for the platform that builds, loaded from the jar; a build can take libraries built
  elsewhere for a jar of several platforms.
- The examples `examples/hello` and `examples/chat`.
