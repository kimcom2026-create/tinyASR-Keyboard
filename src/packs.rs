use super::*;
use std::fmt::Write;
use std::sync::mpsc::{Receiver, Sender, channel};

fn open(key: &str) -> Option<Engine> {
    let (root, name) = key.split_once('|')?;
    if !name.chars().all(|c| c.is_ascii_alphanumeric() || c == '-') {
        return None;
    }
    load_pack(Path::new(root), name).ok()
}

fn language(engine: &Engine, code: &str, pcm: &[f32]) -> Option<String> {
    if code != "auto" {
        return Some(code.to_owned());
    }
    let codes = engine.asr.langs();
    if codes.len() == 1 {
        return Some(codes[0].to_owned());
    }
    engine.lid.detect(pcm, &codes).map(|p| p.0)
}

struct Live {
    input: Sender<(Vec<f32>, bool)>,
    reply: Receiver<(Vec<u16>, i32)>,
    output: Vec<u16>,
}
thread_local! {
    static LIVE:RefCell<Option<Live>>=const{RefCell::new(None)};
    static FILE_MODEL:RefCell<Option<(String,Engine)>>=const{RefCell::new(None)};
}
pub fn close() {
    LIVE.with(|slot| slot.replace(None));
}
pub fn active() -> bool {
    LIVE.with(|slot| slot.borrow().is_some())
}

// The worker owns both the model and its borrowing Session. Dropping the
// input channel retires them together when the keyboard switches models.
pub fn start(spec: &str) -> bool {
    close();
    let Some((key, code)) = spec.rsplit_once('|') else {
        return false;
    };
    let Some(engine) = open(key) else {
        return false;
    };
    let code = code.to_owned();
    let (input, rx) = channel::<(Vec<f32>, bool)>();
    let (tx, reply) = channel();
    let work = move || {
        let mut session = None;
        let mut pending = Vec::new();
        let mut state = VadState::new();
        let mut quiet = 0;
        let mut speech = 0;
        let mut result = Run::new(0);
        while let Ok((pcm, end)) = rx.recv() {
            for frame in pcm.chunks_exact(512) {
                if engine.vad.chunk(&mut state, frame) > 0.42 {
                    speech += 512;
                    quiet = 0
                } else if speech > 0 {
                    quiet += 512
                }
            }
            pending.extend(pcm);
            if session.is_none() {
                if code == "auto" && speech < 32000 && quiet < 12000 && !end {
                    if pending.len() > 96000 {
                        pending.drain(..16000);
                    }
                    if tx.send((Vec::new(), quiet / 16)).is_err() {
                        break;
                    }
                    continue;
                }
                let detected = language(&engine, &code, &pending);
                let codes = engine.asr.langs();
                session = Session::new(
                    &engine.asr,
                    detected.as_deref().unwrap_or(codes[0]),
                    Options::default(),
                )
                .ok();
            }
            let Some(s) = session.as_mut() else { break };
            result.apply(s.push(&pending));
            pending.clear();
            if end {
                result.apply(s.finish());
                result.partial.clear()
            }
            let text = [result.committed.as_str(), result.partial.as_str()].join(" ");
            if tx
                .send((text.trim().encode_utf16().collect(), quiet / 16))
                .is_err()
                || end
            {
                break;
            }
        }
    };
    if std::thread::Builder::new().spawn(work).is_err() {
        return false;
    }
    LIVE.with(|slot| {
        slot.replace(Some(Live {
            input,
            reply,
            output: vec![],
        }))
    });
    true
}
pub fn step(pcm: &[i16], end: bool, info: *mut i32) -> *const u16 {
    LIVE.with(|slot| {
        let mut slot = slot.borrow_mut();
        let live = slot.as_mut()?;
        live.input
            .send((pcm.iter().map(|x| *x as f32 / 32768.).collect(), end))
            .ok()?;
        let (output, silence) = live.reply.recv().ok()?;
        live.output = output;
        unsafe {
            info.write(live.output.len() as i32);
            info.add(1).write(silence);
            info.add(2).write(2);
        }
        Some(live.output.as_ptr())
    })
    .unwrap_or(std::ptr::null())
}

