//! One RTI ambassador of the Rust client.
//!
//! The ambassador of the client keeps everything that has state. The services the Java side encodes
//! itself go through it as raw calls, and the callbacks reach the Java side as the messages the RTI sent.

use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Condvar, Mutex, MutexGuard, PoisonError, Weak as WeakArc};
use std::time::Duration;

use jni::objects::{JObject, JString, JValue};
use jni::refs::Weak;
use jni::{JavaVM, jni_sig, jni_str};
use microrti_client::embedded::EmbeddedRti;
use microrti_client::proto::{
    CallRequest, CallResponse, CallbackRequest, DisconnectRequest, call_request, call_response,
};
use microrti_client::testing::MockLink;
use microrti_client::{
    CallbackModel, ConfigurationResult, Credentials, ExceptionKind, FederateInternalError, FomModule,
    LinkError, LinkFactory, RawJoinResult, ResignAction, RtiAmbassador, RtiConfiguration, RtiError, RtiLink,
    RtiResult, global_connectors,
};
use prost::Message;

use crate::embedded::{SHARED_SCHEME, is_embedded, reach_shared};
use crate::ending::{delivering, process_is_ending};
use crate::link::NetworkLink;
use crate::registry::Registry;
use crate::waiting::{Awaited, Callbacks, Connection, Turn, Wait};

/// The RTI ambassadors the Java side holds.
pub static AMBASSADORS: Registry<Ambassador> = Registry::new("RTI ambassador");

/// Where the links of an ambassador come from.
pub enum Source {
    /// The process-wide connectors, chosen by the scheme of the RTI address.
    Global,
    /// One RTI inside the process, whatever the RTI address.
    Embedded(EmbeddedRti),
    /// A scripted link, for the tests of the Java side: it serves one connection.
    Mock(Script),
}

/// The scripted link of an ambassador made for the tests, which may get another one for its next connection.
#[derive(Clone)]
pub struct Script(Arc<Mutex<Arc<MockLink>>>);

impl Script {
    pub fn new() -> Self {
        Script(Arc::new(Mutex::new(MockLink::new())))
    }

    fn link(&self) -> Arc<MockLink> {
        Arc::clone(&self.0.lock().unwrap_or_else(PoisonError::into_inner))
    }

    fn renew(&self) {
        *self.0.lock().unwrap_or_else(PoisonError::into_inner) = MockLink::new();
    }
}

/// The link of the last Connect, which belongs to the client: gone when the client let go of it.
#[derive(Default)]
struct Opened {
    link: Mutex<Option<WeakArc<dyn RtiLink>>>,
    /// The link leads to an RTI outside the process.
    network: AtomicBool,
}

impl Opened {
    fn set(&self, link: &Arc<dyn RtiLink>, network: bool) {
        *self.link.lock().unwrap_or_else(PoisonError::into_inner) = Some(Arc::downgrade(link));
        self.network.store(network, Ordering::SeqCst);
    }

    fn link(&self) -> Option<Arc<dyn RtiLink>> {
        self.link.lock().unwrap_or_else(PoisonError::into_inner).as_ref()?.upgrade()
    }
}

/// Opens the link of a Connect.
struct Connector {
    source: Source,
    opened: Arc<Opened>,
}

impl LinkFactory for Connector {
    fn open(&self, configuration: &RtiConfiguration) -> Result<Arc<dyn RtiLink>, LinkError> {
        self.open_selected(configuration).map(|(link, _)| link)
    }

    /// Through the process-wide connectors the scheme of the RTI address may choose the link: the result
    /// of Connect then tells that the address was used (4.2).
    fn open_selected(&self, configuration: &RtiConfiguration) -> Result<(Arc<dyn RtiLink>, bool), LinkError> {
        let mut network = false;
        let (link, chosen) = match &self.source {
            Source::Embedded(embedded) => embedded.open_selected(configuration)?,
            Source::Mock(script) => (script.link() as Arc<dyn RtiLink>, false),
            Source::Global => {
                let scheme = scheme(configuration.rti_address());
                if scheme.as_deref() == Some(SHARED_SCHEME) {
                    reach_shared();
                }
                let (link, chosen) = global_connectors().open_selected(configuration)?;
                network = !scheme.as_deref().is_some_and(is_embedded);
                (if network { NetworkLink::new(link)? } else { link }, chosen)
            }
        };
        self.opened.set(&link, network);
        Ok((link, chosen))
    }
}

