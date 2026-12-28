use std::{
    cell::RefCell,
    ffi::{CStr, c_char},
    path::Path,
    sync::OnceLock,
};
use tinyasr::{Event, Models, Options, Session, Vad, VadState, Word, lid};
struct Engine {
    asr: Models,
    lid: lid::Model,
    vad: Vad,
}
static MODEL: OnceLock<Engine> = OnceLock::new();
fn load(dir: &Path) -> Result<Engine, &'static str> {
    let v = std::fs::read(dir.join("vad")).map_err(|_| "vad")?;
    let mut asr = Models::load_file(dir.join("en-fa.tzf"), dir.join("vad"))?;
    asr.set_para_file(Some(&dir.join("tinypar.tpar")))?;
    asr.set_threads(2);
    let mut lid = lid::Model::from_file(dir.join("tinylid.bin"))?;
    lid.set_threads(2);
    lid.set_vad(&v)?;
    Ok(Engine {
        asr,
        lid,
        vad: Vad::from_onnx(&v)?,
    })
}
struct Run {
    session: Option<Session<'static>>,
    pending: Vec<f32>,
    state: VadState,
    speech: usize,
    quiet: usize,
    committed: String,
    partial: String,
    lang: i32,
    output: Vec<u16>,
}
thread_local! {static ACTIVE:RefCell<Option<Run>>=const{RefCell::new(None)};}
fn words(s: &mut String, ws: Vec<Word>) {
    for w in ws {
        if !w.join && !s.is_empty() {
            s.push(' ')
        }
        s.push_str(&w.text)
    }
}
impl Run {
    fn new(lang: i32) -> Self {
        Self {
            session: None,
            pending: vec![],
            state: VadState::new(),
            speech: 0,
            quiet: 0,
            committed: String::new(),
            partial: String::new(),
            lang,
            output: vec![],
        }
    }
    fn feed(&mut self, pcm: &[f32], end: bool) -> Result<(), String> {
        let m = MODEL.get().unwrap();
        for frame in pcm.chunks_exact(512) {
            if m.vad.chunk(&mut self.state, frame) > 0.42 {
                self.speech += 512;
                self.quiet = 0
            } else if self.speech > 0 {
                self.quiet += 512
            }
        }
        if self.session.is_none() {
            self.pending.extend_from_slice(pcm);
            if self.lang == 2 {
                if !end && self.speech < 32000 && !(self.speech > 0 && self.quiet >= 12000) {
                    if self.speech == 0 && self.pending.len() > 32000 {
                        self.pending.drain(..16000);
                    }
                    return Ok(());
                }
                self.lang = if m
                    .lid
                    .detect(&self.pending, &["fa", "en"])
                    .is_some_and(|x| x.0 == "en")
                {
                    1
                } else {
                    0
                };
            }
            self.session = Some(Session::new(
                &m.asr,
                if self.lang == 1 { "en" } else { "fa" },
                Options::default(),
            )?);
        }
        let s = self.session.as_mut().unwrap();
        let mut events = if self.pending.is_empty() {
            s.push(pcm)
        } else {
            s.push(&std::mem::take(&mut self.pending))
        };
        if end {
            events.extend(s.finish())
        }
        for e in events {
            match e {
                Event::Commit(w) => {
                    words(&mut self.committed, w);
                    self.partial.clear()
                }
                Event::Replace(w) => {
                    self.committed.clear();
                    words(&mut self.committed, w)
                }
                Event::Partial { open, tail } => {
                    self.partial.clear();
                    words(&mut self.partial, open);
                    words(&mut self.partial, tail)
                }
                _ => {}
            }
        }
        if end {
            self.partial.clear()
        }
        self.output.clear();
        self.output.extend(self.committed.encode_utf16());
        if !self.partial.is_empty() {
            if !self.committed.is_empty() {
                self.output.push(32)
            }
            self.output.extend(self.partial.encode_utf16())
        }
        Ok(())
    }
}
#[unsafe(no_mangle)]
unsafe extern "C" fn begin(path: *const c_char, lang: i32) -> i32 {
    let Ok(dir) = unsafe { CStr::from_ptr(path) }.to_str() else {
        return 0;
    };
    if MODEL.get().is_none() {
        let Ok(m) = load(Path::new(dir)) else {
            return 0;
        };
        let _ = MODEL.set(m);
    }
    ACTIVE.with(|a| *a.borrow_mut() = Some(Run::new(lang)));
    1
}
#[unsafe(no_mangle)]
extern "C" fn cancel() {
    ACTIVE.with(|a| *a.borrow_mut() = None)
}
#[unsafe(no_mangle)]
unsafe extern "C" fn feed(buf: *const i16, n: i32, end: i32, info: *mut i32) -> *const u16 {
    ACTIVE.with(|a| {
        let mut guard = a.borrow_mut();
        let Some(run) = guard.as_mut() else {
            return std::ptr::null();
        };
        let pcm: Vec<_> = unsafe { std::slice::from_raw_parts(buf, n as usize) }
            .iter()
            .map(|v| *v as f32 / 32768.)
            .collect();
        if run.feed(&pcm, end != 0).is_err() {
            return std::ptr::null();
        }
        unsafe {
            info.write(run.output.len() as i32);
            info.add(1).write((run.quiet / 16) as i32);
            info.add(2).write(run.lang);
        }
        run.output.as_ptr()
    })
}
#[test]
fn smoke() {
    let m = load(Path::new("local")).unwrap();
    println!("{:?}", m.asr.langs());
    let _ = MODEL.set(m);
    for lang in [0, 1, 2] {
        let mut r = Run::new(lang);
        let data = std::fs::read("src/androidTest/assets/en.raw").unwrap();
        for block in data.chunks_exact(1024) {
            r.feed(
                &block
                    .chunks_exact(2)
                    .map(|p| i16::from_le_bytes([p[0], p[1]]) as f32 / 32768.)
                    .collect::<Vec<_>>(),
                false,
            )
            .unwrap();
        }
        r.feed(&[], true).unwrap();
        println!("{} {} {}", lang, r.lang, r.committed);
        if lang > 0 {
            assert!(r.committed.to_lowercase().contains("hello"))
        }
    }
}

#[test]
fn long_persian_dictation() {
    MODEL.get_or_init(|| load(Path::new("local")).unwrap());
    let data = std::fs::read("src/androidTest/assets/fa.raw").unwrap();
    let mut pcm: Vec<_> = data.chunks_exact(2)
        .map(|p| i16::from_le_bytes([p[0], p[1]]) as f32 / 32768.)
        .collect();
    pcm.resize(pcm.len() + 16000, 0.);
    let mut r = Run::new(0);
    for _ in 0..16 {
        for block in pcm.chunks(2048) {
            r.feed(block, false).unwrap();
        }
    }
    r.feed(&[], true).unwrap();
    let result = String::from_utf16(&r.output).unwrap();
    assert_eq!(result, r.committed);
    assert!(result.chars().count() >= 300);
    assert!(result.contains('\n'));
}
