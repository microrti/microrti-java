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

/// Makes the address scheme [`SHARED_SCHEME`] reach an RTI when nothing is registered for it: the
/// process-wide one, created the first time or registered again after `EmbeddedRti.unregister`.
pub fn reach_shared() {
    let id = shared();
    let registered = global_connectors().schemes().iter().any(|scheme| scheme == SHARED_SCHEME);
    if !registered && let Ok(rti) = EMBEDDED.get(id) {
        rti.register(SHARED_SCHEME);
    }
}

/// The number of the process-wide embedded RTI, created and registered for the address scheme
/// [`SHARED_SCHEME`] the first time it is asked for. It is never released.
pub fn shared() -> i64 {
    *SHARED.get_or_init(|| {
        let rti = EmbeddedRti::new(RtiConfig::default());
        rti.register(SHARED_SCHEME);
        EMBEDDED.insert(rti)
    })
}
