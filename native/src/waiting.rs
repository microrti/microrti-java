//! Who waits for whom.
//!
//! Ending a connection waits for the callback in progress, and that callback may itself be waiting for
//! another one: two callbacks that each end the connection of the other would wait for each other for ever,
//! and so would three in a circle. Every such wait of a thread that is delivering a callback is therefore a
//! [`Wait`], and the one that would close a circle is refused. A thread that delivers no callback keeps
//! nobody waiting, so it is in no circle.
//!
//! What the refused thread wanted is then done by the callback it could not wait for, once that callback has
//! returned to the core: the [`Orders`].

use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};

use crate::ending::{Delivery, Over, delivering, this_thread};

/// What a callback in progress does for others before it returns to the client.
#[derive(Clone, Copy, Default)]
pub struct Orders {
    /// Disable Callbacks (10.60).
    pub disable: bool,
    /// End the connection.
    pub close: bool,
}

/// One connection, seen from its callbacks.
#[derive(Default)]
pub struct Connection {
    /// The thread that is delivering a callback, by [`this_thread`]; zero for none.
    busy: AtomicUsize,
    /// Set when no other callback may reach the Java side.
    muted: AtomicBool,
    /// Present while a callback is in progress.
    orders: Mutex<Option<Orders>>,
    /// Set once Connect has succeeded: who ends the connection then waits for `over`. Before, the thread
    /// inside Connect does so.
    pub made: AtomicBool,
    /// Set when the client has let go of the receiver of the callbacks.
    pub over: Over,
}

impl Connection {
    /// Runs `callback` as a callback of this connection, unless the connection is muted, then `obey` with
    /// the orders given meanwhile.
    pub fn deliver<T>(&self, callback: impl FnOnce() -> T, obey: impl FnOnce(Orders)) -> Option<T> {
        if self.muted.load(Ordering::SeqCst) {
            return None;
        }
        *self.orders() = Some(Orders::default());
        self.busy.store(this_thread(), Ordering::SeqCst);
        let result = {
            let _delivery = Delivery::begin();
            callback()
        };
        let orders = self.orders().take();
        self.busy.store(0, Ordering::SeqCst);
        if let Some(orders) = orders {
            obey(orders);
        }
        Some(result)
    }

    /// Changes the orders of the callback in progress; returns false when there is none.
    pub fn order(&self, change: impl FnOnce(&mut Orders)) -> bool {
        self.orders().as_mut().map(change).is_some()
    }

    /// No callback reaches the Java side any more, except the one in progress.
    pub fn mute(&self) {
        self.muted.store(true, Ordering::SeqCst);
    }

    fn orders(&self) -> MutexGuard<'_, Option<Orders>> {
        self.orders.lock().unwrap_or_else(PoisonError::into_inner)
    }
}

/// The connections whose callback a thread waits for.
type Awaited = Vec<Arc<Connection>>;

/// The waits of the threads that are delivering a callback. The last one of a thread is what keeps it now:
/// the others are around it, such as the Evoke Callback whose callback waits in its turn.
static WAITS: Mutex<Vec<(usize, Awaited)>> = Mutex::new(Vec::new());

fn waits() -> MutexGuard<'static, Vec<(usize, Awaited)>> {
    WAITS.lock().unwrap_or_else(PoisonError::into_inner)
}

/// The calling thread waits for the callback in progress of some connections, until this is dropped.
pub struct Wait {
    /// Zero for a thread that delivers no callback.
    thread: usize,
}

impl Wait {
    /// Begins to wait; `None` when the callback in progress waits for the calling thread, directly or
    /// through others. The thread that closes a circle is the last one to begin, so that it finds the waits
    /// of all the others here.
    pub fn begin(connections: Awaited) -> Option<Self> {
        if !delivering() {
            return Some(Wait { thread: 0 });
        }
        let thread = this_thread();
        let mut waits = waits();
        if closes_circle(&waits, thread, &connections) {
            return None;
        }
        waits.push((thread, connections));
        Some(Wait { thread })
    }

    /// How many waits of threads that deliver a callback there are.
    pub fn in_progress() -> usize {
        waits().len()
    }

    /// Goes on beyond this call, for a wait of the Java side: until [`Wait::end`] on the same thread.
    pub fn keep(self) {
        std::mem::forget(self);
    }

    /// Ends the last wait of the calling thread that was kept.
    pub fn end() {
        drop(Wait { thread: if delivering() { this_thread() } else { 0 } });
    }
}

impl Drop for Wait {
    fn drop(&mut self) {
        if self.thread != 0 {
            let mut waits = waits();
            if let Some(last) = waits.iter().rposition(|(thread, _)| *thread == self.thread) {
                waits.remove(last);
            }
        }
    }
}

fn closes_circle(waits: &[(usize, Awaited)], thread: usize, awaited: &Awaited) -> bool {
    let mut awaited = awaited;
    // One step per wait at most: a longer walk goes round a circle that is not this one, such as a thread
    // inside the callback it evokes itself.
    for _ in 0..=waits.len() {
        // An ambassador delivers one callback at a time, whatever the number of its connections.
        let busy = awaited.iter().map(|connection| connection.busy.load(Ordering::SeqCst));
        let Some(holder) = busy.into_iter().find(|holder| *holder != 0) else { return false };
        if holder == thread {
            return true;
        }
        match waits.iter().rev().find(|(waiting, _)| *waiting == holder) {
            Some((_, next)) => awaited = next,
            None => return false,
        }
    }
    false
}

#[cfg(test)]
mod tests {
    use super::*;

    fn busy(thread: usize) -> Arc<Connection> {
        let connection = Connection::default();
        connection.busy.store(thread, Ordering::SeqCst);
        Arc::new(connection)
    }

    #[test]
    fn a_circle_is_found_whatever_its_length() {
        let (a, b, c) = (busy(1), busy(2), busy(3));
        let mut waits = vec![(2, vec![Arc::clone(&c)])];
        assert!(!closes_circle(&waits, 1, &vec![Arc::clone(&b)]));
        waits.push((3, vec![Arc::clone(&a)]));
        assert!(closes_circle(&waits, 1, &vec![b]));
        assert!(closes_circle(&waits[1..], 1, &vec![c]));
        assert!(closes_circle(&[], 1, &vec![a]));
    }

    #[test]
    fn only_the_innermost_wait_of_a_thread_counts() {
        let (a, b, c) = (busy(1), busy(2), busy(0));
        let waits = [(2, vec![Arc::clone(&a)]), (2, vec![c])];
        assert!(!closes_circle(&waits, 1, &vec![Arc::clone(&b)]));
        assert!(closes_circle(&waits[..1], 1, &vec![b]));
    }

    #[test]
    fn a_circle_of_others_ends_the_walk() {
        let (b, c) = (busy(2), busy(3));
        let waits = [(2, vec![Arc::clone(&b)]), (3, vec![b])];
        assert!(!closes_circle(&waits, 1, &vec![c]));
    }
}
