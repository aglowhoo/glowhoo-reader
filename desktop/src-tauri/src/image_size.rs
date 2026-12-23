//! 絵の幅と高さを、始まりの部分だけ読んで調べる（JPEG・PNG・GIF・WebP）。
//! 先に大きさを書いておくと、読書画面は絵の読み込みを待たずにページを割れる。

use std::io::{self, Read};

pub fn read(data: &mut impl Read) -> Option<(u32, u32)> {
    let mut start = [0; 2];
    data.read_exact(&mut start).ok()?;
    let size = match &start {
        [0xFF, 0xD8] => jpeg(data)?,
        b"\x89P" => {
            let b: [u8; 22] = take(data)?;
            (&b[..6] == b"NG\r\n\x1A\n").then_some((be32(&b[14..]), be32(&b[18..])))?
        }
        b"GI" => {
            let b: [u8; 8] = take(data)?;
            (b[0] == b'F').then_some((le16(&b[4..]), le16(&b[6..])))?
        }
        b"RI" => webp(&take(data)?)?,
        _ => return None,
    };
    (size.0 > 0 && size.1 > 0).then_some(size)
}

/// 大きさの書いてある区切り（SOF）まで、ほかの区切りを読み飛ばす
fn jpeg(data: &mut impl Read) -> Option<(u32, u32)> {
    loop {
        let [mut mark, mut kind]: [u8; 2] = take(data)?;
        // 区切りの前には、いくつでも FF を並べてよい
        while mark == 0xFF && kind == 0xFF {
            [kind] = take(data)?;
        }
        if mark != 0xFF {
            return None;
        }
        mark = kind;
        if matches!(mark, 0x01 | 0xD0..=0xD8) {
            continue;
        }
        let length = u64::from(u16::from_be_bytes(take(data)?)).checked_sub(2)?;
        match mark {
            // C4・C8・CC は大きさの区切りではない
            0xC0..=0xCF if !matches!(mark, 0xC4 | 0xC8 | 0xCC) => {
                let b: [u8; 5] = take(data)?;
                return Some((be16(&b[3..]), be16(&b[1..])));
            }
            0xD9 | 0xDA => return None,
            _ => {
                if io::copy(&mut data.by_ref().take(length), &mut io::sink()).ok()? < length {
                    return None;
                }
            }
        }
    }
}

/// b はファイルの3バイト目から
fn webp(b: &[u8; 28]) -> Option<(u32, u32)> {
    if &b[6..10] != b"WEBP" {
        return None;
    }
    let le24 = |i: usize| u32::from_le_bytes([b[i], b[i + 1], b[i + 2], 0]);
    match &b[10..14] {
        b"VP8 " => Some((le16(&b[24..]) & 0x3FFF, le16(&b[26..]) & 0x3FFF)),
        b"VP8L" => {
            let bits = u32::from_le_bytes([b[19], b[20], b[21], b[22]]);
            Some(((bits & 0x3FFF) + 1, (bits >> 14 & 0x3FFF) + 1))
        }
        b"VP8X" => Some((le24(22) + 1, le24(25) + 1)),
        _ => None,
    }
}

fn take<const N: usize>(data: &mut impl Read) -> Option<[u8; N]> {
    let mut b = [0; N];
    data.read_exact(&mut b).ok()?;
    Some(b)
}

fn be32(b: &[u8]) -> u32 {
    u32::from_be_bytes([b[0], b[1], b[2], b[3]])
}

fn be16(b: &[u8]) -> u32 {
    u32::from(u16::from_be_bytes([b[0], b[1]]))
}

fn le16(b: &[u8]) -> u32 {
    u32::from(u16::from_le_bytes([b[0], b[1]]))
}

#[cfg(test)]
mod tests {
    use super::read;

    fn size(parts: &[&[u8]]) -> Option<(u32, u32)> {
        read(&mut parts.concat().as_slice())
    }

    #[test]
    fn reads_sizes() {
        assert_eq!(size(&[b"\x89PNG\r\n\x1A\n\0\0\0\x0DIHDR", &[0, 0, 1, 0xA4, 0, 0, 2, 0x58]]), Some((420, 600)));
        assert_eq!(size(&[b"GIF89a", &[0xA4, 1, 0x58, 2]]), Some((420, 600)));
        // 付け足しの情報（APP1）と DHT（C4）を飛ばし、FF を余分に並べた SOF2 を読む
        let jpeg: [&[u8]; 4] = [&[0xFF, 0xD8, 0xFF, 0xE1, 0, 5, 0xFF, 0xC0, 9], &[0xFF, 0xC4, 0, 3, 1], &[0xFF, 0xFF, 0xC2, 0, 17, 8], &[2, 0x58, 1, 0xA4]];
        assert_eq!(size(&jpeg), Some((420, 600)));
    }

    #[test]
    fn reads_webp() {
        let head = b"RIFF\0\0\0\0WEBP";
        assert_eq!(size(&[head, b"VP8 \0\0\0\0", &[0, 0, 0, 0x9D, 1, 0x2A], &[0xA4, 1, 0x58, 2]]), Some((420, 600)));
        let bits: u32 = 419 | 599 << 14;
        assert_eq!(size(&[head, b"VP8L\0\0\0\0", &[0x2F], &bits.to_le_bytes(), &[0; 5]]), Some((420, 600)));
        assert_eq!(size(&[head, b"VP8X\0\0\0\0", &[0; 4], &[0xA3, 1, 0], &[0x57, 2, 0]]), Some((420, 600)));
    }

    #[test]
    fn gives_up_on_broken_images() {
        assert_eq!(size(&[b"<svg xmlns='http://www.w3.org/2000/svg'/>"]), None);
        assert_eq!(size(&[b"\x89PNG"]), None);
        assert_eq!(size(&[&[0xFF, 0xD8, 0xFF, 0xE0, 0xFF, 0xFF, 1, 2]]), None);
        assert_eq!(size(&[&[0xFF, 0xD8, 0xFF, 0xE0, 0, 1]]), None);
    }
}
