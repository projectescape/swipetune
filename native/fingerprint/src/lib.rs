//! A decoder runs synchronously on one worker. Thread-local ownership avoids handing
//! native pointers to Android. Each job clears its stream in a finally block.
use jni::{
    objects::{JIntArray, JObject, JShortArray},
    sys::{jbyteArray, jint, jintArray},
    JNIEnv,
};
use rusty_chromaprint::{match_fingerprints, Configuration, FingerprintCompressor, Fingerprinter};
use std::{
    cell::RefCell,
    panic::{catch_unwind, AssertUnwindSafe},
    ptr::null_mut,
};

thread_local! { static STREAM: RefCell<Option<Fingerprinter>> = const { RefCell::new(None) }; }

fn guarded<T: Default>(f: impl FnOnce() -> Option<T>) -> T {
    catch_unwind(AssertUnwindSafe(f))
        .ok()
        .flatten()
        .unwrap_or_default()
}

#[no_mangle]
pub extern "system" fn Java_dev_swipetune_app_AudioPrint_begin(
    _: JNIEnv,
    _: JObject,
    rate: jint,
    channels: jint,
) -> jint {
    guarded(|| {
        let mut f = Fingerprinter::new(&Configuration::default());
        f.start(rate as u32, channels as u32).ok()?;
        STREAM.with(|s| *s.borrow_mut() = Some(f));
        Some(1)
    })
}

#[no_mangle]
pub extern "system" fn Java_dev_swipetune_app_AudioPrint_feed(
    env: JNIEnv,
    _: JObject,
    data: JShortArray,
    size: jint,
) -> jint {
    guarded(|| {
        let mut pcm = vec![0; size as usize];
        env.get_short_array_region(&data, 0, &mut pcm).ok()?;
        STREAM.with(|s| {
            s.borrow_mut().as_mut()?.consume(&pcm);
            Some(1)
        })
    })
}

#[no_mangle]
pub extern "system" fn Java_dev_swipetune_app_AudioPrint_end(
    env: JNIEnv,
    _: JObject,
    flush: jint,
) -> jintArray {
    guarded(|| {
        let mut f = STREAM.with(|s| s.take())?;
        if flush == 0 {
            return Some(null_mut());
        }
        f.finish();
        let data: Vec<_> = f.fingerprint().iter().map(|&w| w as i32).collect();
        let out = env.new_int_array(data.len() as i32).ok()?;
        env.set_int_array_region(&out, 0, &data).ok()?;
        Some(out.into_raw())
    })
}

fn words(env: &JNIEnv, array: JIntArray) -> Option<Vec<u32>> {
    let mut data = vec![0; env.get_array_length(&array).ok()? as usize];
    env.get_int_array_region(&array, 0, &mut data).ok()?;
    Some(data.into_iter().map(|w| w as u32).collect())
}

#[no_mangle]
pub extern "system" fn Java_dev_swipetune_app_AudioPrint_pack(
    env: JNIEnv,
    _: JObject,
    data: JIntArray,
) -> jbyteArray {
    guarded(|| {
        let fp = words(&env, data)?;
        let packed = FingerprintCompressor::from(&Configuration::default()).compress(&fp);
        Some(env.byte_array_from_slice(&packed).ok()?.into_raw())
    })
}

#[no_mangle]
pub extern "system" fn Java_dev_swipetune_app_AudioPrint_overlap(
    env: JNIEnv,
    _: JObject,
    a: JIntArray,
    b: JIntArray,
) -> jint {
    guarded(|| {
        let (left, right) = (words(&env, a)?, words(&env, b)?);
        let matches = match_fingerprints(&left, &right, &Configuration::default()).ok()?;
        let count: usize = matches.iter().map(|s| s.items_count).sum();
        Some((count * 100 / left.len().max(right.len()).max(1)) as i32)
    })
}
