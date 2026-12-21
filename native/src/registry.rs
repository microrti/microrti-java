//! The objects the Java side refers to by number.

use std::collections::BTreeMap;
use std::sync::{Arc, Mutex, PoisonError};

use microrti_client::RtiError;

/// Objects named by a number that is never reused. The lock is held only to look a number up: never while
/// an object is used or dropped.
pub struct Registry<T> {
    what: &'static str,
    inner: Mutex<(u64, BTreeMap<u64, Arc<T>>)>,
}

impl<T> Registry<T> {
    /// An empty registry of things called `what` in error messages.
    pub const fn new(what: &'static str) -> Self {
        Registry { what, inner: Mutex::new((0, BTreeMap::new())) }
    }

    /// Adds an object and returns its number, positive.
    pub fn insert(&self, value: T) -> i64 {
        let mut inner = self.inner.lock().unwrap_or_else(PoisonError::into_inner);
        inner.0 += 1;
        let id = inner.0;
        inner.1.insert(id, Arc::new(value));
        i64::try_from(id).unwrap_or(i64::MAX)
    }

    /// The object with this number; `RTIinternalError` for a number that was never given or was released.
    pub fn get(&self, id: i64) -> Result<Arc<T>, RtiError> {
        let found = u64::try_from(id)
            .ok()
            .and_then(|id| self.inner.lock().unwrap_or_else(PoisonError::into_inner).1.get(&id).cloned());
        found.ok_or_else(|| RtiError::internal(format!("{} {id} does not exist or was released", self.what)))
    }

    /// Forgets a number. The object is returned for the caller to drop outside the lock.
    pub fn remove(&self, id: i64) -> Option<Arc<T>> {
        let id = u64::try_from(id).ok()?;
        self.inner.lock().unwrap_or_else(PoisonError::into_inner).1.remove(&id)
    }

    /// Every object.
    pub fn all(&self) -> Vec<Arc<T>> {
        self.inner.lock().unwrap_or_else(PoisonError::into_inner).1.values().cloned().collect()
    }

    /// How many objects there are.
    pub fn len(&self) -> usize {
        self.inner.lock().unwrap_or_else(PoisonError::into_inner).1.len()
    }
}
