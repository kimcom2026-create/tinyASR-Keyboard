use std::collections::{HashMap, HashSet};
use std::sync::LazyLock;
const Z: char = '‌';
fn set(s: &'static str) -> HashSet<&'static str> {
    s.split_whitespace().collect()
}
static NOUN: LazyLock<HashSet<&str>> = LazyLock::new(|| {
    set(
        "کتاب خانه پروژه ساختمان دانشگاه نقشه گزارش فایل برنامه گزینه ویژگی داده آن این نسخه مدل پیمانکار کد سند مقاله دانشجو دانش‌آموز کاربر پوشه عکس پیام جلسه دستگاه زبان متن جمله کلمه واژه نرم‌افزار سخت‌افزار شرکت طرح کلاس صفحه بخش سوال سؤال کار روش ابزار محصول سیستم جدول عدد نمونه شکل تصویر قانون نامه آزمایش درس روز شب سال ماه ساعت دقیقه هفته ماشین خودرو گوشی دوست درخواست تنظیم تغییر مشکل مهندس تیم شهر کشور راه پنجره سرور دستور ستون ردیف اتاق مسیر سایت مدرسه باغ قرارداد فیلم صدا دکمه نمودار مرحله دستگاه شبکه مجموعه خروجی ورودی استاندارد صورت‌وضعیت نقشه‌برداری پل جاده قطعه زمین طبقه سازه دیوار کابل خیابان پارک کامپیوتر دفتر دختر کبوتر موتور فیلتر دکتر متر پرینتر مانیتور",
    )
});
static ADJ: LazyLock<HashSet<&str>> = LazyLock::new(|| {
    set(
        "بزرگ کوچک مهم سریع مناسب دقیق قوی حرفه‌ای خوب ساده زیبا جالب سخت آسان بلند کوتاه نزدیک دور واضح کامل جدید قدیمی سنگین سبک گران ارزان زیاد تمیز شفاف طولانی عالی پیشرفته مطمئن ضعیف درست",
    )
});
static BASE: LazyLock<HashSet<&str>> = LazyLock::new(|| {
    set(
        "خانه برنامه پروژه نوشته گفته دیده داده کرده آمده رفته آماده حرفه مرحله سازه شده نشده گرفته خوانده داشته ساخته بوده شنیده رسیده فرستاده نوشته مانده خریده گذاشته آورده خواسته پرداخته خورده گفته گزینه نقشه نامه گزارش‌شده",
    )
});
static NAMES: LazyLock<HashSet<&str>> = LazyLock::new(|| {
    set(
        "میلاد میثم مینا میرزایی میرحسینی میرمحمدی محمدرضا امیرحسین علیرضا محمدی تهران چابهار سیستان بلوچستان مینو میرزا میکروسافت میدان میزان میان میوه میراث میلیون میلیارد میکروفون میکروسکوپ تنها رها اژدها بها انتها",
    )
});
static VERBS: LazyLock<HashSet<String>> = LazyLock::new(|| {
    let mut forms = HashSet::new();
    for stems in [
        "رو خواه نویس باش توان شو گوی دان کن خور خوان بین گیر آی ده دار شنو زن رس ساز فرست خر گذار شناس فهم پرس بین کش گوی پرداز آور یاب بر مان خواب گرد نشین",
        "رفت خواست نوشت بود توانست شد آمد گفت دانست کرد خورد خواند دید گرفت داد داشت شنید زد رسید ساخت فرستاد خرید گذاشت شناخت فهمید پرسید کشید پرداخت آورد یافت برد ماند خوابید نشست",
    ] {
        for stem in stems.split_whitespace() {
            for ending in ["م", "ی", "د", "یم", "ید", "ند", ""] {
                if ending.is_empty() && stems.starts_with("رو ") {
                    continue;
                }
                forms.insert(format!("{stem}{ending}"));
            }
        }
    }
    forms
});
static INFORMAL: LazyLock<HashSet<String>> = LazyLock::new(|| {
    let mut forms = HashSet::new();
    for stem in
        "خوا تون دون گ ش ر کن نویس بین گیر خون فرست د زن خر فهم رس کش مون".split_whitespace()
    {
        for ending in ["م", "ی", "ه", "یم", "ین", "ن"] {
            forms.insert(format!("{stem}{ending}"));
        }
    }
    forms
});
static COMPOUNDS: LazyLock<HashMap<String, String>> = LazyLock::new(|| {
    let mut map = HashMap::new();
    for term in include_str!("compounds.txt").split_whitespace() {
        map.insert(term.replace(Z, " "), term.to_owned());
        map.insert(term.replace(Z, ""), term.to_owned());
    }
    map
});
const PLURAL: &[&str] = &[
    "ها",
    "های",
    "هایم",
    "هایت",
    "هایش",
    "هایمان",
    "هایتان",
    "هایشان",
    "هام",
    "هات",
    "هاش",
    "هامون",
    "هاتون",
    "هاشون",
];
fn suffix(base: &str, end: &str, f: i32) -> Option<String> {
    if f & 4 != 0
        && PLURAL.contains(&end)
        && (NOUN.contains(base)
            || f & 1024 != 0 && base.bytes().all(|b| b.is_ascii_alphabetic()) && !base.is_empty())
    {
        return Some(format!(
            "{base}{}{end}",
            if matches!(base, "کد" | "پیمانکار") {
                ""
            } else {
                "‌"
            }
        ));
    }
    if f & 16 != 0
        && BASE.contains(base)
        && matches!(
            end,
            "ام" | "ات" | "اش" | "مان" | "تان" | "شان" | "ای" | "ایم" | "اید" | "اند"
        )
    {
        return Some(format!("{base}{Z}{end}"));
    }
    if f & 32 != 0 && ADJ.contains(base) && matches!(end, "تر" | "ترین") {
        return Some(format!("{base}{Z}{end}"));
    }
    None
}
fn verb(pre: &str, body: &str, f: i32) -> bool {
    f & 2 != 0
        && matches!(pre, "می" | "نمی")
        && (VERBS.contains(body) || f & 8 != 0 && INFORMAL.contains(body))
}
fn single(w: &str, f: i32) -> String {
    if f & 128 != 0 && NAMES.contains(w) {
        return w.into();
    }
    for pre in ["نمی", "می"] {
        if let Some(body) = w.strip_prefix(pre) {
            if verb(pre, body, f) {
                return format!("{pre}{Z}{body}");
            }
        }
    }
    for end in PLURAL.iter().copied().chain(["ترین", "تر"]) {
        if let Some(base) = w.strip_suffix(end) {
            if let Some(value) = suffix(base, end, f) {
                return value;
            }
        }
    }
    if f & 64 != 0 {
        if let Some(value) = COMPOUNDS.get(w) {
            return value.clone();
        }
    }
    w.into()
}
fn technical(s: &str) -> bool {
    s.contains(['@', '#', '/', '\\', '_', '=', ':', '`'])
        || s.trim_end_matches('.').contains('.')
        || s.chars().any(|c| c.is_numeric())
}
pub struct Corrector {
    flags: i32,
    rules: Vec<(String, String)>,
    prefix: String,
    stable: String,
}
impl Corrector {
    pub fn new(flags: i32, rules: &str) -> Self {
        let mut entries = vec![];
        if flags & 256 != 0 {
            for line in rules.lines() {
                if let Some((key, value)) = line.split_once('\t') {
                    if !key.is_empty() {
                        entries.push((key.to_owned(), value.to_owned()))
                    }
                }
            }
            entries.sort_by_key(|x| std::cmp::Reverse(x.0.len()));
        }
        Self {
            flags,
            rules: entries,
            prefix: String::new(),
            stable: String::new(),
        }
    }
    pub fn run(&mut self, text: &str, end: bool) -> String {
        if !end && self.flags & 512 == 0 {
            return text.into();
        }
        if end || !text.starts_with(&self.prefix) {
            self.prefix.clear();
            self.stable.clear()
        }
        let tail = &text[self.prefix.len()..];
        if !end {
            if let Some(i) = tail.rfind('\n') {
                self.stable.push_str(&self.process(&tail[..=i]));
                self.prefix.push_str(&tail[..=i]);
            }
        }
        let rest = &text[self.prefix.len()..];
        let split = if end {
            rest.len()
        } else {
            rest.rfind(char::is_whitespace).map_or(0, |i| i + 1)
        };
        format!(
            "{}{}{}",
            self.stable,
            self.process(&rest[..split]),
            &rest[split..]
        )
    }
    fn process(&self, text: &str) -> String {
        let mut out = String::new();
        let mut code = false;
        for line in text.split_inclusive('\n') {
            let mut s = line;
            while !s.is_empty() {
                let c = s.chars().next().unwrap();
                if c == '`' {
                    code = !code
                }
                if code || c == '`' || c.is_whitespace() || "«(،؛؟!».،)".contains(c) {
                    out.push(c);
                    s = &s[c.len_utf8()..];
                    continue;
                }
                let n = s.find(char::is_whitespace).unwrap_or(s.len());
                let token = &s[..n];
                if technical(token) {
                    out.push_str(token);
                    s = &s[n..];
                    continue;
                }
                let boundary =
                    |x: char| !x.is_alphabetic() && x != Z && !('\u{64b}'..='\u{65f}').contains(&x);
                if let Some((key, value)) = self.rules.iter().find(|(k, _)| {
                    s.starts_with(k) && s[k.len()..].chars().next().is_none_or(boundary)
                }) {
                    out.push_str(value);
                    s = &s[key.len()..];
                    continue;
                }
                let first = token.split(boundary).next().unwrap();
                if first.is_empty() {
                    out.push(c);
                    s = &s[c.len_utf8()..];
                    continue;
                }
                let f = self.flags;
                if f & 2048 != 0 && first.contains(Z) && !NAMES.contains(first) {
                    let cleaned = first
                        .split(Z)
                        .filter(|v| !v.is_empty())
                        .collect::<Vec<_>>()
                        .join("‌");
                    if cleaned != first {
                        out.push_str(&single(&cleaned, f));
                        s = &s[first.len()..];
                        continue;
                    }
                }
                let normalized = if f & 2048 != 0
                    && !NAMES.contains(first)
                    && (first.contains(['پ', 'چ', 'گ', 'ژ', 'ی', 'ک'])
                        || NOUN.contains(first.replace('ك', "ک").replace('ي', "ی").as_str()))
                {
                    first.replace('ك', "ک").replace('ي', "ی")
                } else {
                    first.to_owned()
                };
                let mut word = single(&normalized, f);
                let mut used = first.len();
                for _ in 0..3 {
                    let gap = &s[used..];
                    let rest = if f & 2048 != 0 {
                        gap.trim_start_matches([' ', Z])
                    } else {
                        gap.strip_prefix(' ').unwrap_or(gap)
                    };
                    let distance = gap.len() - rest.len();
                    if distance == 0 {
                        break;
                    }
                    let next = rest.split(boundary).next().unwrap();
                    if next.is_empty() || technical(rest.split_whitespace().next().unwrap_or("")) {
                        break;
                    }
                    if self.rules.iter().any(|(key, _)| {
                        rest.starts_with(key)
                            && rest[key.len()..].chars().next().is_none_or(boundary)
                    }) {
                        break;
                    }
                    let pair = format!("{word} {next}");
                    if verb(&word, next, f) {
                        word = format!("{word}{Z}{next}")
                    } else if let Some(v) = suffix(&word, next, f) {
                        word = v
                    } else if f & 64 != 0
                        && f >> 12 >= 1
                        && word == "ساخت"
                        && rest.starts_with("و ساز")
                        && rest["و ساز".len()..].chars().next().is_none_or(boundary)
                    {
                        word = "ساخت‌وساز".into();
                        used += distance + "و ساز".len();
                        break;
                    } else if f & 64 != 0 && f >> 12 >= 1 && COMPOUNDS.contains_key(&pair) {
                        word = COMPOUNDS[&pair].clone()
                    } else if f & 64 != 0
                        && f >> 12 >= 2
                        && matches!(word.as_str(), "طراحی" | "ذخیره")
                        && next == "شده"
                        && rest[next.len()..].split_whitespace().next() == Some("را")
                    {
                        word.push_str("‌شده")
                    } else {
                        break;
                    }
                    used += distance + next.len();
                }
                out.push_str(&word);
                s = &s[used..];
            }
        }
        out
    }
}

#[test]
fn writing() {
    let mut engine = Corrector::new(12287, "کیم لینک\tKimlink");
    for (a, b) in [
        (
            "من میخوام فایل های پروژه های ساختمانی رو که هفته گذشته آماده کرده ایم برای مهندس میرزایی ارسال کنم. میتونی گزارش های نقشه برداری و صورت وضعیت های پیمانکار ها رو هم بررسی کنی؟ چون هنوز بعضی از فایل های PDF و نقشه های AutoCAD به روزرسانی نشده اند.",
            "من می‌خوام فایل‌های پروژه‌های ساختمانی رو که هفته گذشته آماده کرده‌ایم برای مهندس میرزایی ارسال کنم. می‌تونی گزارش‌های نقشه‌برداری و صورت‌وضعیت‌های پیمانکارها رو هم بررسی کنی؟ چون هنوز بعضی از فایل‌های PDF و نقشه‌های AutoCAD به‌روزرسانی نشده‌اند.",
        ),
        (
            "میدان مینا دفتر تنها https://x.com/میروم\nکیم لینک",
            "میدان مینا دفتر تنها https://x.com/میروم\nKimlink",
        ),
        ("حرفه ای تر نمیخواهم", "حرفه‌ای‌تر نمی‌خواهم"),
    ] {
        assert_eq!(engine.run(a, true), b);
        assert_eq!(engine.run(b, true), b);
    }
    let mut advanced = Corrector::new(12287, "");
    assert_eq!(
        advanced.run("نقشه طراحی شده را ببین. فایل ذخیره شده است.", true),
        "نقشه طراحی‌شده را ببین. فایل ذخیره شده است."
    );
    assert_eq!(engine.run("می ‌ روم کتاب‌‌ها", true), "می‌روم کتاب‌ها");
    for noun in NOUN.iter() {
        for suffix in PLURAL {
            let expected = format!(
                "{noun}{}{suffix}",
                if matches!(*noun, "پیمانکار" | "کد") {
                    ""
                } else {
                    "‌"
                }
            );
            assert_eq!(engine.run(&format!("{noun} {suffix}"), true), expected);
            assert_eq!(engine.run(&expected, true), expected);
        }
    }
}
