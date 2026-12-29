//! The RTIs inside the process, by number.

use std::sync::OnceLock;

use microrti_client::embedded::{EmbeddedRti, RtiConfig};
use microrti_client::global_connectors;

use crate::registry::Registry;

/// The embedded RTIs the Java side holds.
pub static EMBEDDED: Registry<EmbeddedRti> = Registry::new("embedded RTI");

/// Address scheme of the embedded RTI every federate of the process can reach without creating it.
pub const SHARED_SCHEME: &str = "embedded";

static SHARED: OnceLock<i64> = OnceLock::new();

/// True for the number of the process-wide embedded RTI.
pub fn is_shared(id: i64) -> bool {
    SHARED.get() == Some(&id)
}

fn scheme_is_registered() -> bool {
    global_connectors().schemes().iter().any(|scheme| scheme == SHARED_SCHEME)
}

/// Makes the address scheme [`SHARED_SCHEME`] reach an RTI when nothing is registered for it: the
/// process-wide one, created the first time or registered again after `EmbeddedRti.unregister`.
pub fn reach_shared() {
    if !scheme_is_registered()
        && let Ok(rti) = EMBEDDED.get(shared())
    {
        rti.register(SHARED_SCHEME);
    }
}

/// The number of the process-wide embedded RTI, created the first time it is asked for, and registered then
/// for the address scheme [`SHARED_SCHEME`] unless the federate has registered another RTI for it. It is
/// never released.
pub fn shared() -> i64 {
    *SHARED.get_or_init(|| {
        let rti = EmbeddedRti::new(RtiConfig::default());
        if !scheme_is_registered() {
            rti.register(SHARED_SCHEME);
        }
        EMBEDDED.insert(rti)
    })
}
