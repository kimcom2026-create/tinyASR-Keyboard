use std::collections::HashMap;
use std::sync::LazyLock;
static VALUES: LazyLock<HashMap<&str, u64>> = LazyLock::new(|| {
    let mut m = HashMap::new();
    for (fa, en, base, step) in [
        (
            "صفر یک دو سه چهار پنج شش هفت هشت نه ده یازده دوازده سیزده چهارده پانزده شانزده هفده هجده نوزده",
            "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen",
            0,
            1,
        ),
        (
            "بیست سی چهل پنجاه شصت هفتاد هشتاد نود",
            "twenty thirty forty fifty sixty seventy eighty ninety",
            20,
            10,
        ),
        (
            "صد دویست سیصد چهارصد پانصد ششصد هفتصد هشتصد نهصد",
            "",
            100,
            100,
        ),
    ] {
        for words in [fa, en] {
            for (i, w) in words.split_whitespace().enumerate() {
                m.insert(w, base + i as u64 * step);
            }
        }
    }
    m.extend([
        ("یه", 1),
        ("پونصد", 500),
        ("پونزده", 15),
        ("شونزده", 16),
        ("هیجده", 18),
        ("هیشده", 18),
        ("چار", 4),
        ("شیش", 6),
        ("یکصد", 100),
        ("یک‌صد", 100),
        ("پانصد", 500),
    ]);
    m
});
fn scale(w: &str) -> u64 {
    match w {
        "هزار" | "thousand" => 1000,
        "میلیون" | "million" => 1000000,
        "میلیارد" | "billion" => 1000000000,
        "تریلیون" | "trillion" => 1000000000000,
        _ => 0,
    }
}
fn val(w: &str) -> Option<u64> {
    VALUES.get(w).copied()
}
fn at<'a>(w: &[&'a str], i: usize) -> &'a str {
    w.get(i).copied().unwrap_or("")
}
fn small(w: &[&str], mut i: usize) -> Option<(u64, usize)> {
    let mut v = val(at(w, i))?;
    i += 1;
    if v > 0 && v < 10 && at(w, i) == "hundred" {
        v *= 100;
        i += 1
    }
    loop {
        let sep = matches!(at(w, i), "و" | "and");
        let k = i + sep as usize;
        let Some(x) = val(at(w, k)) else { break };
        if (!sep && !at(w, k).is_ascii())
            || x == 0
            || !(v >= 100 && v % 100 == 0 && x < 100 || v >= 20 && v % 10 == 0 && x < 10)
        {
            break;
        }
        v += x;
        i = k + 1;
    }
    Some((v, i))
}
fn integer(w: &[&str], mut i: usize) -> Option<(u64, usize)> {
    let mut sum = 0u64;
    let mut prev = u64::MAX;
    loop {
        let (v, mut j) = if scale(at(w, i)) == 1000 {
            (1, i)
        } else {
            small(w, i)?
        };
        let mut unit = scale(at(w, j));
        if unit == 1000 && scale(at(w, j + 1)) == 1000000000 {
            unit = 1000000000000;
            j += 1
        }
        if unit == 0 {
            if prev >= 1000000 && prev != u64::MAX && v >= 100 {
                return None;
            }
            return Some((sum + v, j));
        }
        if unit >= prev || v == 0 || v >= 1000 {
            return None;
        }
        sum += v * unit;
        prev = unit;
        i = j + 1;
        if at(w, i) == "و" && at(w, i + 1) == "نیم" {
            return Some((sum + unit / 2, i + 2));
        }
        let k = i + usize::from(matches!(at(w, i), "و" | "and"));
        if val(at(w, k)).is_none() && scale(at(w, k)) == 0 {
            return Some((sum, i));
        }
        i = k;
    }
}
fn digits(w: &[&str], mut i: usize, repeat: bool) -> (String, usize) {
    let mut s = String::new();
    loop {
        let a = at(w, i);
        if repeat
            && matches!(a, "دو" | "سه" | "چهار")
            && at(w, i + 1) == "تا"
            && val(at(w, i + 2)).is_some_and(|x| x < 10)
            && scale(at(w, i + 3)) == 0
        {
            s.push_str(
                &val(at(w, i + 2))
                    .unwrap()
                    .to_string()
                    .repeat(val(a).unwrap() as usize),
            );
            i += 3;
        } else if let Some((v, j)) = integer(w, i) {
            s.push_str(&v.to_string());
            i = j
        } else if !a.is_empty() && a.bytes().all(|b| b.is_ascii_digit()) {
            s.push_str(a);
            i += 1
        } else {
            break;
        }
    }
    (s, i)
}
fn words(v: u64) -> String {
    if v == 0 {
        return "صفر".into();
    }
    let mut parts = vec![];
    let mut left = v;
    for (n, title) in [
        (1000000000000, "تریلیون"),
        (1000000000, "میلیارد"),
        (1000000, "میلیون"),
        (1000, "هزار"),
    ] {
        if left >= n {
            parts.push(format!("{} {title}", words(left / n)));
            left %= n
        }
    }
    for (n,title) in "نهصد هشتصد هفتصد ششصد پانصد چهارصد سیصد دویست صد نود هشتاد هفتاد شصت پنجاه چهل سی بیست نوزده هجده هفده شانزده پانزده چهارده سیزده دوازده یازده ده نه هشت هفت شش پنج چهار سه دو یک".split_whitespace().map(|t|(val(t).unwrap(),t)){
 if left>=n{parts.push(title.to_string());left-=n}
 }
    parts.join(" و ")
}
fn group(s: &str, sep: &str) -> String {
    let mut out = String::new();
    for (i, c) in s.char_indices() {
        if i > 0 && (s.len() - i) % 3 == 0 {
            out.push_str(sep)
        }
        out.push(c)
    }
    out
}
fn render(s: &str, en: bool) -> String {
    if en {
        return s.into();
    }
    s.chars()
        .map(|c| {
            if c.is_ascii_digit() {
                char::from_u32('۰' as u32 + c as u32 - 48).unwrap()
            } else {
                c
            }
        })
        .collect()
}
const MONTHS: &str = "فروردین اردیبهشت خرداد تیر مرداد شهریور مهر آبان آذر دی بهمن اسفند ژانویه فوریه مارس آوریل مه ژوئن ژوئیه اوت سپتامبر اکتبر نوامبر دسامبر";
fn ordinal(word: &str) -> Option<u64> {
    let day = match word {
        "اول" | "یکم" => 1,
        "دوم" => 2,
        "سوم" => 3,
        "چهارم" => 4,
        "پنجم" => 5,
        "ششم" => 6,
        "هفتم" => 7,
        "هشتم" => 8,
        "نهم" => 9,
        "دهم" => 10,
        "یازدهم" => 11,
        "دوازدهم" => 12,
        "سیزدهم" => 13,
        "چهاردهم" => 14,
        "پانزدهم" => 15,
        "شانزدهم" => 16,
        "هفدهم" => 17,
        "هجدهم" => 18,
        "نوزدهم" => 19,
        "بیستم" => 20,
        "سی‌ام" => 30,
        _ => val(word)?,
    };
    Some(day)
}
fn date(w: &[&str], i: usize, f: i32) -> Option<(String, usize)> {
    let prev = if i > 0 { w[i - 1] } else { "" };
    let (d, month, mut year, k) = if let Some((year, j)) = integer(w, i)
        && year >= 1000
        && matches!(at(w, j), "اسلش" | "ماه")
        && matches!(prev, "تاریخ" | "سال")
    {
        let m = ordinal(at(w, j + 1))?;
        if !(1..=12).contains(&m) || !matches!(at(w, j + 2), "اسلش" | "روز") {
            return None;
        }
        let (day, k) = integer(w, j + 3)?;
        (
            day,
            m as usize - 1 + if year >= 1700 { 12 } else { 0 },
            year,
            k,
        )
    } else {
        let mut j = i + 1;
        let mut day = ordinal(w[i])?;
        if matches!(day, 20 | 30)
            && at(w, j) == "و"
            && let Some(extra) = ordinal(at(w, j + 1))
            && extra < 10
        {
            day += extra;
            j += 2;
        }
        let name = at(w, j);
        let month = if matches!(name, "ماه" | "برج") {
            let m = ordinal(at(w, j + 1))?;
            if !(1..=12).contains(&m) {
                return None;
            }
            j += 1;
            m as usize - 1
        } else if prev == "تاریخ"
            && val(name).is_some_and(|x| (1..=12).contains(&x))
            && scale(at(w, j + 1)) == 1000
        {
            val(name)? as usize - 1
        } else {
            MONTHS.split_whitespace().position(|m| {
                m == if name == "امرداد" {
                    "مرداد"
                } else {
                    name
                }
            })?
        };
        let year_start = j + 1 + usize::from(at(w, j + 1) == "سال");
        let Some((y, k)) = integer(w, year_start) else {
            if day == 0
                || day > 31
                || matches!(at(w, j + 1), "شرکت" | "ساختمان" | "آهن")
                || matches!(name, "ماه" | "برج")
            {
                return None;
            }
            return Some((format!("{day} {name}"), j + 1));
        };
        (day, month, y, k)
    };
    if f & (1 << 27) != 0 && month < 12 && (300..500).contains(&year) {
        year += 1000
    }
    let original = || Some((w[i..k].join(" "), k));
    let max = if month < 6 {
        31
    } else if month < 11 {
        30
    } else if month == 11 {
        // Modern Solar Hijri years between the 1210 and 1635 calendar breaks.
        if !(1210..1635).contains(&year) && d == 30 {
            return original();
        }
        29 + usize::from(matches!(
            (year.saturating_sub(1210)) % 33,
            0 | 4 | 8 | 12 | 16 | 20 | 24 | 28
        ))
    } else {
        [
            31,
            28 + usize::from(year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)),
            31,
            30,
            31,
            30,
            31,
            31,
            30,
            31,
            30,
            31,
        ][month - 12]
    };
    if !(1..=max as u64).contains(&d) || !(1000..=9999).contains(&year) {
        return original();
    }
    Some((format!("{year}/{:02}/{d:02}", month % 12 + 1), k))
}
fn clock(w: &[&str], i: usize, f: i32) -> Option<(String, usize)> {
    let (mut h, mut j) = if at(w, i) == "یه" {
        (1, i + 1)
    } else {
        integer(w, i)?
    };
    if at(w, j) == "دقیقه" && at(w, j + 1) == "به" && h > 0 && h < 60 {
        let (next, k) = integer(w, j + 2)?;
        if next > 0 && next <= 24 {
            return Some((format!("{}:{:02}", next - 1, 60 - h), k));
        }
    }
    let mut min = 0;
    if at(w, i) == "یک" && at(w, i + 1) == "ربع" && at(w, i + 2) == "به" {
        h = integer(w, i + 3)?.0.checked_sub(1)?;
        j = integer(w, i + 3)?.1;
        min = 45
    } else if at(w, j) == "و" {
        match at(w, j + 1) {
            "نیم" => {
                min = 30;
                j += 2
            }
            "ربع" => {
                min = 15;
                j += 2
            }
            _ => {
                (min, j) = integer(w, j + 1)?;
                if at(w, j) != "دقیقه" {
                    return None;
                }
                j += 1
            }
        }
    } else if !matches!(at(w, j), "صبح" | "ظهر" | "بعدازظهر" | "عصر" | "شب") {
        return None;
    }
    if h > 23 || min > 59 {
        return Some((w[i..j].join(" "), j));
    }
    let mut seconds = String::new();
    if at(w, j) == "و"
        && let Some((sec, k)) = integer(w, j + 1)
        && sec < 60
        && at(w, k) == "ثانیه"
    {
        seconds = format!(":{sec:02}");
        j = k + 1;
    }
    let period = at(w, j);
    let morning = period == "صبح";
    if matches!(period, "صبح" | "ظهر" | "بعدازظهر" | "عصر" | "شب") {
        if h > 12 {
            return Some((w[i..=j].join(" "), j + 1));
        }
        if h == 12 && matches!(period, "شب" | "صبح") {
            h = 0
        } else if h < 12 && matches!(period, "بعدازظهر" | "عصر" | "شب" | "ظهر") {
            h += 12
        }
        j += 1;
    }
    let label = if f & (1 << 30) != 0 && matches!(period, "صبح" | "ظهر" | "بعدازظهر" | "عصر" | "شب")
    {
        format!(" {period}")
    } else {
        String::new()
    };
    let hour = if morning || f & (1 << 30) != 0 {
        format!("{h:02}")
    } else {
        h.to_string()
    };
    Some((format!("{hour}:{min:02}{seconds}{label}"), j))
}
fn convert(w: &[&str], i: usize, f: i32) -> Option<(String, usize)> {
    if f & (1 << 25) != 0 {
        for (cmd, mask, bits) in [
            ("به عدد و حروف", 3 << 17, 2 << 17),
            ("به حروف", 3 << 17, 1 << 17),
            ("به عدد", 3 << 17, 0),
            ("بدون جداکننده", 1 << 16, 0),
            ("عدد انگلیسی", 3 << 14, 2 << 14),
            ("عدد فارسی", 3 << 14, 1 << 14),
            ("رقم به رقم", 1 << 16, 0),
        ] {
            let count = cmd.split_whitespace().count();
            if i + count >= w.len() || !w[i..i + count].iter().copied().eq(cmd.split_whitespace()) {
                continue;
            }
            let k = i + count;
            if cmd == "رقم به رقم" {
                let (raw, j) = digits(w, k, true);
                if !raw.is_empty() {
                    return Some((render(&raw, f >> 14 & 3 == 2), j));
                }
                return None;
            }
            let (mut value, j) = convert(w, k, (f & !mask & !(1 << 25)) | bits)?;
            if !value.chars().any(char::is_numeric) && cmd != "به حروف" {
                return None;
            }
            if cmd == "به حروف" || cmd == "به عدد و حروف" {
                let (n, stop) = integer(w, k)?;
                if stop != j {
                    return None;
                }
                if cmd == "به حروف" {
                    value = words(n)
                } else if !value.contains('(') {
                    value = format!("{value} ({})", words(n))
                }
            }
            return Some((value, j));
        }
    }
    let prev = if i == 0 { "" } else { w[i - 1] };
    let context = &w[i.saturating_sub(4)..i];
    let id = context.iter().any(|v| {
        matches!(
            *v,
            "شماره"
                | "کد"
                | "شناسه"
                | "شبا"
                | "تلفن"
                | "موبایل"
                | "کارت"
                | "حساب"
                | "پلاک"
                | "فاکتور"
                | "پرونده"
                | "قرارداد"
                | "صفحه"
                | "سال"
                | "نسخه"
                | "رمز"
        )
    });
    let bank = context
        .iter()
        .any(|v| matches!(*v, "کارت" | "شبا" | "حساب" | "IR"));
    let sign = match w[i] {
        "منفی" => "−",
        "مثبت" => "+",
        _ => "",
    };
    if w[i] == "هزار" && at(w, i + 1) == "و" && at(w, i + 2) == "یک" && at(w, i + 3) == "شب"
    {
        return Some(("هزار و یک شب".into(), i + 4));
    }
    if w[i] == "هفت" && prev == "میدان" && at(w, i + 1) == "تیر" {
        return None;
    }
    if w[i] == "صد" && at(w, i + 1) == "درصد" && at(w, i + 2) == "درست" {
        return None;
    }
    if w[i] == "نه" && at(w, i + 1) == "" && !id && i > 0 {
        return None;
    }
    let a = i + usize::from(!sign.is_empty());
    let first = at(w, a);
    let mut en = match (f >> 14) & 3 {
        1 => false,
        2 => true,
        _ => {
            first.is_ascii()
                && !w
                    .iter()
                    .any(|t| t.contains(|c: char| ('آ'..='ی').contains(&c)))
        }
    };
    if f & 1 << 20 != 0 || bank && f & 1 << 21 != 0 {
        en = true
    }
    if f & 1 << 22 != 0 {
        if f & (1 << 28) == 0
            && !matches!(prev, "شماره" | "کد" | "پلاک")
            && let Some((s, j)) = date(w, i, f)
        {
            return Some((render(&s, en || s.starts_with('2') && f >> 14 & 3 == 0), j));
        }
        if f & (1 << 29) == 0 && (prev == "ساعت" || prev == "تا" && context.contains(&"ساعت"))
        {
            if let Some((s, j)) = clock(w, i, f) {
                return Some((render(&s, en), j));
            }
        }
    }
    if matches!(first, "یه" | "یک")
        && !id
        && val(at(w, a + 1)).is_none()
        && scale(at(w, a + 1)) == 0
        && matches!(
            at(w, a + 1),
            "بار"
                | "نفر"
                | "روز"
                | "کم"
                | "لحظه"
                | "چیز"
                | "جور"
                | "دفعه"
                | "وقتی"
                | "مدت"
                | "مقدار"
                | "سری"
                | "بارم"
        )
    {
        return None;
    }
    if first == "سی" && matches!(at(w, a + 1), "شارپ" | "پلاس" | "دی" | "پی" | "اس")
    {
        return None;
    }
    if first == "نه"
        && matches!(
            at(w, a + 1),
            "من" | "این" | "اون" | "نمیخوام" | "نمی‌خوام" | "بله" | "خیر"
        )
    {
        return None;
    }
    if first == "نیم" && matches!(prev, "در" | "ابعاد") {
        return Some((render(if en { "0.5" } else { "0٫5" }, en), a + 1));
    }
    let sequence = id
        || first == "صفر"
        || first == "zero"
        || sign == "+" && at(w, a) == "نود" && at(w, a + 2) == "هشت";
    let (v, mut j) = integer(w, a)?;
    if matches!(first, "یه" | "یک")
        && scale(at(w, a + 1)) == 0
        && prev == "و"
        && at(w, a + 1) == "شب"
    {
        return None;
    }
    if first == "نه"
        && prev.is_empty()
        && at(w, j) != ""
        && val(at(w, j)).is_none()
        && !matches!(
            at(w, j),
            "متر"
                | "درصد"
                | "ممیز"
                | "تومان"
                | "کیلوگرم"
                | "و"
                | "دقیقه"
                | "ساعت"
                | "نفر"
                | "تا"
        )
        && scale(at(w, a + 1)) == 0
        && j == a + 1
    {
        return None;
    }
    if matches!(first, "یک" | "یه")
        && j == a + 1
        && !id
        && i + 1 < w.len()
        && !matches!(
            at(w, j),
            "ممیز"
                | "درصد"
                | "دوم"
                | "سوم"
                | "چهارم"
                | "نقطه"
                | "و"
                | "متر"
                | "تومان"
                | "تومن"
                | "ساعت"
                | "میلی‌متر"
                | "کیلوگرم"
                | "تا"
        )
        && val(at(w, j)).is_none()
        && prev != "و"
    {
        return None;
    }
    if !id
        && sign.is_empty()
        && val(at(w, j)).is_some()
        && first != "صفر"
        && first != "zero"
        && val(at(w, j + 1)).is_none()
    {
        let mut k = j + 1;
        while k < w.len() && (val(w[k]).is_some() || scale(w[k]) > 0 || w[k] == "و") {
            k += 1
        }
        return Some((w[i..k].join(" "), k));
    }
    if !id
        && at(w, j) == "و"
        && val(at(w, j + 1)).is_some()
        && at(w, j + 2) != "چهارم"
        && i == 0
        && w.len() == j + 2
    {
        return Some((w[i..].join(" "), w.len()));
    }
    let mut raw = v.to_string();
    let mut serial = false;
    if sequence
        && at(w, j) == "تا"
        && val(at(w, j + 1)).is_some_and(|x| x < 10)
        && scale(at(w, j + 2)) == 0
        && matches!(v, 2..=4)
    {
        let (s, k) = digits(w, a, true);
        raw = s;
        j = k;
        serial = true;
    }
    if !serial
        && (sequence || val(at(w, j)).is_some())
        && !matches!(at(w, j), "ممیز" | "point" | "درصد")
    {
        let (s, k) = digits(w, a, sequence);
        if k > j {
            raw = s;
            j = k;
            serial = true
        }
    }
    if matches!(prev, "نسخه" | "پایتون" | "پی" | "IP" | "ورژن")
        && matches!(at(w, j), "نقطه" | "point")
    {
        let mut parts = vec![raw.clone()];
        while matches!(at(w, j), "نقطه" | "point") {
            let (part, k) = digits(w, j + 1, false);
            if part.is_empty() {
                return None;
            }
            parts.push(part);
            j = k
        }
        if prev == "پی" || prev == "IP" {
            if parts.len() != 4 || parts.iter().any(|p| p.parse::<u8>().is_err()) {
                return None;
            }
        }
        return Some((parts.join("."), j));
    }
    let mut fraction = String::new();
    if matches!(at(w, j), "ممیز" | "point") {
        let (s, k) = digits(w, j + 1, false);
        if s.is_empty() {
            return None;
        }
        fraction = s;
        j = k;
    } else if at(w, j) == "و" {
        let (part, n) = match (at(w, j + 1), at(w, j + 2)) {
            ("نیم", _) => ("5", 2),
            ("یک", "چهارم") => ("25", 3),
            ("سه", "چهارم") => ("75", 3),
            _ => ("", 0),
        };
        if n > 0 {
            fraction = part.into();
            j += n
        }
    } else if let Some(d) = [
        "",
        "یکم",
        "دوم",
        "سوم",
        "چهارم",
        "پنجم",
        "ششم",
        "هفتم",
        "هشتم",
        "نهم",
        "دهم",
    ]
    .iter()
    .position(|x| *x == at(w, j) && !x.is_empty())
    {
        if v < d as u64 && prev != "طبقه" {
            return Some((render(&format!("{v}/{d}"), en), j + 1));
        }
    }
    let money = matches!(
        at(w, j),
        "تومان" | "تومن" | "ریال" | "دلار" | "پوند" | "درهم" | "یورو"
    );
    if bank && context.contains(&"کارت") && raw.len() == 16 && f & 1 << 23 != 0 {
        raw = raw
            .as_bytes()
            .chunks(4)
            .map(|p| std::str::from_utf8(p).unwrap())
            .collect::<Vec<_>>()
            .join(" ")
    }
    if sign == "+" && raw.starts_with("98") && raw.len() > 4 {
        en = true
    }
    if f & (1 << 26) != 0 && raw.len() == 11 && raw.starts_with("09") && serial {
        raw = format!("{} {} {}", &raw[..4], &raw[4..7], &raw[7..])
    }
    let sep = if en { "," } else { "٬" };
    let mut result = if !serial && !id && f & 65536 != 0 {
        group(&raw, sep)
    } else {
        raw
    };
    if !fraction.is_empty() {
        result.push(if en { '.' } else { '٫' });
        result.push_str(&fraction)
    }
    result = render(&format!("{sign}{result}"), en);
    if money && fraction.is_empty() && !serial && sign.is_empty() {
        let spelled = words(v);
        result = match f >> 17 & 3 {
            1 => spelled,
            2 => format!("{result} ({spelled})"),
            3 => format!("{spelled} ({result})"),
            _ => result,
        };
        if at(w, j) == "تومن" && f & 1 << 19 != 0 {
            result.push_str(" تومان");
            j += 1
        }
    }
    if at(w, j) == "درصد" {
        result.push(if en { '%' } else { '٪' });
        j += 1
    }
    Some((result, j))
}
pub fn run(text: &str, f: i32) -> String {
    if f & 1 << 24 == 0 {
        return text.into();
    }
    let mut out = String::new();
    let mut rest = text;
    let mut code = false;
    while !rest.is_empty() {
        let c = rest.chars().next().unwrap();
        if c == '`' {
            code = !code
        }
        if code || c == '`' || c.is_whitespace() || "«»()؟!؛.".contains(c) {
            out.push(c);
            rest = &rest[c.len_utf8()..];
            continue;
        }
        let n = rest
            .find(['`', '\n', '\r', '!', '؟', '؛', '«', '»', '(', ')'])
            .unwrap_or(rest.len());
        let span = &rest[..n];
        if [
            "شماره کارت ",
            "کد تأیید ",
            "کد تایید ",
            "صفر ",
            "مثبت نود و هشت",
            "شماره تلفن ",
            "شماره همراه ",
        ]
        .iter()
        .any(|p| span.starts_with(p))
            && span.contains("، ")
        {
            let mut consumed: usize = 0;
            for t in span.split(' ') {
                let key = t.trim_end_matches('،');
                if val(key).is_none()
                    && !matches!(
                        key,
                        "شماره"
                            | "کارت"
                            | "کد"
                            | "تأیید"
                            | "تایید"
                            | "تلفن"
                            | "همراه"
                            | "مثبت"
                            | "تا"
                            | "و"
                            | "من"
                    )
                {
                    break;
                }
                consumed += t.len() + 1;
            }
            let end = (consumed.saturating_sub(1)).min(span.len());
            let prefix = span[..end].trim_end_matches('،');
            if prefix.contains("، ") {
                let flattened = prefix.replace("، ", " ");
                let converted = run(&flattened, f);
                if converted.chars().filter(|x| x.is_numeric()).count() >= 3 {
                    out.push_str(&converted);
                    rest = &rest[prefix.len()..];
                    continue;
                }
            }
        }
        let mut w = vec![];
        let mut ends = vec![];
        let mut pos = 0;
        for token in span.split_whitespace().take(64) {
            let start = pos + span[pos..].find(token).unwrap();
            if start > pos && &span[pos..start] != " " {
                break;
            }
            let clean = token.trim_end_matches(['،', ',', '.']);
            if clean.is_empty() {
                break;
            }
            w.push(clean);
            ends.push(start + clean.len());
            pos = start + token.len();
            if clean.len() < token.len() {
                break;
            }
        }
        if w.is_empty() {
            out.push(c);
            rest = &rest[c.len_utf8()..];
            continue;
        }
        let mut i = 0;
        while i < w.len() {
            let offset = if i == 0 { 0 } else { ends[i - 1] + 1 };
            if offset > 0 {
                out.push_str(&span[ends[i - 1]..offset])
            }
            let start = span[offset..].find(w[i]).unwrap_or(0) + offset;
            out.push_str(&span[offset..start]);
            if w[i].contains(['@', '/', '_', '\\'])
                || w[i].starts_with(['#', '`'])
                || w[i].contains("`")
            {
                out.push_str(w[i]);
                i += 1;
                continue;
            }
            if w[i] == "و" && i > 0 && matches!(w[i - 1], "تا" | "الی") {
                out.push_str("و");
                i += 1;
                continue;
            }
            if i == 0 && w.len() == 2 && w[0] == "صفر" && val(w[1]).is_some_and(|x| x >= 10) {
                out.push_str(&span[..ends[1]]);
                i += 2;
                continue;
            }
            if w[i] == "صورت" && at(&w, i + 1) == "وضعیت" && at(&w, i + 2) == "شماره" && f & 1 != 0
            {
                out.push_str("صورت‌وضعیت");
                i += 2;
                continue;
            }
            if w[i] == "در"
                && out.ends_with(" ")
                && i > 0
                && (val(at(&w, i + 1)).is_some() || at(&w, i + 1) == "نیم")
                && w[i + 1..].iter().take(6).any(|x| {
                    x.starts_with("متر")
                        || x.contains("سانتی")
                        || x.contains("میلی")
                        || *x == "ابعاد"
                })
                && out.trim_end().ends_with(char::is_numeric)
            {
                out.push('×');
                i += 1;
                continue;
            }
            if w[i] == "آی" && at(&w, i + 1) == "پی" && w[i + 2..].contains(&"نقطه") {
                out.push_str("IP");
                i += 2;
                continue;
            }
            if let Some((value, j)) = convert(&w, i, f) {
                out.push_str(&value);
                i = j
            } else {
                let mut j = i + 1;
                if scale(w[i]) > 0 || val(w[i]).is_some() && scale(at(&w, i + 1)) > 0 {
                    while j < w.len() && (val(w[j]).is_some() || scale(w[j]) > 0 || w[j] == "و") {
                        j += 1
                    }
                }
                out.push_str(&span[start..ends[j - 1]]);
                i = j
            }
        }
        rest = &rest[*ends.last().unwrap()..];
    }
    out
}
#[test]
fn examples() {
    let flags = 1 | 1 << 24 | 1 << 16 | 1 << 19 | 1 << 22 | 1 << 23;
    let mut errors = 0;
    for line in include_str!("number_cases.tsv").lines() {
        let (a, b) = line.split_once('\t').unwrap();
        let actual = run(a, flags);
        if actual != b {
            eprintln!("{a} => {actual} expected {b}");
            errors += 1
        }
        assert_eq!(run(&actual, flags), actual);
    }
    assert_eq!(errors, 0);
    assert_eq!(
        run("به عدد و حروف دو میلیون تومان", flags | 1 << 25),
        "۲٬۰۰۰٬۰۰۰ (دو میلیون) تومان"
    );
    assert_eq!(
        run("به حروف سه میلیون و پانصد هزار", flags | 1 << 25),
        "سه میلیون و پانصد هزار"
    );
    assert_eq!(
        run("شماره کارت دو تا صفر سه چهار، پنج شش، بله، فعلاً", flags),
        "شماره کارت ۰۰۳۴۵۶، بله، فعلاً"
    );
    assert_eq!(run("کد دو تا هفت", flags), "کد ۷۷");
    assert_eq!(run("کد صفر صفر سه چهار", 0), "کد صفر صفر سه چهار");
    for (a, b) in [
        ("سی‌ام اسفند هزار و چهارصد و سه", "۱۴۰۳/۱۲/۳۰"),
        (
            "سی‌ام اسفند هزار و چهارصد و چهار",
            "سی‌ام اسفند هزار و چهارصد و چهار",
        ),
        ("ساعت دوازده شب", "ساعت ۰۰:۰۰ شب"),
        ("ساعت هشت و نیم صبح", "ساعت ۰۸:۳۰ صبح"),
        ("دوازدهم مرداد", "۱۲ مرداد"),
    ] {
        assert_eq!(run(a, flags | 1 << 30), b);
    }
    for (a, b) in [
        (
            "تاریخ هزار و چهارصد و پنج اسلش پنج اسلش دوازده",
            "تاریخ ۱۴۰۵/۰۵/۱۲",
        ),
        ("اول برج پنج هزار و چهارصد و پنج", "۱۴۰۵/۰۵/۰۱"),
        ("دوازدهم ماه پنجم سال هزار و چهارصد و پنج", "۱۴۰۵/۰۵/۱۲"),
        ("سی و یکم شهریور هزار و چهارصد و پنج", "۱۴۰۵/۰۶/۳۱"),
        ("ساعت ده دقیقه به هشت", "ساعت ۷:۵۰"),
    ] {
        assert_eq!(run(a, flags), b);
    }
    for n in 0..=1600 {
        let expected = render(&group(&n.to_string(), "٬"), false);
        assert_eq!(run(&words(n), flags), expected, "{n}");
    }
}
