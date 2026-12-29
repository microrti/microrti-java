//! The native methods of the Java class `org.microrti.internal.Native`, one function each.
//!
//! Every function is exported by `native_method!`, which also catches a panic and checks, the first time
//! the function runs, that it is called as the static method it was declared to be. An error leaves as a
//! `NativeException` ([`ThrowNative`]). Arguments are read first, then the client is called, then the
//! result is built: the client may deliver callbacks into Java in between.

use std::time::Duration;

use jni::objects::{JByteArray, JClass, JObject, JString};
use jni::sys::{jboolean, jdouble, jint, jlong};
use jni::{Env, NativeMethod, native_method};
use microrti_client::embedded::{EmbeddedRti, FomUrlPolicy, RtiConfig};
use microrti_client::proto;
use microrti_client::{
    Credentials, FomModule, HLA_VERSION, ResignAction, RtiConfiguration, RtiError, request_name,
};
use prost::Message;

use crate::ambassador::{AMBASSADORS, Ambassador, Script, Source};
use crate::embedded::{self, EMBEDDED, is_shared, shared};
use crate::ending;
use crate::errors::{Outcome, ThrowNative, internal};
use crate::link;
use crate::waiting::Wait;

/// Declares one static native method of `org.microrti.internal.Native`.
macro_rules! native {
    ($($signature:tt)*) => {
        native_method! {
            java_type = "org.microrti.internal.Native",
            error_policy = ThrowNative,
            static extern fn $($signature)*,
        }
    };
}

/// Every native method, as it would be registered by hand; the library exports them by name.
pub const METHODS: &[NativeMethod] = &[
    native!(version() -> JString),
    native!(hla_version() -> JString),
    native!(ambassador_new() -> jlong),
    native!(ambassador_new_embedded(embedded: jlong) -> jlong),
    native!(ambassador_free(ambassador: jlong)),
    native!(connect(ambassador: jlong, sink: JObject, connection: jlong, configuration: jbyte[], credentials: jbyte[]) -> jbyte[]),
    native!(disconnect(ambassador: jlong, turn: jboolean) -> jboolean),
    native!(close(ambassador: jlong, turn: jboolean) -> jboolean),
    native!(delivering() -> jboolean),
    native!(take_turn(ambassador: jlong) -> jboolean),
    native!(leave_turn(ambassador: jlong)),
    native!(has_connection(ambassador: jlong) -> jboolean),
    native!(end_connections(limit: jdouble)),
    native!(join(ambassador: jlong, federate_name: JString, federate_type: JString, federation_name: JString, modules: jbyte[]) -> jbyte[]),
    native!(resign(ambassador: jlong, action: jint)),
    native!(evoke_callback(ambassador: jlong, minimum: jdouble) -> jboolean),
    native!(evoke_multiple_callbacks(ambassador: jlong, minimum: jdouble, maximum: jdouble) -> jboolean),
    native!(serve(ambassador: jlong, connection: jlong, slice: jdouble) -> jboolean),
    native!(enable_callbacks(ambassador: jlong)),
    native!(disable_callbacks(ambassador: jlong)),
    native!(state(ambassador: jlong) -> jint),
    native!(within_callback(ambassador: jlong) -> jboolean),
    native!(call(ambassador: jlong, request: jbyte[]) -> jbyte[]),
    native!(embedded_new(password: JString, tick_period: jdouble) -> jlong),
    native!(embedded_shared() -> jlong),
    native!(embedded_free(embedded: jlong)),
    native!(embedded_register(embedded: jlong, scheme: JString)),
    native!(embedded_unregister(embedded: jlong, scheme: JString) -> jboolean),
    native!(embedded_set_fom_url_policy(embedded: jlong, kind: jint, directory: JString)),
    native!(embedded_fom_url_policy(embedded: jlong) -> JString),
    native!(embedded_set_fom_url_timeout(embedded: jlong, timeout: jdouble)),
    native!(embedded_fom_url_timeout(embedded: jlong) -> jdouble),
    native!(mock_new() -> jlong),
    native!(mock_renew(ambassador: jlong)),
    native!(mock_push_reply(ambassador: jlong, response: jbyte[])),
    native!(mock_push_exception(ambassador: jlong, name: JString, details: JString)),
    native!(mock_push_no_reply(ambassador: jlong)),
    native!(mock_push_callback(ambassador: jlong, request: jbyte[])),
    native!(mock_lose_connection(ambassador: jlong, fault: JString)),
    native!(mock_take_requests(ambassador: jlong) -> JString),
    native!(mock_callback_responses(ambassador: jlong) -> jbyte[]),
    native!(live_ambassadors() -> jint),
    native!(live_embedded() -> jint),
    native!(waits() -> jint),
];