/// The scheme of an RTI address in lower case: the text before the first colon, when it has the form of a
/// scheme.
fn scheme(address: &str) -> Option<String> {
    let (scheme, _) = address.split_once(':')?;
    let mut chars = scheme.chars();
    let valid = chars.next().is_some_and(|first| first.is_ascii_alphabetic())
        && chars.all(|c| c.is_ascii_alphanumeric() || matches!(c, '+' | '-' | '.'));
    valid.then(|| scheme.to_ascii_lowercase())
}

/// The connection that a thread of the Java side may serve, as it does in the model HLA_IMMEDIATE.
///
/// The client delivers to whoever evokes. A thread that evoked once more after the end of its connection would
/// deliver the callbacks of the next one, which come on another thread, or only when the federate evokes them.
/// Whether it may is therefore decided here, under the lock under which its connection ends.
#[derive(Default)]
struct Served {
    state: Mutex<Serving>,
    left: Condvar,
}

#[derive(Default)]
struct Serving {
    /// The number the Java side gave to the connection, until it ends.
    connection: Option<i64>,
    /// The thread is in [`Ambassador::serve`].
    inside: bool,
}

/// The thread is in [`Ambassador::serve`] until this is dropped.
struct Inside<'a>(&'a Served);

impl Served {
    fn lock(&self) -> MutexGuard<'_, Serving> {
        self.state.lock().unwrap_or_else(PoisonError::into_inner)
    }

    fn begin(&self, connection: i64) {
        self.lock().connection = Some(connection);
    }

    /// The connection is over: its thread does not come in any more.
    fn end(&self) {
        self.lock().connection = None;
    }

    /// Lets the thread of this connection in; not once the connection is over.
    fn enter(&self, connection: i64) -> Option<Inside<'_>> {
        let mut serving = self.lock();
        if serving.connection != Some(connection) {
            return None;
        }
        serving.inside = true;
        Some(Inside(self))
    }

    /// Waits until no thread is inside. `end` ends the wait for a callback of the one that is: again and again,
    /// since a thread that has just come in may begin to wait after that.
    fn wait(&self, end: impl Fn()) {
        while self.lock().inside {
            end();
            let again = Duration::from_millis(1);
            let inside = |serving: &mut Serving| serving.inside;
            drop(self.left.wait_timeout_while(self.lock(), again, inside));
        }
    }
}

impl Drop for Inside<'_> {
    fn drop(&mut self) {
        self.0.lock().inside = false;
        self.0.left.notify_all();
    }
}

/// The receiver of the callbacks of one connection. The fields are dropped in this order: the end of the
/// connection is told when the receiver is gone.
struct Receiver<F> {
    deliver: F,
    callbacks: Arc<Callbacks>,
    end: SetWhenDropped,
}

struct SetWhenDropped(Arc<Connection>);

impl Drop for SetWhenDropped {
    fn drop(&mut self) {
        self.0.over.set();
    }
}

impl<F: Fn(&[u8], Option<&str>) -> Option<String>> Receiver<F> {
    /// `rti` stays for the whole callback, whoever lets go of the ambassador meanwhile: the last owner waits
    /// for the callback in progress, unless it is that callback.
    fn deliver(&self, rti: Option<RtiAmbassador>, request: &CallbackRequest) -> Option<String> {
        let time = rti.as_ref().and_then(RtiAmbassador::callback_time_implementation_name);
        let disable = || {
            // Who gave the order knows already whether it can be done.
            let _ = rti.as_ref().map(RtiAmbassador::disable_callbacks);
        };
        let close = || {
            let _ = rti.as_ref().map(RtiAmbassador::close);
        };
        let callback = || (self.deliver)(&request.encode_to_vec(), time.as_deref());
        self.callbacks.deliver(&self.end.0, callback, disable, close).flatten()
    }
}

