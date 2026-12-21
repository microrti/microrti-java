//! One RTI ambassador of the Rust client with the link its Connect opened.
//!
//! The ambassador of the client keeps everything that has state. The link is kept beside it for the
//! services the Java side encodes itself: they are exchanged on the link directly, and a fault they meet is
//! shown to the ambassador, which then behaves as if the service had gone through it.

use std::sync::{Arc, Mutex, PoisonError};
use std::time::Duration;

use jni::objects::{JObject, JString, JValue};
use jni::refs::Weak;
use jni::{JavaVM, jni_sig, jni_str};
use microrti_client::embedded::EmbeddedRti;
use microrti_client::proto::call_request::CallRequest as Call;
use microrti_client::proto::{CallRequest, CallResponse};
use microrti_client::testing::MockLink;
use microrti_client::{
    Callback, CallbackFn, CallbackModel, CallbackResult, ConfigurationResult, ConfigurationUsage,
    Credentials, ExceptionKind, FederateInternalError, FomModule, JoinResult, LinkCallback, LinkError,
    LinkFactory, LinkState, ResignAction, RtiAmbassador, RtiConfiguration, RtiError, RtiLink, RtiResult,
    global_connectors,
};
use prost::Message;

use crate::embedded::{SHARED_SCHEME, shared};
use crate::registry::Registry;

/// The RTI ambassadors the Java side holds.
pub static AMBASSADORS: Registry<Ambassador> = Registry::new("RTI ambassador");

/// The link of the current connection, shared with the connector that opens it.
type LinkSlot = Arc<Mutex<Option<Arc<dyn RtiLink>>>>;

/// Where the links of an ambassador come from.
pub enum Source {
    /// The process-wide connectors, chosen by the scheme of the RTI address.
    Global,
    /// One RTI inside the process, whatever the RTI address.
    Embedded(EmbeddedRti),
    /// A scripted link, for the tests of the Java side: it serves one connection.
    Mock(Arc<MockLink>),
}

/// Opens the link of a Connect and keeps it for the direct calls.
struct Connector {
    source: Source,
    slot: LinkSlot,
}

