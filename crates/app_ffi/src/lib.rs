pub mod callbacks;
pub mod dto_common;
pub mod dto_offers;
pub mod dto_passenger;
pub mod dto_payment;
pub mod dto_tasks;
pub mod engine;
pub mod engine_async;
pub mod engine_helpers;
pub mod engine_rail_extras;
pub mod error;

pub mod license_ops;

uniffi::setup_scaffolding!();

pub use callbacks::{
    FfiCaptchaSolver, FfiCheckoutHost, FfiNativeHttpTransport, FfiTaskEventListener,
};
pub use dto_common::*;
pub use dto_offers::*;
pub use dto_passenger::*;
pub use dto_payment::*;
pub use dto_tasks::*;
pub use engine::{
    get_airports, get_all_stations, get_wagon_layout, normalize_phone, search_stations,
    validate_luhn_pan, VeloxEngine,
};
pub use error::FfiError;

#[cfg(target_os = "android")]
#[allow(unsafe_code)]
#[no_mangle]
pub extern "system" fn Java_tm_veloxpass_app_VeloxApplication_initRustlsPlatformVerifier<
    'caller,
>(
    mut unowned_env: jni::EnvUnowned<'caller>,
    _this: jni::objects::JObject<'caller>,
    context: jni::objects::JObject<'caller>,
) {
    unowned_env
        .with_env(|env| rustls_platform_verifier::android::init_with_env(env, context))
        .resolve::<jni::errors::ThrowRuntimeExAndDefault>();
}