/// An RTI ambassador as the Java side sees it.
///
/// What waits for the callback in progress goes through [`Wait`]. When that would close a circle, the
/// callback in progress gets an order in place of the wait. The Java side lets one Connect, Disconnect or
/// Close in at a time ([`Ambassador::take_turn`]), and says with each whether it has the turn: not in a circle.
pub struct Ambassador {
    rti: RtiAmbassador,
    mock: Option<Script>,
    opened: Arc<Opened>,
    /// The connections made so far and the one of a Connect in progress, without those that are over.
    connections: Mutex<Vec<Arc<Connection>>>,
    /// How many connections were begun.
    begun: AtomicU64,
    callbacks: Arc<Callbacks>,
    turn: Arc<Turn>,
    served: Served,
}

impl Ambassador {
    /// A new ambassador, not connected.
    pub fn new(source: Source) -> Self {
        let mock = match &source {
            Source::Mock(script) => Some(script.clone()),
            _ => None,
        };
        let opened = Arc::<Opened>::default();
        Ambassador {
            rti: RtiAmbassador::with_connector(Connector { source, opened: Arc::clone(&opened) }),
            mock,
            opened,
            connections: Mutex::default(),
            begun: AtomicU64::new(0),
            callbacks: Arc::default(),
            turn: Arc::default(),
            served: Served::default(),
        }
    }

    /// The scripted link of an ambassador made for the tests.
    pub fn mock(&self) -> RtiResult<Arc<MockLink>> {
        self.mock
            .as_ref()
            .map(Script::link)
            .ok_or_else(|| RtiError::internal("this RTI ambassador has no scripted link"))
    }

    /// Another scripted link, for the next connection.
    pub fn renew_mock(&self) -> RtiResult<()> {
        self.mock()?;
        self.mock.iter().for_each(Script::renew);
        Ok(())
    }

    /// Waits until the calling thread is the only one inside Connect, Disconnect or Close, until
    /// [`Ambassador::leave_turn`]; false when who has the turn waits for a callback that waits for the calling
    /// thread, directly or through others.
    pub fn take_turn(&self) -> bool {
        self.turn.take()
    }

    /// The end of [`Ambassador::take_turn`], on any thread.
    pub fn leave_turn(&self) {
        self.turn.leave();
    }

    /// Whether there is a connection for Connect to refuse, a lost one that nobody has noticed yet included.
    /// Unlike [`Ambassador::state`], to ask takes no note of a loss: a Connect that succeeds after that would do
    /// away with its Connection Lost.
    pub fn has_connection(&self) -> bool {
        self.rti.callback_model().is_some()
    }

    /// Connect (4.2), by who has the turn. The callbacks of the connection go to the Java object `sink`, held
    /// weakly: its method `deliver(long, byte[], String)` receives `connection`, each callback request, as the
    /// RTI sent it, and the name of the logical time implementation its times are in (null before the first Join
    /// of the connection), which the client fixes for each callback: the one of the Join the callback belongs
    /// to, also while a Join is returning and after a resignation.
    ///
    /// The client is always connected in the EVOKED callback model: callbacks are delivered inside
    /// [`Ambassador::evoke`] or [`Ambassador::serve`], on the Java thread that invokes it.
    pub fn connect(
        &self,
        sink: Weak<JObject<'static>>,
        connection: i64,
        configuration: Option<&RtiConfiguration>,
        credentials: Option<&Credentials>,
    ) -> RtiResult<ConfigurationResult> {
        let deliver = move |request: &[u8], time: Option<&str>| deliver(&sink, connection, request, time);
        let result = self.connect_to(deliver, configuration, credentials)?;
        self.served.begin(connection);
        Ok(result)
    }

