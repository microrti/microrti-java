//! The links to RTIs outside the process, and their end with it.
//!
//! An RTI on the network keeps the session of a federate that vanished, for it to come back (12.13): the
//! federate stays joined for minutes, and holds back the time of the others if it was regulating. A process
//! that ends therefore closes the sessions still open: the RTI then resigns the federates at once, with
//! their automatic resign directive. An RTI inside the process ends with it.

use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, PoisonError, Weak};
use std::thread;
use std::time::{Duration, Instant};

use microrti_client::proto::{CallRequest, CallResponse, CallbackResponse};
use microrti_client::{ConfigurationUsage, LinkCallback, LinkError, LinkState, RtiLink};

use crate::ending::{Over, process_ends, process_is_ending};

/// A link of the client to an RTI on the network, which [`end_connections`] can close.
pub struct NetworkLink {
    link: Arc<dyn RtiLink>,
    closing: AtomicBool,
    /// Set once the link is closed: the RTI was told, or could not be.
    closed: Over,
}

static OPEN: Mutex<Vec<Weak<NetworkLink>>> = Mutex::new(Vec::new());

impl NetworkLink {
    /// Takes over a link just opened.
    pub fn new(link: Arc<dyn RtiLink>) -> Result<Arc<Self>, LinkError> {
        let network =
            Arc::new(NetworkLink { link, closing: AtomicBool::new(false), closed: Over::default() });
        let mut open = OPEN.lock().unwrap_or_else(PoisonError::into_inner);
        if process_is_ending() {
            drop(open);
            network.close();
            return Err(LinkError::Unreachable("the process is ending".to_owned()));
        }
        open.retain(|link| link.strong_count() > 0);
        open.push(Arc::downgrade(&network));
        Ok(network)
    }
}

impl RtiLink for NetworkLink {
    fn call(&self, request: CallRequest) -> Result<CallResponse, LinkError> {
        self.link.call(request)
    }

    fn call_timeout(
        &self,
        request: CallRequest,
        timeout: Duration,
    ) -> Result<Option<CallResponse>, LinkError> {
        self.link.call_timeout(request, timeout)
    }

    fn next_callback(&self, timeout: Option<Duration>) -> Result<Option<LinkCallback>, LinkError> {
        self.link.next_callback(timeout)
    }

    fn respond(&self, id: u64, response: CallbackResponse) -> Result<(), LinkError> {
        self.link.respond(id, response)
    }

    fn state(&self) -> LinkState {
        self.link.state()
    }

    fn close(&self) {
        if !self.closing.swap(true, Ordering::SeqCst) {
            self.link.close();
            self.closed.set();
        }
    }

    fn configuration_usage(&self) -> ConfigurationUsage {
        self.link.configuration_usage()
    }
}

/// The last step of the process: closes the connections to RTIs on the network, all at the same time, and
/// waits for that no longer than `limit`. Waits for no callback: one of them may be what stops the virtual
/// machine, and then it never returns.
pub fn end_connections(limit: Duration) {
    let links: Vec<_> = {
        let mut open = OPEN.lock().unwrap_or_else(PoisonError::into_inner);
        process_ends();
        open.drain(..).filter_map(|link| link.upgrade()).collect()
    };
    let deadline = Instant::now().checked_add(limit);
    let closing: Vec<_> = links
        .iter()
        .filter(|link| {
            let link = Arc::clone(link);
            thread::Builder::new().spawn(move || link.close()).is_ok()
        })
        .collect();
    for link in closing {
        match deadline {
            Some(deadline) => link.closed.wait_until(deadline),
            None => link.closed.wait(),
        }
    }
}

#[cfg(test)]
mod tests {
    use std::sync::atomic::AtomicUsize;

    use microrti_client::proto::call_request;
    use microrti_client::testing::MockLink;
    use microrti_client::{LinkFactory, RtiConfiguration, register_connector};

    use super::*;
    use crate::ambassador::{Ambassador, Source};