fn transcribe(engine: &Engine, code: &str, audio: &[f32]) -> Option<String> {
    if audio.is_empty() {
        return Some(engine.asr.langs().join(","));
    }
    let Some(lang) = language(engine, code, audio) else {
        return Some(String::new());
    };
    let mut stream = tinyasr::Transcription::new(&engine.asr, &lang, 1).ok()?;
    stream.push(audio);
    stream.finish();
    let mut result = String::new();
    for word in stream.flatten() {
        writeln!(
            result,
            "{}\t{}\t{}\t{}",
            (word.start * 1000.).round() as u64,
            (word.end * 1000.).round() as u64,
            word.join as u8,
            word.text.replace(['\n', '\t'], " ")
        )
        .ok()?;
    }
    Some(result)
}

#[unsafe(no_mangle)]
unsafe extern "C" fn segment(
    path: *const c_char,
    pcm: *const i16,
    count: usize,
    len: *mut i32,
) -> *const u16 {
    let result = FILE_MODEL.with(|cache| {
        let spec = unsafe { CStr::from_ptr(path) }.to_str().ok()?;
        let (key, code) = spec.rsplit_once('|')?;
        let audio = unsafe { std::slice::from_raw_parts(pcm, count) }
            .iter()
            .map(|x| *x as f32 / 32768.)
            .collect::<Vec<_>>();
        let mut slot = cache.borrow_mut();
        if let Some(root) = key.strip_suffix("|en-fa") {
            *slot = None;
            if MODEL.get().is_none() {
                let _ = MODEL.set(load(Path::new(root)).ok()?);
            }
            return transcribe(MODEL.get()?, code, &audio);
        }
        if slot.as_ref().map(|p| p.0.as_str()) != Some(key) {
            *slot = None;
            *slot = Some((key.to_owned(), open(key)?))
        }
        transcribe(&slot.as_ref()?.1, code, &audio)
    });
    let Some(result) = result else {
        return std::ptr::null();
    };
    FILE_TEXT.with(|buf| {
        let mut out = buf.borrow_mut();
        out.clear();
        out.extend(result.encode_utf16());
        unsafe { len.write(out.len() as i32) };
        out.as_ptr()
    })
}

thread_local! {
    static PAIR:RefCell<Option<(String,tinytranslate::Translator)>>=const{RefCell::new(None)};
}
#[unsafe(no_mangle)]
unsafe extern "C" fn translate(
    spec: *const c_char,
    text: *const u16,
    n: usize,
    len: *mut i32,
) -> *const u16 {
    let output = PAIR.with(|state| {
        let key = unsafe { CStr::from_ptr(spec) }.to_str().ok()?;
        let mut slot = state.borrow_mut();
        if key.is_empty() {
            *slot = None;
            return Some(String::new());
        }
        if slot.as_ref().map(|p| p.0.as_str()) != Some(key) {
            *slot = None;
            let mut parts = key.split('|');
            let dir = Path::new(parts.next()?);
            let src = parts.next()?;
            let dst = parts.next()?;
            if !src
                .chars()
                .chain(dst.chars())
                .all(|c| c.is_ascii_alphanumeric() || c == '-')
            {
                return None;
            }
            let file = |s: &str| dir.join(format!("{s}.ttpack"));
            let mut pair = tinytranslate::Translator::load_files(
                file("core"),
                file(src),
                file(&format!("{src}_in")),
                file(dst),
                file(&format!("{dst}_out")),
            )
            .ok()?;
            pair.set_threads(2);
            *slot = Some((key.to_owned(), pair));
        }
        let input = String::from_utf16_lossy(unsafe { std::slice::from_raw_parts(text, n) });
        Some(slot.as_ref()?.1.translate_with_options(
            &input,
            tinytranslate::TranslateOptions {
                beam: 2,
                ..Default::default()
            },
        ))
    });
    let Some(output) = output else {
        return std::ptr::null();
    };
    FILE_TEXT.with(|buf| {
        let mut out = buf.borrow_mut();
        out.clear();
        out.extend(output.encode_utf16());
        unsafe { len.write(out.len() as i32) };
        out.as_ptr()
    })
}