    /// [`Ambassador::connect`] for any receiver, which returns what went wrong in the federate ambassador, if
    /// anything did.
    pub fn connect_to(
        &self,
        deliver: impl Fn(&[u8], Option<&str>) -> Option<String> + Send + Sync + 'static,
        configuration: Option<&RtiConfiguration>,
        credentials: Option<&Credentials>,
    ) -> RtiResult<ConfigurationResult> {
        if self.within_callback() {
            // For the client to refuse (12.8).
            return self.rti.connect_raw(|_| Ok(()), CallbackModel::Evoked, configuration, credentials);
        }
        // A connected ambassador refuses at once (4.2.5): there is nothing to wait for.
        if self.has_connection() {
            let message = "this RTI ambassador is already connected";
            return Err(RtiError::new(ExceptionKind::AlreadyConnected, message));
        }
        // For the callback in progress of a connection that was lost. Those of the new one may begin before
        // Connect has returned: nobody waits for them here.
        let number = self.begun.fetch_add(1, Ordering::SeqCst) + 1;
        let earlier = Awaited::Earlier(Arc::clone(&self.callbacks), number);
        let _wait = Wait::begin(earlier, Some(&self.turn)).ok_or_else(|| {
            RtiError::internal("the callback in progress of the last connection waits for this Connect")
        })?;
        // A connection that was lost before its federate was told still has its thread, maybe in the callback that
        // `_wait` is for. A Connect does away with its Connection Lost, even one that fails, and the thread has
        // nothing else left to deliver.
        self.served.end();
        self.dismiss();
        let connection = Arc::new(Connection::new(number));
        self.connections.lock().unwrap_or_else(PoisonError::into_inner).push(Arc::clone(&connection));
        let rti = self.rti.downgrade();
        let opened = Arc::clone(&self.opened);
        let receiver = Receiver {
            deliver,
            callbacks: Arc::clone(&self.callbacks),
            end: SetWhenDropped(Arc::clone(&connection)),
        };
        let federate = move |request: CallbackRequest| {
            if process_is_ending() && opened.network.load(Ordering::SeqCst) {
                return Ok(());
            }
            match receiver.deliver(rti.upgrade(), &request) {
                None => Ok(()),
                Some(failure) => Err(FederateInternalError::new(failure)),
            }
        };
        let result = self.rti.connect_raw(federate, CallbackModel::Evoked, configuration, credentials)?;
        connection.made.store(true, Ordering::SeqCst);
        Ok(result)
    }

    /// Disconnect (4.3). Returns what [`Ambassador::close`] does.
    pub fn disconnect(&self, turn: bool) -> RtiResult<bool> {
        if self.within_callback() {
            // For the client to refuse (12.8).
            return self.rti.disconnect().map(|()| false);
        }
        self.ask_to_disconnect()?;
        Ok(self.close(turn))
    }

    /// Ends the connection without Disconnect, whatever the state of the federate. `turn`: the caller has it.
    /// Returns whether the callbacks are over: not when a callback of this ambassador calls, or one the
    /// callback in progress waits for. The callback in progress then has the rest done when it returns.
    pub fn close(&self, turn: bool) -> bool {
        if self.within_callback() {
            self.served.end();
            self.rti.close();
            return false;
        }
        if turn && self.finish() {
            return true;
        }
        // In a circle.
        loop {
            if self.leave() {
                return false;
            }
            // The callback that was in the circle has returned.
            if turn {
                if self.finish() {
                    return true;
                }
            } else if self.turn.take() {
                let over = self.finish();
                self.turn.leave();
                if over {
                    return true;
                }
            }
        }
    }

    /// Ends the connection and waits for its receiver to go; returns false when that would close a circle, with
    /// no more than the callbacks stopped. No connection is made meanwhile: the caller has the turn.
    fn finish(&self) -> bool {
        let (connections, callback) = self.mute();
        // The last one: no other can begin.
        let awaited = callback.map(|number| Awaited::Callback(Arc::clone(&self.callbacks), number));
        let _wait = match awaited.map(|awaited| Wait::begin(awaited, Some(&self.turn))) {
            Some(None) => return false,
            wait => wait,
        };
        self.rti.close();
        // The client lets go of the receiver, but the thread that was delivering the last callback may be
        // the one that drops it, a moment after the client tells that the connection has ended.
        for connection in connections.iter().filter(|connection| connection.made.load(Ordering::SeqCst)) {
            connection.over.wait();
        }
        self.dismiss();
        true
    }

