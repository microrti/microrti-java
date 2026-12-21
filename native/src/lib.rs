//! Native library of MicroRTI for Java.
#![warn(missing_docs)]

use jni::objects::{JClass, JString};
use jni::{Env, native_method};
use microrti_client::HLA_VERSION;

/// `Native.version()`: the version of this library.
#[allow(dead_code)]
const VERSION: jni::NativeMethod = native_method! {
    java_type = "org.microrti.internal.Native",
    static extern fn version() -> JString,
};

fn version<'local>(env: &mut Env<'local>, _class: JClass<'local>) -> jni::errors::Result<JString<'local>> {
    JString::from_str(env, env!("CARGO_PKG_VERSION"))
}

/// `Native.hlaVersion()`: the version of the standard the client implements.
#[allow(dead_code)]
const HLA: jni::NativeMethod = native_method! {
    java_type = "org.microrti.internal.Native",
    static extern fn hla_version() -> JString,
};

fn hla_version<'local>(env: &mut Env<'local>, _class: JClass<'local>) -> jni::errors::Result<JString<'local>> {
    JString::from_str(env, HLA_VERSION)
}
