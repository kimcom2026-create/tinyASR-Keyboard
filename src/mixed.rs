use super::*;
use std::cell::Cell;

thread_local! {
    static STATUS: Cell<i32> = const { Cell::new(-1) };
}
pub fn reset(_flags:i32){
    STATUS.set(-1);
}
pub fn status(base:i32)->i32 { if STATUS.get()<0 {base} else {STATUS.get()} }

pub fn switched(){STATUS.set(3)}
const TERMS:&str=include_str!("terms.tsv");
pub fn normalize(text:&str,flags:i32)->String{
    let style=(flags>>7)&3;
    let mut out=String::new();
    let mut rest=text;
    while !rest.is_empty(){
        let c=rest.chars().next().unwrap();
        if c==' ' && (out.ends_with(' ')||rest[1..].starts_with(['،','؟','؛',',','!','?',')'])){rest=&rest[1..];continue}
        if style!=2 && ('آ'..='ی').contains(&c) && !out.ends_with(|x:char|x.is_alphanumeric()||x=='‌'){
            let mut found=None;
            for line in TERMS.lines(){
                let mut fields=line.split('|');
                let bit=match fields.next(){Some("brand")=>8,Some("abbr")=>16,Some("common") if style==1=>4,Some("tech")=>32,_=>continue};
                if flags&bit==0 {continue}
                let spelling=fields.next().unwrap();
                for alias in fields{
                    if let Some(tail)=rest.strip_prefix(alias){
                        if tail.starts_with(|x:char|x.is_alphanumeric()||x=='‌'){continue}
                        if alias=="ورد" && !out.split_whitespace().rev().take(3).any(|w|matches!(w,"مایکروسافت"|"آفیس"|"سند"|"فایل")){continue}
                        found=Some((spelling,tail));break
                    }
                }
                if found.is_some(){break}
            }
            if let Some((name,tail))=found{out.push_str(name);rest=tail;continue}
        }
        out.push(c);
        rest=&rest[c.len_utf8()..];
    }
    out
}

#[test]
fn bilingual_audio(){
    MODEL.get_or_init(||load(Path::new("local")).unwrap());
    let mut pcm=Vec::new();
    for file in ["fa","en","fa2"]{
        let bytes=std::fs::read(format!("src/androidTest/assets/{file}.raw")).unwrap();
        pcm.extend(bytes.chunks_exact(2).map(|p|i16::from_le_bytes([p[0],p[1]]) as f32/32768.));
    }
    for flags in [2, 2|4|8|16|32|512]{
        reset(flags);
        let mut r=Run::new(flags);
        let start=std::time::Instant::now();
        for chunk in pcm.chunks(2048){r.feed(chunk,false).unwrap()}
        r.feed(&[],true).unwrap();
        let text=String::from_utf16_lossy(&r.output);
        assert!(flags==2 || text.to_lowercase().contains("hello"));println!("{flags} {:?} {text}",start.elapsed());
        assert!(!text.is_empty());
    }
    assert_eq!(normalize("فایل پی دی اف رو از گیت هاب دانلود کن.",60),"فایل PDF رو از GitHub دانلود کن.");
}