    /// Waits for the thread that served the connection, which is over, to be out of [`Ambassador::serve`].
    fn dismiss(&self) {
        self.served.wait(|| self.rti.close());
    }

    /// Ends the connection now and leaves the rest to the callback in progress; returns false when there is
    /// none any more, with no more than the callbacks stopped.
    fn leave(&self) -> bool {
        self.mute();
        let left = self.callbacks.order_close();
        if left {
            if let Some(link) = self.opened.link() {
                link.close();
            }
            // The client notices: services fail with NotConnected from here on.
            let _ = self.rti.is_connected();
        }
        left
    }

    /// Stops the callbacks of the connections, which are about to end. Returns the connections, and the number
    /// of the callback in progress. First of all: once a [`Wait`] has begun, the callback in progress may see
    /// a circle, return, and make room for another.
    fn mute(&self) -> (Vec<Arc<Connection>>, Option<u64>) {
        self.served.end();
        let connections = self.connections();
        let callback = self.callbacks.mute(&connections);
        (connections, callback)
    }

    /// The exchange of Disconnect. A connection that is gone needs none.
    fn ask_to_disconnect(&self) -> RtiResult<()> {
        let Some(link) = self.opened.link() else { return Ok(()) };
        let request = call_request::CallRequest::DisconnectRequest(DisconnectRequest {});
        match link.call(CallRequest { call_request: Some(request) }) {
            Ok(CallResponse { call_response: Some(call_response::CallResponse::DisconnectResponse(_)) })
            | Err(LinkError::Lost(_) | LinkError::Closed) => Ok(()),
            Ok(CallResponse { call_response: Some(call_response::CallResponse::ExceptionData(refusal)) }) => {
                Err(RtiError::from_exception_data(&refusal))
            }
            Ok(_) => Err(RtiError::internal("unexpected response to Disconnect")),
            Err(error) => Err(RtiError::internal(error.to_string())),
        }
    }

    /// The connections whose receiver is still there, the one of a Connect in progress too.
    fn connections(&self) -> Vec<Arc<Connection>> {
        let mut connections = self.connections.lock().unwrap_or_else(PoisonError::into_inner);
        connections.retain(|connection| !connection.over.is_over());
        connections.clone()
    }

    /// Join Federation Execution (4.11), with the optional federate name and FOM modules. The federation
    /// execution may use any logical time implementation: the Java side decodes the times, with a factory
    /// of its own or one of the federate found by name, and resigns when it has none.
    pub fn join(
        &self,
        federate_name: Option<&str>,
        federate_type: &str,
        federation_name: &str,
        modules: Option<&[FomModule]>,
    ) -> RtiResult<RawJoinResult> {
        self.rti.join_raw(federate_name, federate_type, federation_name, modules)
    }

    /// Resign Federation Execution (4.12).
    pub fn resign(&self, action: ResignAction) -> RtiResult<()> {
        self.rti.resign_federation_execution(action)
    }

    /// Evoke Callback (10.57) without `maximum`, Evoke Multiple Callbacks (10.58) with it. Evokes nothing
    /// when another thread is delivering a callback that waits for the calling one.
    pub fn evoke(&self, minimum: Duration, maximum: Option<Duration>) -> RtiResult<bool> {
        let _wait = if self.within_callback() {
            // For the client to refuse (12.8).
            None
        } else {
            match Wait::begin(self.callbacks.any(), None) {
                None => return Ok(false),
                wait => wait,
            }
        };
        match maximum {
            None => self.rti.evoke_callback(minimum),
            Some(maximum) => self.rti.evoke_multiple_callbacks(minimum, maximum),
        }
    }

    /// Delivers the callbacks of this connection on the calling thread, the only one that does, for as long as
    /// `slice`. Returns false, without a callback, once the connection is over.
    pub fn serve(&self, connection: i64, slice: Duration) -> RtiResult<bool> {
        let Some(_inside) = self.served.enter(connection) else { return Ok(false) };
        self.evoke(slice, Some(slice)).map(|_| true)
    }