// ---- Arguments and results ----

fn text(env: &Env<'_>, value: &JString<'_>, what: &str) -> Outcome<String> {
    if value.is_null() {
        return Err(internal(format!("{what} is null")));
    }
    Ok(value.try_to_string(env)?)
}

fn optional_text(env: &Env<'_>, value: &JString<'_>) -> Outcome<Option<String>> {
    if value.is_null() { Ok(None) } else { Ok(Some(value.try_to_string(env)?)) }
}

fn optional_bytes(env: &Env<'_>, value: &JByteArray<'_>) -> Outcome<Option<Vec<u8>>> {
    if value.is_null() { Ok(None) } else { Ok(Some(env.convert_byte_array(value)?)) }
}

fn decode<M: Message + Default>(bytes: &[u8], what: &str) -> Outcome<M> {
    M::decode(bytes).map_err(|error| internal(format!("malformed {what}: {error}")))
}

/// A duration given in seconds: nothing for a negative number or one that is no number, without end for
/// one too long to be represented.
fn seconds(value: f64) -> Duration {
    if value.is_nan() || value <= 0.0 {
        Duration::ZERO
    } else {
        Duration::try_from_secs_f64(value).unwrap_or(Duration::MAX)
    }
}

fn count(value: usize) -> jint {
    jint::try_from(value).unwrap_or(jint::MAX)
}

// ---- The library ----

fn version<'local>(env: &mut Env<'local>, _class: JClass<'local>) -> Outcome<JString<'local>> {
    Ok(JString::from_str(env, env!("CARGO_PKG_VERSION"))?)
}

fn hla_version<'local>(env: &mut Env<'local>, _class: JClass<'local>) -> Outcome<JString<'local>> {
    Ok(JString::from_str(env, HLA_VERSION)?)
}

// ---- RTI ambassadors ----

fn ambassador_new<'local>(_env: &mut Env<'local>, _class: JClass<'local>) -> Outcome<jlong> {
    Ok(AMBASSADORS.insert(Ambassador::new(Source::Global)))
}

fn ambassador_new_embedded<'local>(
    _env: &mut Env<'local>,
    _class: JClass<'local>,
    embedded: jlong,
) -> Outcome<jlong> {
    let rti = EMBEDDED.get(embedded)?;
    Ok(AMBASSADORS.insert(Ambassador::new(Source::Embedded(EmbeddedRti::clone(&rti)))))
}

fn ambassador_free<'local>(_env: &mut Env<'local>, _class: JClass<'local>, ambassador: jlong) -> Outcome<()> {
    // Dropping the ambassador ends its connection, like `close`.
    drop(AMBASSADORS.remove(ambassador));
    Ok(())
}

