//! One RTI ambassador of the Rust client.
//!
//! The ambassador of the client keeps everything that has state. The services the Java side encodes
//! itself go through it as raw calls, and the callbacks reach the Java side as the messages the RTI sent.

use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, PoisonError, Weak as WeakArc};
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
use crate::ending::process_is_ending;
use crate::link::NetworkLink;
use crate::registry::Registry;
use crate::waiting::{Connection, Orders, Wait};

/// The RTI ambassadors the Java side holds.
pub static AMBASSADORS: Registry<Ambassador> = Registry::new("RTI ambassador");

/// Where the links of an ambassador come from.
pub enum Source {
    /// The process-wide connectors, chosen by the scheme of the RTI address.
    Global,
    /// One RTI inside the process, whatever the RTI address.
    Embedded(EmbeddedRti),
    /// A scripted link, for the tests of the Java side: it serves one connection.
    Mock(Arc<MockLink>),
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
            Source::Mock(link) => (Arc::clone(link) as Arc<dyn RtiLink>, false),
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

/// The receiver of the callbacks of one connection. The fields are dropped in this order: the end of the
/// connection is told when the receiver is gone.
struct Receiver<F> {
    deliver: F,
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
        let obey = |orders: Orders| {
            if let Some(rti) = rti {
                if orders.close {
                    rti.close();
                } else if orders.disable {
                    // Who gave the order knows already whether it can be done.
                    let _ = rti.disable_callbacks();
                }
            }
        };
        self.end.0.deliver(|| (self.deliver)(&request.encode_to_vec(), time.as_deref()), obey).flatten()
    }
}

/// An RTI ambassador as the Java side sees it.
///
/// What waits for the callback in progress goes through [`Wait`]. When that would close a circle, the
/// callback in progress gets [`Orders`] in place of the wait. The Java side lets one Connect, Disconnect or
/// Close in at a time, and announces its wait for that as well (`Native.waitBegin`).
pub struct Ambassador {
    rti: RtiAmbassador,
    mock: Option<Arc<MockLink>>,
    opened: Arc<Opened>,
    /// The connections made so far and the one of a Connect in progress, without those that are over.
    connections: Mutex<Vec<Arc<Connection>>>,
}

impl Ambassador {
    /// A new ambassador, not connected.
    pub fn new(source: Source) -> Self {
        let mock = match &source {
            Source::Mock(mock) => Some(Arc::clone(mock)),
            _ => None,
        };
        let opened = Arc::<Opened>::default();
        Ambassador {
            rti: RtiAmbassador::with_connector(Connector { source, opened: Arc::clone(&opened) }),
            mock,
            opened,
            connections: Mutex::default(),
        }
    }

    /// The scripted link of an ambassador made for the tests.
    pub fn mock(&self) -> RtiResult<&MockLink> {
        self.mock.as_deref().ok_or_else(|| RtiError::internal("this RTI ambassador has no scripted link"))
    }