    /// Enable Callbacks (10.59).
    pub fn enable_callbacks(&self) -> RtiResult<()> {
        self.callbacks.enable(|| self.rti.enable_callbacks())
    }

    /// Disable Callbacks (10.60). Waits for the callback in progress on another thread, unless that one
    /// waits for the calling one: it then disables the callbacks itself, before another can begin.
    pub fn disable_callbacks(&self) -> RtiResult<()> {
        if self.within_callback() || !delivering() {
            return self.rti.disable_callbacks();
        }
        self.disable_and_wait()
    }

    /// [`Ambassador::disable_callbacks`] for a callback of another ambassador.
    fn disable_and_wait(&self) -> RtiResult<()> {
        loop {
            let awaited = self.callbacks.any();
            // The callback in progress does it in every case: the end of the wait is then seen here, not in the
            // client. Refused during a save or a restore like Disable Callbacks, but without waiting. No
            // callback can begin before the one in progress has returned, enabled or not.
            if let Some(callback) = self.callbacks.order_disable(|| self.rti.enable_callbacks())? {
                let awaited = Awaited::Callback(Arc::clone(&self.callbacks), callback);
                if let Some(_wait) = Wait::begin(awaited, None) {
                    self.callbacks.wait(callback);
                }
                return Ok(());
            }
            // The client waits only for a callback that begins right now, and not at all when it refuses.
            if let Some(_wait) = Wait::begin(awaited, None) {
                return self.rti.disable_callbacks();
            }
        }
    }

    /// 0 when not connected, 1 when connected, 2 when joined to a federation execution. Also notices a
    /// fault of the connection.
    pub fn state(&self) -> i32 {
        if self.rti.is_joined() {
            2
        } else if self.rti.is_connected() {
            1
        } else {
            0
        }
    }

    /// True when the calling thread is delivering a callback of this ambassador: the six services of 12.8
    /// are refused there.
    pub fn within_callback(&self) -> bool {
        self.rti.is_within_callback()
    }

    /// Exchanges one service the Java side encoded. An exception of the RTI is a successful exchange: it
    /// comes back as the `ExceptionData` alternative of the response. The services whose outcome the
    /// ambassador of the client must know are refused: they have methods of their own.
    pub fn call(&self, request: CallRequest) -> RtiResult<CallResponse> {
        self.rti.call_raw(request)
    }
}

/// Hands one callback request to the Java side, on the Java thread that is inside Evoke Callback, with the
/// name of the logical time implementation of its times, and returns what went wrong in the
/// federate ambassador, if anything did. No Java exception is left pending.
fn deliver(
    sink: &Weak<JObject<'static>>,
    connection: i64,
    request: &[u8],
    time: Option<&str>,
) -> Option<String> {
    let delivered = JavaVM::singleton().and_then(|vm| {
        vm.with_local_frame(8, |env| -> jni::errors::Result<Option<String>> {
            let Some(target) = sink.upgrade_local(env)? else {
                return Ok(Some("the RTI ambassador of this connection is gone".to_owned()));
            };
            let bytes = env.byte_array_from_slice(request)?;
            let time = match time {
                Some(name) => JObject::from(JString::from_str(env, name)?),
                None => JObject::null(),
            };
            let failure = env.call_method(
                &target,
                jni_str!("deliver"),
                jni_sig!((connection: jlong, request: jbyte[], time: JString) -> JString),
                &[JValue::Long(connection), JValue::Object(&bytes), JValue::Object(&time)],
            );
            let failure = match failure {
                Ok(value) => value.l()?,
                Err(error) => {
                    // The Java method catches everything; this is an error of the virtual machine itself.
                    if env.exception_check() {
                        env.exception_clear();
                    }
                    return Ok(Some(format!("the callback could not be delivered: {error}")));
                }
            };
            if failure.is_null() {
                return Ok(None);
            }
            let text = env.cast_local::<JString>(failure)?;
            Ok(Some(text.try_to_string(env)?))
        })
    });
    match delivered {
        Ok(failure) => failure,
        Err(error) => Some(format!("the callback could not be delivered: {error}")),
    }
}