    /// A link whose close takes until the signal is set.
    struct Slow(Arc<Over>);

    impl RtiLink for Slow {
        fn call(&self, _: CallRequest) -> Result<CallResponse, LinkError> {
            Err(LinkError::Closed)
        }

        fn next_callback(&self, _: Option<Duration>) -> Result<Option<LinkCallback>, LinkError> {
            Err(LinkError::Closed)
        }

        fn respond(&self, _: u64, _: CallbackResponse) -> Result<(), LinkError> {
            Err(LinkError::Closed)
        }

        fn state(&self) -> LinkState {
            LinkState::Open
        }

        fn close(&self) {
            self.0.wait();
        }
    }

    /// Leads to a scripted link, which counts as one of the network: no embedded RTI has its scheme.
    struct Scripted(Arc<MockLink>);

    impl LinkFactory for Scripted {
        fn open(&self, _: &RtiConfiguration) -> Result<Arc<dyn RtiLink>, LinkError> {
            Ok(Arc::clone(&self.0) as Arc<dyn RtiLink>)
        }
    }

    /// A connected ambassador and the number of its callbacks.
    fn connected(address: &str) -> (Ambassador, Arc<AtomicUsize>) {
        let count = Arc::<AtomicUsize>::default();
        let counted = Arc::clone(&count);
        let deliver = move |_: &[u8], _: Option<&str>| {
            counted.fetch_add(1, Ordering::SeqCst);
            None
        };
        let ambassador = Ambassador::new(Source::Global);
        let configuration = RtiConfiguration::new().with_rti_address(address);
        ambassador.connect_to(deliver, Some(&configuration), None).unwrap();
        (ambassador, count)
    }

    /// One test for all of it: a process ends only once.
    #[test]
    fn the_end_of_the_process_closes_the_links_to_the_network_all_at_once() {
        const LIMIT: Duration = Duration::from_millis(500);
        let (embedded, embedded_callbacks) = connected("embedded:");
        let mock = MockLink::new();
        register_connector("scripted", Scripted(Arc::clone(&mock)));
        let (network, network_callbacks) = connected("scripted:");
        let (never, soon) = (Arc::new(Over::default()), Arc::new(Over::default()));
        let stuck = NetworkLink::new(Arc::new(Slow(never))).unwrap();
        let answering = NetworkLink::new(Arc::new(Slow(Arc::clone(&soon)))).unwrap();
        // A close that began before is waited for like the others.
        let closing = Arc::clone(&answering);
        let before = thread::spawn(move || closing.close());
        let opener = thread::spawn(move || {
            thread::sleep(Duration::from_millis(100));
            soon.set();
        });

        // All are closed at the same time, for no longer than the limit.
        let start = Instant::now();
        end_connections(LIMIT);
        let lasted = start.elapsed();
        assert!(lasted >= LIMIT, "{lasted:?}");
        assert!(lasted < Duration::from_secs(30), "{lasted:?}");
        assert!(mock.is_closed());
        assert!(answering.closed.is_over());
        assert!(!stuck.closed.is_over());
        before.join().unwrap();
        opener.join().unwrap();

        // The federate is not told that its connection is lost.
        assert_eq!(network.state(), 0);
        network.evoke(Duration::ZERO, None).unwrap();
        assert_eq!(network_callbacks.load(Ordering::SeqCst), 0);

        // The RTI inside the process still serves its federates.
        let request = call_request::CallRequest::ListFederationExecutionsRequest(Default::default());
        embedded.call(CallRequest { call_request: Some(request) }).unwrap();
        embedded.evoke(Duration::from_secs(60), None).unwrap();
        assert_eq!(embedded_callbacks.load(Ordering::SeqCst), 1);

        // A connection made after that would stay open.
        let closed = Arc::new(Over::default());
        closed.set();
        let late = NetworkLink::new(Arc::new(Slow(closed)));
        assert!(matches!(late, Err(LinkError::Unreachable(_))));
    }
}