fn connect<'local>(
    env: &mut Env<'local>,
    _class: JClass<'local>,
    ambassador: jlong,
    sink: JObject<'local>,
    connection: jlong,
    configuration: JByteArray<'local>,
    credentials: JByteArray<'local>,
) -> Outcome<JByteArray<'local>> {
    let ambassador = AMBASSADORS.get(ambassador)?;
    if sink.is_null() {
        return Err(internal("the receiver of the callbacks is null"));
    }
    let sink = env.new_weak_ref(&sink)?;
    let configuration = match optional_bytes(env, &configuration)? {
        Some(bytes) => {
            let wire: proto::RtiConfiguration = decode(&bytes, "RTI configuration")?;
            Some(
                RtiConfiguration::new()
                    .with_configuration_name(wire.configuration_name)
                    .with_rti_address(wire.rti_address)
                    .with_additional_settings(wire.additional_settings),
            )
        }
        None => None,
    };
    let credentials = match optional_bytes(env, &credentials)? {
        Some(bytes) => {
            let wire: proto::Credentials = decode(&bytes, "credentials")?;
            Some(Credentials::new(wire.r#type, wire.data))
        }
        None => None,
    };
    let result = ambassador.connect(sink, connection, configuration.as_ref(), credentials.as_ref())?;
    let wire = proto::ConfigurationResult {
        configuration_used: result.configuration_used,
        address_used: result.address_used,
        additional_settings_result_code: result.additional_settings_result_code.to_i32(),
        message: result.message,
    };
    Ok(env.byte_array_from_slice(&wire.encode_to_vec())?)
}

fn disconnect<'local>(
    _env: &mut Env<'local>,
    _class: JClass<'local>,
    ambassador: jlong,
    turn: jboolean,
) -> Outcome<jboolean> {
    Ok(AMBASSADORS.get(ambassador)?.disconnect(turn)?)
}

fn close<'local>(
    _env: &mut Env<'local>,
    _class: JClass<'local>,
    ambassador: jlong,
    turn: jboolean,
) -> Outcome<jboolean> {
    Ok(AMBASSADORS.get(ambassador)?.close(turn))
}

fn delivering<'local>(_env: &mut Env<'local>, _class: JClass<'local>) -> Outcome<jboolean> {
    Ok(ending::delivering())
}

fn take_turn<'local>(_env: &mut Env<'local>, _class: JClass<'local>, ambassador: jlong) -> Outcome<jboolean> {
    Ok(AMBASSADORS.get(ambassador)?.take_turn())
}

fn leave_turn<'local>(_env: &mut Env<'local>, _class: JClass<'local>, ambassador: jlong) -> Outcome<()> {
    AMBASSADORS.get(ambassador)?.leave_turn();
    Ok(())
}

fn has_connection<'local>(
    _env: &mut Env<'local>,
    _class: JClass<'local>,
    ambassador: jlong,
) -> Outcome<jboolean> {
    Ok(AMBASSADORS.get(ambassador)?.has_connection())
}

fn end_connections<'local>(_env: &mut Env<'local>, _class: JClass<'local>, limit: jdouble) -> Outcome<()> {
    link::end_connections(seconds(limit));
    Ok(())
}

fn join<'local>(
    env: &mut Env<'local>,
    _class: JClass<'local>,
    ambassador: jlong,
    federate_name: JString<'local>,
    federate_type: JString<'local>,
    federation_name: JString<'local>,
    modules: JByteArray<'local>,
) -> Outcome<JByteArray<'local>> {
    let ambassador = AMBASSADORS.get(ambassador)?;
    let federate_name = optional_text(env, &federate_name)?;
    let federate_type = text(env, &federate_type, "the federate type")?;
    let federation_name = text(env, &federation_name, "the federation name")?;
    let modules = match optional_bytes(env, &modules)? {
        Some(bytes) => {
            let wire: proto::FomModuleSet = decode(&bytes, "set of FOM modules")?;
            Some(wire.fom_module.into_iter().map(fom_module).collect::<Outcome<Vec<_>>>()?)
        }
        None => None,
    };
    let joined =
        ambassador.join(federate_name.as_deref(), &federate_type, &federation_name, modules.as_deref())?;
    let wire = proto::JoinResult {
        federate_handle: Some(proto::FederateHandle { data: joined.federate_handle.encode() }),
        logical_time_implementation_name: joined.logical_time_implementation_name,
    };
    Ok(env.byte_array_from_slice(&wire.encode_to_vec())?)
}