#[cfg(test)]
mod tests {
    use std::fmt::{self, Write as _};
    use std::sync::mpsc;
    use std::thread;

    use microrti_client::proto::{InitiateFederateSave, callback_request};

    use super::*;
    use crate::ending::this_thread;
    use crate::waiting::{doubt, waits};

    const NOTHING: fn() = || {};

    /// Where something is written that stops until the other end of the channel is dropped.
    struct Stopped {
        reached: mpsc::Sender<()>,
        go_on: mpsc::Receiver<()>,
    }

    impl fmt::Write for Stopped {
        fn write_str(&mut self, _: &str) -> fmt::Result {
            let _ = self.reached.send(());
            let _ = self.go_on.recv();
            Ok(())
        }
    }

    #[test]
    fn a_disable_that_the_client_refuses_closes_no_circle() {
        let saving = Ambassador::new(Source::Mock(Script::new()));
        saving.connect_to(|_, _| None, None, None).unwrap();
        saving.join(None, "one", "Saved", None).unwrap();
        let save = InitiateFederateSave { label: "label".to_owned() };
        saving.mock().unwrap().push_callback(callback_request::CallbackRequest::InitiateFederateSave(save));
        saving.evoke(Duration::from_secs(60), None).unwrap();
        let polling = Arc::<Callbacks>::default();
        thread::scope(|scope| {
            // The client writes with its state locked: it cannot answer meanwhile.
            let (reached, writing) = mpsc::channel();
            let (answer, go_on) = mpsc::channel();
            let rti = &saving.rti;
            scope.spawn(move || write!(Stopped { reached, go_on }, "{rti:?}"));
            writing.recv().unwrap();

            let (begun, begins) = mpsc::channel();
            let (disabling, asked) = (&saving, &polling);
            let refused = scope.spawn(move || {
                let callback = || {
                    begun.send(this_thread()).unwrap();
                    disabling.disable_and_wait()
                };
                asked.deliver(&Connection::new(1), callback, NOTHING, NOTHING)
            });
            let thread = begins.recv().unwrap();
            while !waits(thread) {
                thread::yield_now();
            }

            // A callback begins right now, and waits for the one that asks.
            let callback = || {
                assert_eq!(doubt(&polling.any()), Some(true));
                drop(answer);
                assert!(Wait::begin(polling.any(), None).is_some());
            };
            saving.callbacks.deliver(&Connection::new(2), callback, NOTHING, NOTHING).unwrap();
            let refusal = refused.join().unwrap().unwrap().unwrap_err();
            assert_eq!(refusal.kind, ExceptionKind::SaveInProgress);
        });
    }

    #[test]
    fn a_thread_serves_its_connection_and_no_later_one() {
        let served = Served::default();
        assert!(served.enter(1).is_none());
        served.begin(1);
        assert!(served.enter(2).is_none());
        drop(served.enter(1).unwrap());
        served.end();
        served.wait(|| panic!("nobody is inside"));

        served.begin(2);
        assert!(served.enter(1).is_none());
        let inside = served.enter(2).unwrap();
        // Over while its thread is inside: whoever makes the next connection waits for it. It has not begun to
        // wait for a callback the first times it is told not to.
        served.end();
        let (left, told) = (AtomicBool::new(false), AtomicU64::new(0));
        thread::scope(|scope| {
            scope.spawn(|| {
                while told.load(Ordering::SeqCst) < 3 {
                    thread::yield_now();
                }
                left.store(true, Ordering::SeqCst);
                drop(inside);
            });
            served.wait(|| {
                told.fetch_add(1, Ordering::SeqCst);
            });
            assert!(left.load(Ordering::SeqCst));
        });
        assert!(served.enter(2).is_none());
        served.begin(3);
        assert!(served.enter(2).is_none());
        assert!(served.enter(3).is_some());
    }
}
