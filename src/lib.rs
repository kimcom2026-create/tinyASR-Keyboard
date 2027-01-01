mod mixed;
mod packs;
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
    load_pack(dir,"en-fa")
}
fn load_pack(dir:&Path, name:&str)->Result<Engine,&'static str>{
    let v = std::fs::read(dir.join("vad")).map_err(|_| "vad")?;
    let mut asr = Models::load_file(dir.join(format!("{name}.tzf")), dir.join("vad"))?;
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
    window: Vec<f32>,
    frozen:String,
    flags: i32,
    session: Option<Session<'static>>,
    pending: Vec<f32>,
    state: VadState,
    speech: usize,
    quiet: usize,
    committed: String,
    partial: String,
    lang: i32,
    language_known: bool,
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
    fn apply(&mut self,events:Vec<Event>){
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
    }

    fn new(lang: i32) -> Self {
        Self {
            window:vec![], frozen:String::new(),
            flags:lang & !3,
            session: None,
            pending: vec![],
            state: VadState::new(),
            speech: 0,
            quiet: 0,
            committed: String::new(),
            partial: String::new(),
            lang:lang & 3,
            language_known: (lang & 3) < 2,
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
        // On Mac the first mixed-language window is shorter than the audio
        // already classified at startup. Reclassifying just that prefix can
        // switch languages mid-word and lose the opening phrase entirely.
        let mut identified_start = false;
        if self.session.is_none() {
            self.pending.extend_from_slice(pcm);
            if self.lang == 2 {
                if !end && self.speech < 32000 && !(self.speech > 0 && self.quiet >= 12000) {
                    if self.speech == 0 && self.pending.len() > 32000 {
                        self.pending.drain(..16000);
                    }
                    return Ok(());
                }
                let detected = m.lid.detect(&self.pending, &["fa", "en"]);
                self.language_known = detected.is_some();
                identified_start = cfg!(target_os = "macos") && self.language_known;
                self.lang = if detected.is_some_and(|x| x.0 == "en") { 1 } else { 0 };
            }
            self.session = Some(Session::new(
                &m.asr,
                if self.lang == 1 { "en" } else { "fa" },
                Options::default(),
            )?);
        }
        if self.flags!=0 {
            if self.pending.is_empty(){self.window.extend_from_slice(pcm)}else{self.window.append(&mut self.pending)}
            let width=match (self.flags>>9)&3 {0=>48000,2=>24000,_=>32000};
            while self.window.len()>=width || end&&!self.window.is_empty(){
                let n=width.min(self.window.len());
                let clip:Vec<_>=self.window.drain(..n).collect();
                let other=if self.lang==0 {"en"} else {"fa"};
                let detects=|audio:&[f32]|m.lid.detect(audio,&["fa","en"]).is_some_and(|(l,_)|l==other);
                if !identified_start && n>=12000 && detects(&clip) && detects(&clip[n/8..n-n/8]){
                    if let Ok(next)=Session::new(&m.asr,other,Options::default()){
                        let events=self.session.as_mut().unwrap().finish();
                        self.apply(events);
                        if !self.committed.is_empty(){
                            if !self.frozen.is_empty(){self.frozen.push(' ')}
                            self.frozen.push_str(self.committed.trim_end_matches(['.','؟','?','!']));
                        }
                        self.committed.clear();
                        self.partial.clear();
                        self.session=Some(next);
                        self.lang=1-self.lang;
                        mixed::switched();
                    }
                }
                identified_start = false;
                let events=self.session.as_mut().unwrap().push(&clip);
                self.apply(events);
            }
            if end{
                let events=self.session.as_mut().unwrap().finish();
                self.apply(events);
            }
        } else {
        let s = self.session.as_mut().unwrap();
        let mut events = if self.pending.is_empty() {
            s.push(pcm)
        } else {
            s.push(&std::mem::take(&mut self.pending))
        };
        if end {
            events.extend(s.finish())
        }
        self.apply(events);
        }
        if end {
            self.partial.clear()
        }
        self.output.clear();
        self.output.extend(self.frozen.encode_utf16());
        if !self.frozen.is_empty()&&(!self.committed.is_empty()||!self.partial.is_empty()){self.output.push(32)}
        self.output.extend(self.committed.encode_utf16());
        if !self.partial.is_empty() {
            if !self.committed.is_empty() {
                self.output.push(32)
            }
            self.output.extend(self.partial.encode_utf16())
        }
        if self.flags!=0 {
            let text=String::from_utf16_lossy(&self.output);
            self.output=mixed::normalize(&text,self.flags).encode_utf16().collect();
        }
        Ok(())
    }
}
#[unsafe(no_mangle)]
unsafe extern "C" fn begin(path: *const c_char, lang: i32) -> i32 {
    let Ok(dir) = unsafe { CStr::from_ptr(path) }.to_str() else {
        return 0;
    };
    if dir.contains('|') {return packs::start(dir) as i32;}
    if MODEL.get().is_none() {
        let Ok(m) = load(Path::new(dir)) else {
            return 0;
        };
        let _ = MODEL.set(m);
    }
    mixed::reset(lang);
    ACTIVE.with(|a| *a.borrow_mut() = Some(Run::new(lang)));
    1
}
#[unsafe(no_mangle)]
extern "C" fn cancel() {
    packs::close();
    mixed::reset(0);
    ACTIVE.with(|a| *a.borrow_mut() = None)
}
#[unsafe(no_mangle)]
unsafe extern "C" fn feed(buf: *const i16, n: i32, end: i32, info: *mut i32) -> *const u16 {
    if packs::active() {
        let samples = unsafe { std::slice::from_raw_parts(buf, n as usize) };
        return packs::step(samples, end != 0, info);
    }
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
            info.add(2).write(if !run.language_known {2} else if run.flags!=0 {mixed::status(run.lang)} else {run.lang});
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

mod persian;
mod numbers;
thread_local! {
    static SPELL:RefCell<(i32,String,persian::Corrector,Vec<u16>)>=RefCell::new((0,String::new(),persian::Corrector::new(0,""),vec![]));
}
#[unsafe(no_mangle)]
unsafe extern "C" fn persian(t:*const u16,n:i32,flags:i32,r:*const u16,size:i32,end:i32,len:*mut i32)->*const u16{
    let input=String::from_utf16_lossy(unsafe{std::slice::from_raw_parts(t,n as usize)});
    let rules=String::from_utf16_lossy(unsafe{std::slice::from_raw_parts(r,size as usize)});
    SPELL.with(|cell|{
        let mut state=cell.borrow_mut();
        if state.0!=flags||state.1!=rules{
            state.2=persian::Corrector::new(flags&16383,&rules);
            state.0=flags;
            state.1=rules;
        }
        let corrected=if flags&1!=0&&(end!=0||flags&512!=0){state.2.run(&input,end!=0)}else{input};
        let output=numbers::run(&corrected,flags);
        state.3.clear();
        state.3.extend(output.encode_utf16());
        unsafe{len.write(state.3.len() as i32)};
        state.3.as_ptr()
    })
}


thread_local! {
    static FILE_ASR: RefCell<Option<tinyasr::Transcription<'static>>> = const { RefCell::new(None) };
    static FILE_TEXT: RefCell<Vec<u16>> = const { RefCell::new(Vec::new()) };
}

#[unsafe(no_mangle)]
unsafe extern "C" fn timed(path:*const c_char, english:i32, pcm:*const i16, count:usize, end:i32, len:*mut i32)->*const u16 {
    FILE_ASR.with(|slot| {
        let mut state=slot.borrow_mut();
        if !path.is_null() {
            if unsafe {begin(path,0)}==0 {return std::ptr::null()}
            cancel();
            *state=tinyasr::Transcription::new(&MODEL.get().unwrap().asr,if english==1 {"en"} else {"fa"},1).ok();
        }
        let Some(stream)=state.as_mut() else {return std::ptr::null()};
        if count>0 {
            let samples=unsafe {std::slice::from_raw_parts(pcm,count)};
            stream.push(&samples.iter().map(|&s|s as f32/32768.).collect::<Vec<_>>());
        }
        if end!=0 {stream.finish()}
        let mut result=String::new();
        for group in stream.by_ref(){
            for w in group {
                use std::fmt::Write;
                let _=writeln!(result,"{}\t{}\t{}\t{}",(w.start*1000.) as u64,(w.end*1000.) as u64,w.join as u8,w.text.replace(['\n','\t']," "));
            }
        }
        if end!=0 {*state=None}
        FILE_TEXT.with(|buf|{
            let mut out=buf.borrow_mut();
            out.clear();
            out.extend(result.encode_utf16());
            unsafe {*len=out.len() as i32};
            out.as_ptr()
        })
    })
}
