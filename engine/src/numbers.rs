//! Numbers in the file of learned words.

/// With 17 digits, which is enough to read exactly the same number again
pub fn precise(v: f64) -> String {
    let scientific = format!("{v:.16e}");
    let Some((digits, exponent)) = scientific.split_once('e') else { return scientific };
    let exponent: i32 = exponent.parse().unwrap_or(0);
    let trim = |s: &str| s.trim_end_matches('0').trim_end_matches('.').to_owned();
    if !(-4..17).contains(&exponent) {
        let sign = if exponent < 0 { '-' } else { '+' };
        return format!("{}e{sign}{:02}", trim(digits), exponent.abs());
    }
    let fixed = format!("{v:.*}", (16 - exponent) as usize);
    if fixed.contains('.') { trim(&fixed) } else { fixed }
}

/// The number at the start of the text, if it is one that makes sense
pub fn number(text: &str) -> Option<f64> {
    text.split_whitespace().next()?.parse().ok().filter(|v: &f64| v.is_finite())
}
