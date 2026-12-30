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

thread_local! {
    static STREAM: RefCell<Option<Fingerprinter>> = const { RefCell::new(None) };
    // feed runs once per decoded buffer, so reuse one PCM buffer instead of allocating each call.
    static PCM: RefCell<Vec<i16>> = const { RefCell::new(Vec::new()) };
}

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
        // Negative values would wrap to huge u32s.
        let (rate, channels) = (u32::try_from(rate).ok()?, u32::try_from(channels).ok()?);
        let mut f = Fingerprinter::new(&Configuration::default());
        f.start(rate, channels).ok()?;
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
        // A negative size would cast to a huge usize; never read past the Java array.
        let size = usize::try_from(size).ok()?;
        if size > usize::try_from(env.get_array_length(&data).ok()?).ok()? {
            return None;
        }
        PCM.with(|pcm| {
            let mut pcm = pcm.borrow_mut();
            pcm.resize(size, 0);
            env.get_short_array_region(&data, 0, &mut pcm).ok()?;
            STREAM.with(|s| {
                s.borrow_mut().as_mut()?.consume(&pcm);
                Some(1)
            })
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
        // The job is over; release the PCM buffer along with the stream.
        PCM.with(|pcm| *pcm.borrow_mut() = Vec::new());
        let mut f = STREAM.with(|s| s.take())?;
        if flush == 0 {
            return Some(null_mut());
        }
        f.finish();
        let data: Vec<_> = f.fingerprint().iter().map(|&w| w as i32).collect();
        let out = env.new_int_array(i32::try_from(data.len()).ok()?).ok()?;
        env.set_int_array_region(&out, 0, &data).ok()?;
        Some(out.into_raw())
    })
}

fn words(env: &JNIEnv, array: JIntArray) -> Option<Vec<u32>> {
    let mut data = vec![0; usize::try_from(env.get_array_length(&array).ok()?).ok()?];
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
        // The compressed header stores the length in 24 bits.
        if fp.len() >= 1 << 24 {
            return None;
        }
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
        // Segments can overlap, so clamp to a percentage instead of letting the cast wrap.
        Some((count.saturating_mul(100) / left.len().max(right.len()).max(1)).min(100) as i32)
    })
}