impl LinkFactory for Connector {
    fn open(&self, configuration: &RtiConfiguration) -> Result<Arc<dyn RtiLink>, LinkError> {
        let link = match &self.source {
            Source::Embedded(embedded) => embedded.open(configuration)?,
            Source::Mock(link) => Arc::clone(link) as Arc<dyn RtiLink>,
            Source::Global => {
                let scheme = scheme(configuration.rti_address());
                if scheme.as_deref() == Some(SHARED_SCHEME) && !registered(SHARED_SCHEME) {
                    shared();
                }
                let link = global_connectors().open(configuration)?;
                // The ambassador of the client cannot know that the address chose the connector, since
                // this connector is the only one it sees: the link says so in its place (4.2).
                match scheme {
                    Some(scheme) if registered(&scheme) => Arc::new(ChosenByAddress(link)),
                    _ => link,
                }
            }
        };
        *self.slot.lock().unwrap_or_else(PoisonError::into_inner) = Some(Arc::clone(&link));
        Ok(link)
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

fn registered(scheme: &str) -> bool {
    global_connectors().schemes().iter().any(|known| known == scheme)
}

/// A link whose connector was chosen by the scheme of the RTI address: the address was used.
struct ChosenByAddress(Arc<dyn RtiLink>);

impl RtiLink for ChosenByAddress {
    fn call(&self, request: CallRequest) -> Result<CallResponse, LinkError> {
        self.0.call(request)
    }

    fn call_timeout(
        &self,
        request: CallRequest,
        timeout: Duration,
    ) -> Result<Option<CallResponse>, LinkError> {
        self.0.call_timeout(request, timeout)
    }

    fn next_callback(&self, timeout: Option<Duration>) -> Result<Option<LinkCallback>, LinkError> {
        self.0.next_callback(timeout)
    }

    fn respond(&self, id: u64, response: microrti_client::proto::CallbackResponse) -> Result<(), LinkError> {
        self.0.respond(id, response)
    }

    fn state(&self) -> LinkState {
        self.0.state()
    }

    fn close(&self) {
        self.0.close();
    }

    fn configuration_usage(&self) -> ConfigurationUsage {
        let mut usage = self.0.configuration_usage();
        usage.address_used = true;
        usage
    }
}

fn not_connected(details: impl Into<String>) -> RtiError {
    RtiError::new(ExceptionKind::NotConnected, details)
}

/// An RTI ambassador as the Java side sees it.
pub struct Ambassador {
    rti: RtiAmbassador,
    link: LinkSlot,
    mock: Option<Arc<MockLink>>,
}

impl Ambassador {
    /// A new ambassador, not connected.
    pub fn new(source: Source) -> Self {
        let link = LinkSlot::default();
        let mock = match &source {
            Source::Mock(mock) => Some(Arc::clone(mock)),
            _ => None,
        };
        let rti = RtiAmbassador::with_connector(Connector { source, slot: Arc::clone(&link) });
        Ambassador { rti, link, mock }
    }

    /// The scripted link of an ambassador made for the tests.
    pub fn mock(&self) -> RtiResult<&MockLink> {
        self.mock.as_deref().ok_or_else(|| RtiError::internal("this RTI ambassador has no scripted link"))
    }

    /// Connect (4.2). The callbacks of the connection go to the Java object `sink`, held weakly: its
    /// method `deliver(long, byte[])` receives `connection` and each callback request.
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
        let federate = CallbackFn::new(move |callback: Callback| deliver(&sink, connection, &callback));
        let model = CallbackModel::Evoked;
        match (configuration, credentials) {
            (None, None) => self.rti.connect(federate, model),
            (None, Some(credentials)) => self.rti.connect_with_credentials(federate, model, credentials),
            (Some(configuration), None) => {
                self.rti.connect_with_configuration(federate, model, configuration)
            }
            (Some(configuration), Some(credentials)) => self.rti.connect_with_configuration_and_credentials(
                federate,
                model,
                configuration,
                credentials,
            ),
        }
    }

    /// Disconnect (4.3).
    pub fn disconnect(&self) -> RtiResult<()> {
        self.rti.disconnect()?;
        self.forget_link();
        Ok(())
    }

    /// Ends the connection without Disconnect, whatever the state of the federate.
    pub fn close(&self) {
        self.rti.close();
        self.forget_link();
    }

    fn forget_link(&self) {
        let link = self.link.lock().unwrap_or_else(PoisonError::into_inner).take();
        drop(link);
    }

    /// Join Federation Execution (4.11), with the optional federate name and FOM modules.
    pub fn join(
        &self,
        federate_name: Option<&str>,
        federate_type: &str,
        federation_name: &str,
        modules: Option<&[FomModule]>,
    ) -> RtiResult<JoinResult> {
        match (federate_name, modules) {
            (None, None) => self.rti.join_federation_execution(federate_type, federation_name),
            (None, Some(modules)) => {
                self.rti.join_federation_execution_with_modules(federate_type, federation_name, modules)
            }
            (Some(name), None) => {
                self.rti.join_federation_execution_with_name(name, federate_type, federation_name)
            }
            (Some(name), Some(modules)) => self.rti.join_federation_execution_with_name_and_modules(
                name,
                federate_type,
                federation_name,
                modules,
            ),
        }
    }

    /// Resign Federation Execution (4.12).
    pub fn resign(&self, action: ResignAction) -> RtiResult<()> {
        self.rti.resign_federation_execution(action)
    }

    /// Evoke Callback (10.57) without `maximum`, Evoke Multiple Callbacks (10.58) with it.
    pub fn evoke(&self, minimum: Duration, maximum: Option<Duration>) -> RtiResult<bool> {
        match maximum {
            None => self.rti.evoke_callback(minimum),
            Some(maximum) => self.rti.evoke_multiple_callbacks(minimum, maximum),
        }
    }

    /// Enable Callbacks (10.59).
    pub fn enable_callbacks(&self) -> RtiResult<()> {
        self.rti.enable_callbacks()
    }

    /// Disable Callbacks (10.60).
    pub fn disable_callbacks(&self) -> RtiResult<()> {
        self.rti.disable_callbacks()
    }

    /// 0 when not connected, 1 when connected, 2 when joined to a federation execution.
    pub fn state(&self) -> i32 {
        if !self.rti.is_connected() {
            0
        } else if self.rti.time_kind().is_ok() {
            2
        } else {
            1
        }
    }

    /// Exchanges on the link one service the Java side encoded. An exception of the RTI is a successful
    /// exchange: it comes back as the `ExceptionData` alternative of the response.
    ///
    /// The services whose outcome the ambassador of the client must know are refused here: they have
    /// methods of their own.
    pub fn call(&self, request: CallRequest) -> RtiResult<CallResponse> {
        match &request.call_request {
            None => return Err(RtiError::internal("call request without a known alternative")),
            Some(
                Call::ConnectRequest(_)
                | Call::ConnectWithCredentialsRequest(_)
                | Call::ConnectWithConfigurationRequest(_)
                | Call::ConnectWithConfigurationAndCredentialsRequest(_)
                | Call::DisconnectRequest(_)
                | Call::JoinFederationExecutionRequest(_)
                | Call::JoinFederationExecutionWithModulesRequest(_)
                | Call::JoinFederationExecutionWithNameRequest(_)
                | Call::JoinFederationExecutionWithNameAndModulesRequest(_)
                | Call::ResignFederationExecutionRequest(_),
            ) => return Err(RtiError::internal("this service is not exchanged as a raw call request")),
            Some(_) => {}
        }
        // Also notices a fault the link reported since the last exchange.
        if !self.rti.is_connected() {
            return Err(not_connected("not connected to an RTI"));
        }
        let link = self.link.lock().unwrap_or_else(PoisonError::into_inner).clone();
        let Some(link) = link else {
            return Err(not_connected("not connected to an RTI"));
        };
        match link.call(request) {
            Ok(response) => Ok(response),
            Err(LinkError::Lost(reason)) => {
                // The ambassador looks at the link and leaves the Connected state: the federate is told
                // with Connection Lost (4.4), once.
                let _ = self.rti.is_connected();
                Err(not_connected(format!("connection lost: {reason}")))
            }
            Err(LinkError::Closed) => Err(not_connected("the link to the RTI is closed")),
            Err(error) => Err(RtiError::internal(error.to_string())),
        }
    }
}

/// Hands one callback to the Java side, on the Java thread that is inside Evoke Callback, and reports
/// what the federate ambassador did with it. No Java exception is left pending.
fn deliver(sink: &Weak<JObject<'static>>, connection: i64, callback: &Callback) -> CallbackResult {
    let request = callback.encode().encode_to_vec();
    let delivered = JavaVM::singleton().and_then(|vm| {
        vm.with_local_frame(8, |env| -> jni::errors::Result<Option<String>> {
            let Some(target) = sink.upgrade_local(env)? else {
                return Ok(Some("the RTI ambassador of this connection is gone".to_owned()));
            };
            let bytes = env.byte_array_from_slice(&request)?;
            let failure = env.call_method(
                &target,
                jni_str!("deliver"),
                jni_sig!((connection: jlong, request: jbyte[]) -> JString),
                &[JValue::Long(connection), JValue::Object(&bytes)],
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
        Ok(None) => Ok(()),
        Ok(Some(failure)) => Err(FederateInternalError::new(failure)),
        Err(error) => {
            Err(FederateInternalError::new(format!("the callback could not be delivered: {error}")))
        }
    }
}
