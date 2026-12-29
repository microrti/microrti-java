//! The RTIs inside the process, by number.

use std::collections::BTreeSet;
use std::sync::{Mutex, OnceLock, PoisonError};

use microrti_client::embedded::{EmbeddedRti, RtiConfig};
use microrti_client::global_connectors;

use crate::registry::Registry;

/// The embedded RTIs the Java side holds.
pub static EMBEDDED: Registry<EmbeddedRti> = Registry::new("embedded RTI");

/// Address scheme of the embedded RTI every federate of the process can reach without creating it.
pub const SHARED_SCHEME: &str = "embedded";

static SHARED: OnceLock<i64> = OnceLock::new();

/// The address schemes registered for an embedded RTI, in lower case.
static SCHEMES: Mutex<BTreeSet<String>> = Mutex::new(BTreeSet::new());

/// Makes an address scheme reach this RTI, process-wide.
pub fn register(rti: &EmbeddedRti, scheme: &str) {
    SCHEMES.lock().unwrap_or_else(PoisonError::into_inner).insert(scheme.to_ascii_lowercase());
    rti.register(scheme);
}

/// Removes an address scheme that leads to this RTI; returns whether it did.
pub fn unregister(rti: &EmbeddedRti, scheme: &str) -> bool {
    let removed = rti.unregister(scheme);
    if removed {
        SCHEMES.lock().unwrap_or_else(PoisonError::into_inner).remove(&scheme.to_ascii_lowercase());
    }
    removed
}

/// True when an address scheme, in lower case, leads to an RTI inside the process.
pub fn is_embedded(scheme: &str) -> bool {
    SCHEMES.lock().unwrap_or_else(PoisonError::into_inner).contains(scheme)
}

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
        register(&rti, SHARED_SCHEME);
    }
}

/// The number of the process-wide embedded RTI, created the first time it is asked for, and registered then
/// for the address scheme [`SHARED_SCHEME`] unless the federate has registered another RTI for it. It is
/// never released.
pub fn shared() -> i64 {
    *SHARED.get_or_init(|| {
        let rti = EmbeddedRti::new(RtiConfig::default());
        if !scheme_is_registered() {
            register(&rti, SHARED_SCHEME);
        }
        EMBEDDED.insert(rti)
    })
}