/// The module designator of the client for one of the Federate Protocol (12.13.3.3 a).
fn fom_module(wire: proto::FomModule) -> Outcome<FomModule> {
    use proto::fom_module::FomModule as Wire;
    match wire.fom_module {
        Some(Wire::File(file)) => Ok(FomModule::content(file.name, file.content)),
        Some(Wire::CompressedModule(archive)) => Ok(FomModule::compressed(archive)),
        Some(Wire::Url(url)) => Ok(FomModule::url(url)),
        None => Err(internal("FOM module without a known alternative")),
    }
}

fn resign<'local>(
    _env: &mut Env<'local>,
    _class: JClass<'local>,
    ambassador: jlong,
    action: jint,
) -> Outcome<()> {
    let action = ResignAction::try_from(action)?;
    Ok(AMBASSADORS.get(ambassador)?.resign(action)?)
}

fn evoke_callback<'local>(
    _env: &mut Env<'local>,
    _class: JClass<'local>,
    ambassador: jlong,
    minimum: jdouble,
) -> Outcome<jboolean> {
    Ok(AMBASSADORS.get(ambassador)?.evoke(seconds(minimum), None)?)
}

fn evoke_multiple_callbacks<'local>(
    _env: &mut Env<'local>,
    _class: JClass<'local>,
    ambassador: jlong,
    minimum: jdouble,
    maximum: jdouble,
) -> Outcome<jboolean> {
    Ok(AMBASSADORS.get(ambassador)?.evoke(seconds(minimum), Some(seconds(maximum)))?)
}

fn serve<'local>(
    _env: &mut Env<'local>,
    _class: JClass<'local>,
    ambassador: jlong,
    connection: jlong,
    slice: jdouble,
) -> Outcome<jboolean> {
    Ok(AMBASSADORS.get(ambassador)?.serve(connection, seconds(slice))?)
}

fn enable_callbacks<'local>(
    _env: &mut Env<'local>,
    _class: JClass<'local>,
    ambassador: jlong,
) -> Outcome<()> {
    Ok(AMBASSADORS.get(ambassador)?.enable_callbacks()?)
}

fn disable_callbacks<'local>(
    _env: &mut Env<'local>,
    _class: JClass<'local>,
    ambassador: jlong,
) -> Outcome<()> {
    Ok(AMBASSADORS.get(ambassador)?.disable_callbacks()?)
}

fn state<'local>(_env: &mut Env<'local>, _class: JClass<'local>, ambassador: jlong) -> Outcome<jint> {
    Ok(AMBASSADORS.get(ambassador)?.state())
}

fn within_callback<'local>(
    _env: &mut Env<'local>,
    _class: JClass<'local>,
    ambassador: jlong,
) -> Outcome<jboolean> {
    Ok(AMBASSADORS.get(ambassador)?.within_callback())
}

fn call<'local>(
    env: &mut Env<'local>,
    _class: JClass<'local>,
    ambassador: jlong,
    request: JByteArray<'local>,
) -> Outcome<JByteArray<'local>> {
    let ambassador = AMBASSADORS.get(ambassador)?;
    if request.is_null() {
        return Err(internal("the call request is null"));
    }
    let request: proto::CallRequest = decode(&env.convert_byte_array(&request)?, "call request")?;
    let response = ambassador.call(request)?;
    Ok(env.byte_array_from_slice(&response.encode_to_vec())?)
}

// ---- Embedded RTIs ----

fn embedded_new<'local>(
    env: &mut Env<'local>,
    _class: JClass<'local>,
    password: JString<'local>,
    tick_period: jdouble,
) -> Outcome<jlong> {
    let config = match optional_text(env, &password)? {
        Some(password) => RtiConfig::with_password(password),
        None => RtiConfig::default(),
    };
    let rti = if tick_period.is_nan() || tick_period <= 0.0 {
        EmbeddedRti::new(config)
    } else {
        EmbeddedRti::with_tick_period(config, seconds(tick_period))
    };
    Ok(EMBEDDED.insert(rti))
}

