//! One RTI ambassador of the Rust client.
//!
//! The ambassador of the client keeps everything that has state. The services the Java side encodes
//! itself go through it as raw calls, and the callbacks reach the Java side as the messages the RTI sent.

use std::sync::Arc;
use std::time::Duration;

use jni::objects::{JObject, JString, JValue};
use jni::refs::Weak;
use jni::{JavaVM, jni_sig, jni_str};
use microrti_client::embedded::EmbeddedRti;
use microrti_client::proto::{CallRequest, CallResponse, CallbackRequest};
use microrti_client::testing::MockLink;
use microrti_client::{
    CallbackModel, CallbackResult, ConfigurationResult, Credentials, FederateInternalError, FomModule,
    LinkError, LinkFactory, RawJoinResult, ResignAction, RtiAmbassador, RtiConfiguration, RtiError, RtiLink,
    RtiResult, global_connectors,
};
use prost::Message;

use crate::embedded::{SHARED_SCHEME, reach_shared};
use crate::registry::Registry;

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

/// Opens the link of a Connect.
struct Connector(Source);

impl LinkFactory for Connector {
    fn open(&self, configuration: &RtiConfiguration) -> Result<Arc<dyn RtiLink>, LinkError> {
        self.open_selected(configuration).map(|(link, _)| link)
    }

    /// Through the process-wide connectors the scheme of the RTI address may choose the link: the result
    /// of Connect then tells that the address was used (4.2).
    fn open_selected(&self, configuration: &RtiConfiguration) -> Result<(Arc<dyn RtiLink>, bool), LinkError> {
        match &self.0 {
            Source::Embedded(embedded) => embedded.open_selected(configuration),
            Source::Mock(link) => Ok((Arc::clone(link) as Arc<dyn RtiLink>, false)),
            Source::Global => {
                if scheme(configuration.rti_address()).as_deref() == Some(SHARED_SCHEME) {
                    reach_shared();
                }
                global_connectors().open_selected(configuration)
            }
        }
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

/// An RTI ambassador as the Java side sees it.
pub struct Ambassador {
    rti: RtiAmbassador,
    mock: Option<Arc<MockLink>>,
}

impl Ambassador {
    /// A new ambassador, not connected.
    pub fn new(source: Source) -> Self {
        let mock = match &source {
            Source::Mock(mock) => Some(Arc::clone(mock)),
            _ => None,
        };
        Ambassador { rti: RtiAmbassador::with_connector(Connector(source)), mock }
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
        let rti = self.rti.downgrade();
        let federate = move |request: CallbackRequest| {
            let time = rti.upgrade().and_then(|rti| rti.callback_time_implementation_name());
            deliver(&sink, connection, &request.encode_to_vec(), time.as_deref())
        };
        self.rti.connect_raw(federate, CallbackModel::Evoked, configuration, credentials)
    }

    /// Disconnect (4.3).
    pub fn disconnect(&self) -> RtiResult<()> {
        self.rti.disconnect()
    }

    /// Ends the connection without Disconnect, whatever the state of the federate.
    pub fn close(&self) {
        self.rti.close();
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
/// name of the logical time implementation of its times, and reports what the federate ambassador did with
/// it. No Java exception is left pending.
fn deliver(
    sink: &Weak<JObject<'static>>,
    connection: i64,
    request: &[u8],
    time: Option<&str>,
) -> CallbackResult {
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
        Ok(None) => Ok(()),
        Ok(Some(failure)) => Err(FederateInternalError::new(failure)),
        Err(error) => {
            Err(FederateInternalError::new(format!("the callback could not be delivered: {error}")))
        }
    }
}
