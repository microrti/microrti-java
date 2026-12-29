//! Threads inside a callback, things that end, and the end of the process.

use std::cell::Cell;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Condvar, Mutex, PoisonError};
use std::time::Instant;

thread_local! {
    /// How many callbacks the thread is delivering, one inside the other.
    static DELIVERING: Cell<u32> = const { Cell::new(0) };
}

/// A number no other living thread has, zero excepted.
pub fn this_thread() -> usize {
    DELIVERING.with(|cell| std::ptr::from_ref(cell).addr())
}

/// True while this thread is delivering a callback of some RTI ambassador.
pub fn delivering() -> bool {
    DELIVERING.get() > 0
}

/// Marks this thread as delivering a callback until it is dropped.
pub struct Delivery(());

impl Delivery {
    pub fn begin() -> Self {
        DELIVERING.set(DELIVERING.get() + 1);
        Delivery(())
    }
}

impl Drop for Delivery {
    fn drop(&mut self) {
        DELIVERING.set(DELIVERING.get() - 1);
    }
}

static PROCESS_ENDS: AtomicBool = AtomicBool::new(false);

/// Tells that the virtual machine is stopping and that the connections are being closed for that.
pub fn process_ends() {
    PROCESS_ENDS.store(true, Ordering::SeqCst);
}

/// True once [`process_ends`] was called.
pub fn process_is_ending() -> bool {
    PROCESS_ENDS.load(Ordering::SeqCst)
}

/// Tells when something is over.
#[derive(Default)]
pub struct Over {
    over: Mutex<bool>,
    changed: Condvar,
}

impl Over {
    pub fn is_over(&self) -> bool {
        *self.over.lock().unwrap_or_else(PoisonError::into_inner)
    }

    pub fn set(&self) {
        *self.over.lock().unwrap_or_else(PoisonError::into_inner) = true;
        self.changed.notify_all();
    }

    pub fn wait(&self) {
        let mut over = self.over.lock().unwrap_or_else(PoisonError::into_inner);
        while !*over {
            over = self.changed.wait(over).unwrap_or_else(PoisonError::into_inner);
        }
    }

    /// Waits no longer than until `deadline`.
    pub fn wait_until(&self, deadline: Instant) {
        let mut over = self.over.lock().unwrap_or_else(PoisonError::into_inner);
        while !*over {
            let left = deadline.saturating_duration_since(Instant::now());
            if left.is_zero() {
                return;
            }
            over = self.changed.wait_timeout(over, left).unwrap_or_else(PoisonError::into_inner).0;
        }
    }
}