fn embedded_shared<'local>(_env: &mut Env<'local>, _class: JClass<'local>) -> Outcome<jlong> {
    Ok(shared())
}

fn embedded_free<'local>(_env: &mut Env<'local>, _class: JClass<'local>, embedded: jlong) -> Outcome<()> {
    // The process-wide RTI stays: federates reach it by its address at any time.
    if !is_shared(embedded) {
        drop(EMBEDDED.remove(embedded));
    }
    Ok(())
}

fn embedded_register<'local>(
    env: &mut Env<'local>,
    _class: JClass<'local>,
    embedded: jlong,
    scheme: JString<'local>,
) -> Outcome<()> {
    let scheme = text(env, &scheme, "the address scheme")?;
    embedded::register(&*EMBEDDED.get(embedded)?, &scheme);
    Ok(())
}

/// Removes the registration of the RTI for an address scheme; false when the scheme does not lead to it.
fn embedded_unregister<'local>(
    env: &mut Env<'local>,
    _class: JClass<'local>,
    embedded: jlong,
    scheme: JString<'local>,
) -> Outcome<jboolean> {
    let scheme = text(env, &scheme, "the address scheme")?;
    Ok(embedded::unregister(&*EMBEDDED.get(embedded)?, &scheme))
}

fn embedded_set_fom_url_policy<'local>(
    env: &mut Env<'local>,
    _class: JClass<'local>,
    embedded: jlong,
    kind: jint,
    directory: JString<'local>,
) -> Outcome<()> {
    let rti = EMBEDDED.get(embedded)?;
    let policy = match kind {
        0 => FomUrlPolicy::unrestricted(),
        1 => FomUrlPolicy::refused(),
        2 => {
            let directory = text(env, &directory, "the directory of the FOM modules")?;
            FomUrlPolicy::directory(&directory)
                .map_err(|error| RtiError::internal(format!("{directory}: {error}")))?
        }
        other => return Err(internal(format!("unknown FOM URL policy {other}"))),
    };
    rti.set_fom_url_policy(policy);
    Ok(())
}

fn embedded_fom_url_policy<'local>(
    env: &mut Env<'local>,
    _class: JClass<'local>,
    embedded: jlong,
) -> Outcome<JString<'local>> {
    let reader = EMBEDDED.get(embedded)?.fom_url_reader();
    let policy = reader.policy();
    let description = match policy.directory_path() {
        Some(directory) => format!("directory\n{}", dunce::simplified(directory).display()),
        None if policy.is_refused() => "refused".to_owned(),
        None => "unrestricted".to_owned(),
    };
    Ok(JString::from_str(env, description)?)
}

fn embedded_set_fom_url_timeout<'local>(
    _env: &mut Env<'local>,
    _class: JClass<'local>,
    embedded: jlong,
    timeout: jdouble,
) -> Outcome<()> {
    let rti = EMBEDDED.get(embedded)?;
    rti.set_fom_url_reader(rti.fom_url_reader().with_timeout(seconds(timeout)));
    Ok(())
}

fn embedded_fom_url_timeout<'local>(
    _env: &mut Env<'local>,
    _class: JClass<'local>,
    embedded: jlong,
) -> Outcome<jdouble> {
    Ok(EMBEDDED.get(embedded)?.fom_url_reader().timeout().as_secs_f64())
}

// ---- For the tests of the Java side: an RTI ambassador on a scripted link ----

fn mock_new<'local>(_env: &mut Env<'local>, _class: JClass<'local>) -> Outcome<jlong> {
    Ok(AMBASSADORS.insert(Ambassador::new(Source::Mock(Script::new()))))
}

fn mock_renew<'local>(_env: &mut Env<'local>, _class: JClass<'local>, ambassador: jlong) -> Outcome<()> {
    Ok(AMBASSADORS.get(ambassador)?.renew_mock()?)
}