    /// Connect (4.2). The callbacks of the connection go to the Java object `sink`, held weakly: its
    /// method `deliver(long, byte[], String)` receives `connection`, each callback request, as the RTI sent
    /// it, and the name of the logical time implementation its times are in (null before the first Join of
    /// the connection), which the client fixes for each callback: the one of the Join the callback belongs
    /// to, also while a Join is returning and after a resignation.
    ///
    /// The client is always connected in the EVOKED callback model: callbacks are delivered inside
    /// [`Ambassador::evoke`], on the Java thread that invokes it.
    pub fn connect(
        &self,
        sink: Weak<JObject<'static>>,
        connection: i64,
        configuration: Option<&RtiConfiguration>,
        credentials: Option<&Credentials>,
    ) -> RtiResult<ConfigurationResult> {
        self.connect_to(
            move |request, time| deliver(&sink, connection, request, time),
            configuration,
            credentials,
        )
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
        // For the callback in progress of a connection that was lost. Those of the new one may begin before
        // Connect has returned: nobody waits for them here.
        let _wait = Wait::begin(self.connections()).ok_or_else(|| self.circle())?;
        let connection = Arc::<Connection>::default();
        self.connections.lock().unwrap_or_else(PoisonError::into_inner).push(Arc::clone(&connection));
        let rti = self.rti.downgrade();
        let opened = Arc::clone(&self.opened);
        let receiver = Receiver { deliver, end: SetWhenDropped(Arc::clone(&connection)) };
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

    /// Why a Connect that would close a circle fails. A connected ambassador refuses, whoever waits for whom
    /// (4.2.5). Asked only in a circle: to ask takes note of a loss, and a Connect that goes on after that
    /// would do away with its Connection Lost.
    fn circle(&self) -> RtiError {
        if self.rti.is_connected() {
            RtiError::new(ExceptionKind::AlreadyConnected, "this RTI ambassador is already connected")
        } else {
            RtiError::internal("the callback in progress of the last connection waits for this one")
        }
    }

    /// Disconnect (4.3). Returns what [`Ambassador::close`] does.
    pub fn disconnect(&self) -> RtiResult<bool> {
        if self.within_callback() {
            // For the client to refuse (12.8).
            return self.rti.disconnect().map(|()| false);
        }
        self.ask_to_disconnect()?;
        Ok(self.close())
    }

    /// Ends the connection without Disconnect, whatever the state of the federate. Returns whether the
    /// callbacks are over: not when a callback of this ambassador calls, or one the callback in progress
    /// waits for. The callback in progress then has the rest done when it returns.
    pub fn close(&self) -> bool {
        if self.within_callback() {
            self.rti.close();
            return false;
        }
        loop {
            if self.finish() {
                return true;
            }
            if self.leave() {
                return false;
            }
        }
    }

    /// Begins to wait for the callback in progress on behalf of the Java side, until [`Wait::end`]; returns
    /// false when that would close a circle.
    pub fn wait_begin(&self) -> bool {
        Wait::begin(self.connections()).map(Wait::keep).is_some()
    }

    /// Ends the connection and waits for its receiver to go; returns false when that would close a circle, with
    /// no more than the callbacks stopped.
    fn finish(&self) -> bool {
        let connections = self.mute();
        let Some(_wait) = Wait::begin(connections.clone()) else { return false };
        self.rti.close();
        // The client lets go of the receiver, but the thread that was delivering the last callback may be
        // the one that drops it, a moment after the client tells that the connection has ended.
        for connection in connections.iter().filter(|connection| connection.made.load(Ordering::SeqCst)) {
            connection.over.wait();
        }
        true
    }

    /// Ends the connection now and leaves the rest to the callback in progress; returns false when there is
    /// none any more, with no more than the callbacks stopped.
    fn leave(&self) -> bool {
        let connections = self.mute();
        let left = connections.iter().any(|connection| connection.order(|orders| orders.close = true));
        if left {
            if let Some(link) = self.opened.link() {
                link.close();
            }
            // The client notices: services fail with NotConnected from here on.
            let _ = self.rti.is_connected();
        }
        left
    }

    /// Stops the callbacks of the connections, which are about to end, and returns them. First of all: once a
    /// [`Wait`] has begun, the callback in progress may see a circle, return, and make room for another.
    fn mute(&self) -> Vec<Arc<Connection>> {
        let connections = self.connections();
        connections.iter().for_each(|connection| connection.mute());
        connections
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
    pub fn connections(&self) -> Vec<Arc<Connection>> {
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
            match Wait::begin(self.connections()) {
                None => return Ok(false),
                wait => wait,
            }
        };
        match maximum {
            None => self.rti.evoke_callback(minimum),
            Some(maximum) => self.rti.evoke_multiple_callbacks(minimum, maximum),
        }
    }

    /// Enable Callbacks (10.59).
    pub fn enable_callbacks(&self) -> RtiResult<()> {
        self.rti.enable_callbacks()?;
        self.order(|orders| orders.disable = false);
        Ok(())
    }

    /// Disable Callbacks (10.60). Waits for the callback in progress on another thread, unless that one
    /// waits for the calling one: it then disables the callbacks itself, before another can begin.
    pub fn disable_callbacks(&self) -> RtiResult<()> {
        if self.within_callback() {
            return self.rti.disable_callbacks();
        }
        loop {
            if let Some(_wait) = Wait::begin(self.connections()) {
                return self.rti.disable_callbacks();
            }
            // Refused during a save or a restore like Disable Callbacks, but without waiting. No callback
            // can begin before the one in progress has returned, enabled or not.
            self.rti.enable_callbacks()?;
            if self.order(|orders| orders.disable = true) {
                return Ok(());
            }
        }
    }

    /// Changes the orders of the callback in progress; returns false when there is none.
    fn order(&self, change: impl Fn(&mut Orders)) -> bool {
        self.connections().iter().any(|connection| connection.order(&change))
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
