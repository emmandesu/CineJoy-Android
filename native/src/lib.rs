//! The Rust core is mandatory on Android and in JVM integration tests. No legacy-policy fallback.
pub mod assets;
pub mod auth;
pub mod diagnostics;
pub mod dns;
pub mod downloads;
pub mod navigation;
pub mod resources;

use jni::{
    objects::{JByteArray, JClass, JObjectArray, JString},
    sys::jstring,
    JNIEnv,
};
use std::{
    panic::{catch_unwind, AssertUnwindSafe},
    ptr,
};

pub fn dispatch(op: &str, args: &[Option<String>]) -> Result<Option<String>, String> {
    let s = |i: usize| args.get(i).and_then(|v| v.as_deref()).unwrap_or("");
    let n = |i: usize| {
        s(i).parse::<i64>()
            .map_err(|_| "Invalid numeric argument".to_owned())
    };
    let boolean = |b: bool| Some(b.to_string());
    let out = match op {
        "info" => Some(format!(
            "CineJoy Rust core {} · API 1 · {}",
            env!("CARGO_PKG_VERSION"),
            std::env::consts::ARCH
        )),
        "nav.https" => boolean(navigation::https(s(0))),
        "nav.trusted" => boolean(navigation::trusted(s(0))),
        "nav.path" => navigation::path(s(0)),
        "nav.page" => boolean(navigation::page(s(0))),
        "nav.watch" => boolean(navigation::watch(s(0))),
        "nav.link" => navigation::page_link(s(0)),
        "popup.decide" => Some(navigation::popup(s(0), s(1) == "true").into()),
        "popup.destination" => Some(navigation::destination(s(0))),
        "auth.query" => Some(auth::encode(&auth::query(s(0))?)),
        "auth.provider" => auth::provider(s(0)).map(str::to_owned),
        "auth.return" => auth::callback_provider(s(0)).map(str::to_owned),
        "auth.state" => Some(auth::set_state(s(0), s(1))?),
        "auth.callback" => auth::callback(s(0), s(1), s(2), n(3)?, n(4)?, s(5)),
        "auth.page" => boolean(auth::provider_page(s(0), s(1))),
        "auth.identity" => boolean(auth::browser_identity(s(0))),
        "auth.shared" => auth::shared_link(s(0)),
        "download.file" => boolean(downloads::file_response(s(0), s(1), s(2))),
        "download.name" => Some(downloads::filename(s(0))),
        "download.percent" => Some(downloads::percent(n(0)?, n(1)?).to_string()),
        "asset.allowed" => boolean(assets::allowed(s(0))),
        "asset.references" => Some(
            assets::references(s(0), s(1), s(2) == "true")
                .into_iter()
                .collect::<Vec<_>>()
                .join("\n"),
        ),
        "asset.html" => Some(assets::prepare_html(s(0))?),
        "log.url" => Some(diagnostics::url(s(0))),
        "log.clean" => Some(diagnostics::clean(s(0))),
        "resource.mime" => resources::mime(s(0)).map(str::to_owned),
        "dns.options" => Some(
            dns::PROVIDERS
                .iter()
                .map(|p| p.mode)
                .collect::<Vec<_>>()
                .join("\n"),
        ),
        "dns.mode" => Some(dns::provider(s(0)).mode.into()),
        "dns.label" => Some(dns::provider(s(0)).label.into()),
        "dns.description" => Some(dns::provider(s(0)).description.into()),
        "dns.endpoint" => Some(dns::provider(s(0)).endpoint.into()),
        "dns.bootstrap" => Some(dns::provider(s(0)).bootstrap.join("\n")),
        "dns.lookup" => Some(dns::lookup(s(0), s(1))?),
        _ => return Err("Unknown Rust core operation".into()),
    };
    Ok(out)
}

fn string(env: &mut JNIEnv<'_>, value: &JString<'_>) -> Result<Option<String>, String> {
    if value.is_null() {
        return Ok(None);
    }
    // Check UTF-16 length before allocating the conversion buffer.
    let length = env
        .call_method(value, "length", "()I", &[])
        .and_then(|v| v.i())
        .map_err(|_| "Invalid string")?;
    if length as usize > assets::MAX_FILE {
        return Err("Core input too large".into());
    }
    env.get_string(value)
        .map(|s| Some(s.into()))
        .map_err(|_| "Invalid UTF-16 string".into())
}
fn output(env: &mut JNIEnv<'_>, result: Result<Option<String>, String>) -> jstring {
    match result {
        Ok(Some(s)) => match env.new_string(s) {
            Ok(s) => s.into_raw(),
            Err(_) => {
                let _ = env.throw_new(
                    "java/lang/IllegalStateException",
                    "Unable to allocate core result",
                );
                ptr::null_mut()
            }
        },
        Ok(None) => ptr::null_mut(),
        Err(message) => {
            if !env.exception_check().unwrap_or(true) {
                let _ = env.throw_new("java/lang/IllegalArgumentException", message);
            }
            ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_pk_cinejoy_app_RustCore_nativeCall(
    mut env: JNIEnv,
    _class: JClass,
    op: JString,
    args: JObjectArray,
) -> jstring {
    let result = catch_unwind(AssertUnwindSafe(|| {
        let op = string(&mut env, &op)?.ok_or("Missing core operation")?;
        let length = env
            .get_array_length(&args)
            .map_err(|_| "Invalid arguments")?;
        if length > 12 {
            return Err("Too many core arguments".into());
        }
        let mut values = Vec::with_capacity(length as usize);
        for i in 0..length {
            let object = env
                .get_object_array_element(&args, i)
                .map_err(|_| "Invalid argument")?;
            let value = JString::from(object);
            values.push(string(&mut env, &value)?);
            env.delete_local_ref(value)
                .map_err(|_| "Invalid local reference")?;
        }
        dispatch(&op, &values)
    }))
    .unwrap_or_else(|_| Err("Rust core operation failed".into()));
    output(&mut env, result)
}

#[no_mangle]
pub extern "system" fn Java_pk_cinejoy_app_RustCore_nativeBytes(
    mut env: JNIEnv,
    _class: JClass,
    op: JString,
    path: JString,
    mime: JString,
    data: JByteArray,
) -> jstring {
    let result = catch_unwind(AssertUnwindSafe(|| {
        let op = string(&mut env, &op)?.ok_or("Missing binary operation")?;
        let path = string(&mut env, &path)?.unwrap_or_default();
        let mime = string(&mut env, &mime)?.unwrap_or_default();
        let length = env.get_array_length(&data).map_err(|_| "Invalid data")?;
        if length as usize > assets::MAX_FILE {
            return Err("Size limit exceeded".into());
        }
        let bytes = env.convert_byte_array(data).map_err(|_| "Invalid data")?;
        match op.as_str() {
            "asset.hash" => Ok(Some(assets::hash(&bytes))),
            "asset.validate" => assets::validate(&path, &bytes, &mime).map(|_| None),
            "dns.public" => Ok(Some(dns::public_bytes(&bytes).to_string())),
            _ => Err("Unknown binary operation".into()),
        }
    }))
    .unwrap_or_else(|_| Err("Rust core operation failed".into()));
    output(&mut env, result)
}