fn mock_push_reply<'local>(
    env: &mut Env<'local>,
    _class: JClass<'local>,
    ambassador: jlong,
    response: JByteArray<'local>,
) -> Outcome<()> {
    let ambassador = AMBASSADORS.get(ambassador)?;
    let response: proto::CallResponse = decode(&env.convert_byte_array(&response)?, "call response")?;
    ambassador.mock()?.push_raw_reply(response);
    Ok(())
}

fn mock_push_exception<'local>(
    env: &mut Env<'local>,
    _class: JClass<'local>,
    ambassador: jlong,
    name: JString<'local>,
    details: JString<'local>,
) -> Outcome<()> {
    let ambassador = AMBASSADORS.get(ambassador)?;
    let name = text(env, &name, "the exception name")?;
    let details = text(env, &details, "the details")?;
    ambassador.mock()?.push_exception(&name, &details);
    Ok(())
}

fn mock_push_no_reply<'local>(
    _env: &mut Env<'local>,
    _class: JClass<'local>,
    ambassador: jlong,
) -> Outcome<()> {
    AMBASSADORS.get(ambassador)?.mock()?.push_no_reply();
    Ok(())
}

fn mock_push_callback<'local>(
    env: &mut Env<'local>,
    _class: JClass<'local>,
    ambassador: jlong,
    request: JByteArray<'local>,
) -> Outcome<()> {
    let ambassador = AMBASSADORS.get(ambassador)?;
    let request: proto::CallbackRequest = decode(&env.convert_byte_array(&request)?, "callback request")?;
    ambassador.mock()?.push_raw_callback(request);
    Ok(())
}

fn mock_lose_connection<'local>(
    env: &mut Env<'local>,
    _class: JClass<'local>,
    ambassador: jlong,
    fault: JString<'local>,
) -> Outcome<()> {
    let ambassador = AMBASSADORS.get(ambassador)?;
    let fault = text(env, &fault, "the fault description")?;
    ambassador.mock()?.lose_connection(&fault);
    Ok(())
}

/// The names of the request messages received since the last time, one per line.
fn mock_take_requests<'local>(
    env: &mut Env<'local>,
    _class: JClass<'local>,
    ambassador: jlong,
) -> Outcome<JString<'local>> {
    let ambassador = AMBASSADORS.get(ambassador)?;
    let names: Vec<&str> = ambassador.mock()?.take_requests().iter().map(request_name).collect();
    Ok(JString::from_str(env, names.join("\n"))?)
}

/// The callback responses received so far, each a serialized `CallbackResponse` after its length on four
/// bytes, big endian.
fn mock_callback_responses<'local>(
    env: &mut Env<'local>,
    _class: JClass<'local>,
    ambassador: jlong,
) -> Outcome<JByteArray<'local>> {
    let ambassador = AMBASSADORS.get(ambassador)?;
    let mut bytes = Vec::new();
    for (_, response) in ambassador.mock()?.callback_responses() {
        let message = proto::CallbackResponse { callback_response: Some(response) }.encode_to_vec();
        bytes.extend_from_slice(&u32::try_from(message.len()).unwrap_or(u32::MAX).to_be_bytes());
        bytes.extend_from_slice(&message);
    }
    Ok(env.byte_array_from_slice(&bytes)?)
}

// ---- For the tests of release and of waits ----

fn live_ambassadors<'local>(_env: &mut Env<'local>, _class: JClass<'local>) -> Outcome<jint> {
    Ok(count(AMBASSADORS.len()))
}

fn live_embedded<'local>(_env: &mut Env<'local>, _class: JClass<'local>) -> Outcome<jint> {
    Ok(count(EMBEDDED.len()))
}

fn waits<'local>(_env: &mut Env<'local>, _class: JClass<'local>) -> Outcome<jint> {
    Ok(count(Wait::in_progress()))
}
