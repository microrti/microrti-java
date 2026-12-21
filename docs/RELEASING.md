# Releasing MicroRTI for Java

A version of `org.microrti:microrti` is one jar that holds the native library of eight platforms, with its
sources jar, its javadoc jar and its POM, all signed, sent to Maven Central through the
[Central Portal](https://central.sonatype.com). Pushing the tag is the decision: the release workflow tries
everything, sends the files, and the Portal publishes them once it has validated them, with nobody to click.
A version published on Maven Central can never be changed or removed.

The jar runs with Java 11 or newer on:

| Platform | Directory in the jar | Needs |
| --- | --- | --- |
| Linux x86-64, ARM64 | `linux-x86_64`, `linux-aarch64` | glibc 2.28 or newer |
| Linux x86-64, ARM64 with musl (Alpine Linux) | `linux-musl-x86_64`, `linux-musl-aarch64` | musl 1.2 or newer, `libgcc` |
| macOS ARM64, x86-64 | `macos-aarch64`, `macos-x86_64` | macOS 11 (ARM64), 10.12 (x86-64) |
| Windows x86-64, ARM64 | `windows-x86_64`, `windows-aarch64` | Windows 10 or newer |

## Once: what the maintainer provides

1. The namespace `org.microrti`, verified on the Central Portal (done).
2. A user token of the Portal (*View Account*, *Generate User Token*): a user name and a password.
3. An OpenPGP signing key for the project (RSA 4096 is the safe choice), with a passphrase. Its public key
   goes to a key server that Central reads, for example `gpg --keyserver keyserver.ubuntu.com --send-keys
   <key id>`; Central rejects a signature whose key it cannot find. The private key is exported with
   `gpg --armor --export-secret-keys <key id>`.
4. In the settings of the GitHub repository, *Environments*: an environment named `maven-central`, created
   **before the first tag** (a tag that names an environment that does not exist creates it without any
   protection), with
   * *Deployment branches and tags*: selected tags, `v*` (no required reviewer: a tag publishes);
   * four **environment** secrets (not repository secrets): `MAVEN_CENTRAL_USERNAME` and
     `MAVEN_CENTRAL_PASSWORD` (the user token), `MAVEN_GPG_KEY` (the armored private key) and
     `MAVEN_GPG_PASSPHRASE`.

## Each version

A version is built on crates of MicroRTI that are on crates.io: those `native/Cargo.toml` names
(`microrti-client` and `microrti-proto`, 0.7.1 for 0.1.0) must be published first, and `Cargo.lock` takes
them from there, never from a path (`cargo update -p microrti-client -p microrti-proto` in `native/`, with
no `.cargo/config.toml` that redirects them). The CI checks it: `--locked` fails on a `Cargo.lock` that
does not match `native/Cargo.toml`, or that was made with such a redirection. Its network tests run
against the server and the `chat` federate of the MicroRTI release that `MICRORTI_REF` names in
`.github/workflows/ci.yml`, with the SHA-256 of the six server archives (from the `sha256.sum` of that
release; the job `interop` repeats the one of Linux x86-64): move them to the release of the crates when
it exists. `MICRORTI_INTEROP_REF` names the commit of MicroRTI whose interoperability scenario the job
`interop` runs with the jar; it follows `MICRORTI_REF` once that release has the client `microrti-java` in
its `interop/ci.sh`.

1. **Version.** In `pom.xml`, `<version>X.Y.Z</version>` without `-SNAPSHOT`; in `native/Cargo.toml`,
   `version = "X.Y.Z"`, then `cargo build` once in `native/` without `--locked` to update `Cargo.lock`. The
   README names the version in its commands and in *Status*.
2. **Changelog.** The section `## [Unreleased]` becomes `## [X.Y.Z] - YYYY-MM-DD`.
3. **Trial.** Push the commit on a branch: the CI must be green on every system, and the release workflow
   (it runs when the POM, `native/` or the loader change; on `main` it can also be started by hand from
   the *Actions* tab) must be green: it builds, tries and rehearses everything except the sending.
4. **Tag.** On `main`, `git tag -a vX.Y.Z -m "MicroRTI for Java X.Y.Z"` and push the tag.
5. **Workflow.** The release workflow checks that the tag, the POM and the crate have the same version and
   that the changelog has its section; builds the eight libraries; assembles the jar and runs the tests on
   it; tries it with a JDK alone on Linux, macOS and Windows (x86-64 and ARM64), on AlmaLinux 8 and on
   Alpine Linux; runs the test suite on the libraries taken out of it on each of those systems but
   AlmaLinux; rehearses the signed bundle with a throwaway key. If any of that fails, nothing is sent:
   fix, delete the tag and tag again.
6. **Sending.** The job *send the bundle to the Central Portal* rebuilds the jars, checks that they are the
   tried ones byte for byte, signs them with the key of the project and sends the bundle to the Portal. The
   POM sets `autoPublish` to true: the Portal publishes the deployment `microrti X.Y.Z` as soon as it has
   validated it. From then on the version is permanent.
7. **Publication.** Maven Central shows the version some minutes to some hours later
   (`https://repo1.maven.org/maven2/org/microrti/microrti/X.Y.Z/`).
8. **After.** `pom.xml` and `native/Cargo.toml` go to the next version (`X.Y.Z+1-SNAPSHOT` and
   `X.Y.Z+1`), the changelog gets a new `## [Unreleased]`.

## What the workflow proves before anything is sent

* Each library is built on its own platform; the libraries of Linux in the images of the Python wheels
  (`manylinux_2_28`, `musllinux_1_2`), which fixes the oldest glibc and musl they need.
* The jar holds exactly the eight libraries, and the test suite passes on the libraries taken out of it,
  each on its own platform: on Linux (glibc), macOS and Windows, x86-64 and ARM64, with Java 11 of the
  runners, and for the two libraries for musl in Alpine Linux containers (x86-64 and ARM64) with the Java 11
  of Alpine. Every test runs there but the 13 that need the `microrti` server and the `chat` federate (12
  of `NetworkTest`, one of `ExamplesTest`): the CI runs those on Linux (glibc), macOS and Windows, on
  libraries it builds itself, and nothing runs them on musl.
* The tests that play the RTI run on those libraries too. That is why the native library keeps the
  scripted link of the tests (`MockLink`, feature `test-util` of `microrti-client`, behind the native
  methods `mock*` of `org.microrti.internal.Native`): through it the tests drive every service with every
  exception of its signature, every callback, the failure of a callback reported to the RTI, a lost
  connection. It costs 3.4 % of a library (on macOS ARM64, 0.25 MB of 7.2 MB, 70 kB of 3.1 MB
  compressed, so about 0.5 MB of the jar) and seven package-private methods of an internal class, outside
  the documented API. A library built apart for those tests would leave them on a library that is not
  shipped.
* `examples/hello/Hello.java` runs with `java -cp microrti-X.Y.Z.jar` and nothing else (no Rust, no Maven),
  on Java 11 and 25, copying the library to the directory of temporary files and to a directory whose
  name has spaces and letters outside ASCII; in containers, on the JDKs of AlmaLinux 8 (glibc 2.28) and of
  Alpine Linux (musl), where it first checks that, without `libgcc`, the error names the package.
* The bundle has the POM and the three jars, each with its signature (checked) and its checksums, and its
  jars are the ones that were tried: the build is reproducible (the date of the entries is the date of the
  commit).
