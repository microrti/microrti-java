//! How a failure leaves the library: as the one Java exception `org.microrti.internal.NativeException`,
//! which carries the name of a standard exception and its details.

use std::any::Any;
use std::fmt;

use jni::errors::ErrorPolicy;
use jni::strings::JNIString;
use jni::{Env, jni_str};
use microrti_client::{ExceptionKind, RtiError};

/// What can go wrong in a native function.
#[derive(Debug)]
pub enum Failure {
    /// An error of the client, named after a standard exception.
    Rti(RtiError),
    /// The Java virtual machine refused something.
    Jni(jni::errors::Error),
}

impl fmt::Display for Failure {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Failure::Rti(error) => write!(f, "{error}"),
            Failure::Jni(error) => write!(f, "{error}"),
        }
    }
}

impl std::error::Error for Failure {}

impl From<RtiError> for Failure {
    fn from(error: RtiError) -> Self {
        Failure::Rti(error)
    }
}

impl From<jni::errors::Error> for Failure {
    fn from(error: jni::errors::Error) -> Self {
        Failure::Jni(error)
    }
}

/// Result of a native function.
pub type Outcome<T> = Result<T, Failure>;

/// An `RTIinternalError`.
pub fn internal(message: impl Into<String>) -> Failure {
    Failure::Rti(RtiError::internal(message))
}

/// Throws `NativeException` unless an exception is pending already.
fn throw(env: &mut Env<'_>, name: &str, details: &str) {
    if env.exception_check() {
        return;
    }
    let text = JNIString::new(format!("{name}\n{details}"));
    // Throwing reports the pending exception as an error: that is the intent here.
    let _ = env.throw_new(jni_str!("org/microrti/internal/NativeException"), text);
}

/// The error policy of every native function: an error or a panic becomes a `NativeException`, and the
/// function returns the default value of its type, which Java never sees.
#[derive(Debug, Default)]
pub struct ThrowNative;

impl<T: Default> ErrorPolicy<T, Failure> for ThrowNative {
    type Captures<'unowned_env_local: 'native_method, 'native_method> = ();

    fn on_error<'unowned_env_local: 'native_method, 'native_method>(
        env: &mut Env<'unowned_env_local>,
        _captures: &mut Self::Captures<'unowned_env_local, 'native_method>,
        error: Failure,
    ) -> jni::errors::Result<T> {
        match error {
            Failure::Rti(error) => throw(env, error.kind.name(), &error.message),
            Failure::Jni(error) => {
                throw(env, ExceptionKind::RTIinternalError.name(), &format!("native interface: {error}"));
            }
        }
        Ok(T::default())
    }

    fn on_panic<'unowned_env_local: 'native_method, 'native_method>(
        env: &mut Env<'unowned_env_local>,
        _captures: &mut Self::Captures<'unowned_env_local, 'native_method>,
        payload: Box<dyn Any + Send + 'static>,
    ) -> jni::errors::Result<T> {
        let message = match payload.downcast_ref::<&'static str>() {
            Some(text) => (*text).to_owned(),
            None => payload.downcast_ref::<String>().cloned().unwrap_or_else(|| "unknown panic".to_owned()),
        };
        // A payload whose destructor panics is rare and never ours: leak it instead of running it.
        std::mem::forget(payload);
        throw(
            env,
            ExceptionKind::RTIinternalError.name(),
            &format!("the native library of MicroRTI for Java panicked: {message}"),
        );
        Ok(T::default())
    }
}
