//! Native library of MicroRTI for Java: the JNI bridge between the Java classes of
//! `org.microrti.internal` and the MicroRTI federate client.
//!
//! What crosses the boundary is a scalar, a string or a serialized Federate Protocol message (Annex D of
//! IEEE Std 1516.1-2025). The functions are those of the Java class `org.microrti.internal.Native`, in
//! [`natives`]; nothing else is exported.
//!
//! * The RTI ambassador of the Rust client keeps the state of the connection: Connect, Disconnect, Join
//!   and Resign Federation Execution, Evoke Callback, Evoke Multiple Callbacks, Enable and Disable
//!   Callbacks go through its typed methods ([`ambassador`]).
//! * Every other service is a `CallRequest` the Java side has encoded: it goes through the raw call of the
//!   ambassador, which handles the connection as for a typed service.
//! * Callbacks reach the Java side as the `CallbackRequest` messages the RTI sent, not decoded.
//! * Callbacks are delivered inside Evoke Callback and Evoke Multiple Callbacks only, on the Java thread
//!   that invoked them: no thread of this library ever enters the Java virtual machine.
//! * What waits for a callback in progress never waits in a circle ([`waiting`]), and the end of the virtual
//!   machine closes the connections to the network all at once ([`link`]).
//! * A handle is a number of a [`registry`], never an address.
#![warn(missing_docs)]

mod ambassador;
mod embedded;
mod ending;
mod errors;
mod link;
pub mod natives;
mod registry;
mod waiting;
