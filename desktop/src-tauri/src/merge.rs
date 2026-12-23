//! 手元の本棚と、同期ファイルの本棚を合わせる。スマホ版の `drive/SyncMerge.kt` と同じ決まり。
//! 決まりを変えるときは、`shared-tests/sync/` の筋書きと両方のコードを直す。
//!
//! - 本棚・段の構成と、本の置き場所・並びは、最後に変えた端末（layout_updated_at）にすべて合わせる
//! - 合わせた先にない、片方にだけあるドライブの本は「未分類」に置く
//! - 初めてつないだ端末では、ドライブの本棚を残し、手元の本棚を後ろに足す
//! - 読書位置は last_read_at が新しいほう。しおりは両方。マークは同じものなら updated_at が新しいほう
//! - 消したしおり・マークと外した本は、tombstones でほかの端末からも消す
//! - パソコンの中から取り込んだ本は同期しない

use std::collections::{BTreeMap, HashMap, HashSet};

use crate::model::{Book, LibraryState, Mark, UNSORTED};
use crate::sync_file::SyncFile;

type Tombstones = BTreeMap<String, i64>;

/// first_time：このパソコンが、この同期ファイルとまだ合わせたことがない。
/// hidden：隠しフォルダにある本のファイル id（つながり先が違うときに、どちらを残すかを決める）
pub fn merge(local: &LibraryState, remote: &SyncFile, first_time: bool, hidden: &HashSet<String>, now: i64) -> LibraryState {
    let mut tomb = local.tombstones.clone();
    for (k, v) in &remote.tombstones {
        let at = tomb.entry(k.clone()).or_insert(*v);
        *at = (*at).max(*v);
    }

    let theirs: HashMap<&str, &Book> = remote.books.iter().map(|b| (b.id.as_str(), b)).collect();
    // 初めてつないだときは、手元の本棚のほうが新しくても、ドライブの本棚を消さずに後ろへ足す
    let join = first_time && local.shelves.iter().all(|l| remote.shelves.iter().all(|r| r.id != l.id));
    let use_remote = !join && remote.layout_updated_at > local.layout_updated_at;
    let same_layout = remote.layout_updated_at == local.layout_updated_at;
    let shelves = if join {
        [remote.shelves.as_slice(), &local.shelves].concat()
    } else if use_remote {
        remote.shelves.clone()
    } else {
        local.shelves.clone()
    };
    let layout_at = remote.layout_updated_at.max(local.layout_updated_at);

    // 外したドライブの本は、外したあとに加え直していなければ、どの端末からも外す
    // （本の id はドライブのファイルから決まるので、加え直した本は前と同じ id になる）
    let removed = |b: &Book, other: Option<&Book>| !alive(&tomb, "k", &b.id, b.added_at.max(other.map_or(0, |o| o.added_at)));

    let mut books: Vec<Book> = vec![];
    for l in &local.books {
        let r = theirs.get(l.id.as_str()).copied();
        if !l.is_drive() {
            books.push(l.clone());
        } else if removed(l, r) {
            continue;
        } else if let Some(r) = r {
            // 構成が同じ時刻なら、後から加え直したほうの置き場所にする
            let remote_place = join || use_remote || same_layout && r.added_at > l.added_at;
            books.push(merge_book(l, r, remote_place, hidden, &tomb));
        } else {
            books.push(if use_remote { to_inbox(l.clone()) } else { l.clone() });
        }
    }
    let mine: HashSet<&str> = local.books.iter().map(|b| b.id.as_str()).collect();
    for r in remote.books.iter().filter(|b| !mine.contains(b.id.as_str()) && !removed(b, None)) {
        let mut b = r.clone();
        b.bookmarks.retain(|m| alive(&tomb, "b", &m.id, m.created_at));
        b.marks.retain(|m| alive(&tomb, "m", &m.id, m.updated_at));
        // 構成を変えていない（同じ時刻の）端末どうしなら、届いた置き場所をそのまま使える
        books.push(if join || use_remote || same_layout { b } else { to_inbox(b) });
    }

    // 残したほうの構成にない段に置いていた本（パソコンの中から取り込んだ本など）は「未分類」へ
    let rows: HashSet<&str> = shelves.iter().flat_map(|s| s.rows.iter().map(|r| r.id.as_str())).chain([UNSORTED]).collect();
    let books = books.into_iter().map(|b| if rows.contains(b.row_id.as_str()) { b } else { to_inbox(b) }).collect();
    let current = &local.current_shelf_id;
    LibraryState {
        current_shelf_id: if shelves.iter().any(|s| s.id == *current) { current.clone() } else { UNSORTED.into() },
        books,
        shelves,
        layout_updated_at: if join && !local.shelves.is_empty() { now.max(layout_at + 1) } else { layout_at },
        tombstones: tomb,
    }
}

/// 並びを決めずにおくと、`Library` が段の左端に置く
fn to_inbox(mut b: Book) -> Book {
    b.row_id = UNSORTED.into();
    b.pos = None;
    b
}

/// 消した記録がないか、消したあとに加え（変え）直したものか
fn alive(tomb: &Tombstones, kind: &str, id: &str, time: i64) -> bool {
    tomb.get(&format!("{kind}:{id}")).is_none_or(|at| *at < time)
}

fn merge_book(l: &Book, r: &Book, remote_place: bool, hidden: &HashSet<String>, tomb: &Tombstones) -> Book {
    let mut b = l.clone();
    b.added_at = l.added_at.max(r.added_at);
    if remote_place {
        b.row_id = r.row_id.clone();
        b.pos = r.pos;
    }
    if r.last_read_at > l.last_read_at {
        b.location = r.location;
        b.progress = r.progress;
        b.last_read_at = r.last_read_at;
    }
    // ほかの端末で隠しフォルダへの移し替えが済んでいたら、写したほうのファイルにつなぐ
    if l.drive_id.is_empty() || hidden.contains(&r.drive_id) && !hidden.contains(&l.drive_id) {
        b.drive_id = r.drive_id.clone();
    }
    b.bookmarks.extend(r.bookmarks.iter().filter(|m| l.bookmarks.iter().all(|x| x.id != m.id)).cloned());
    b.bookmarks.retain(|m| alive(tomb, "b", &m.id, m.created_at));
    for m in &r.marks {
        let same: Option<&mut Mark> = b.marks.iter_mut().find(|x| x.id == m.id);
        match same {
            // 同じ時刻なら手元のほうを残す
            Some(x) if m.updated_at > x.updated_at => *x = m.clone(),
            Some(_) => {}
            None => b.marks.push(m.clone()),
        }
    }
    b.marks.retain(|m| alive(tomb, "m", &m.id, m.updated_at));
    b.marks.sort_by_key(|m| m.created_at);
    b
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    /// (id, 作った時刻, 変えた時刻, メモ)
    fn state(marks: &[(&str, i64, i64, &str)]) -> LibraryState {
        let at = json!({ "spine": 0, "offset": 0 });
        let marks: Vec<_> = marks
            .iter()
            .map(|(id, created, updated, note)| json!({ "id": id, "start": at, "end": at, "createdAt": created, "updatedAt": updated, "note": note }))
            .collect();
        serde_json::from_value(json!({ "books": [{ "id": "a", "source": "drive", "pos": 0, "marks": marks }] })).unwrap()
    }

    /// マークは筋書きにないので、ここで確かめる
    #[test]
    fn マークは新しいほうを残し消したものは戻らない() {
        let mut local = state(&[("新", 30, 90, "手元"), ("同", 10, 50, "手元"), ("消", 5, 5, "")]);
        local.tombstones.insert("m:届消".into(), 70);
        let mut other = state(&[("新", 30, 40, "届いた"), ("同", 10, 50, "届いた"), ("届", 20, 20, ""), ("届消", 1, 70, ""), ("消", 5, 5, "")]);
        other.tombstones.insert("m:消".into(), 60);
        let remote = crate::sync_file::parse(&crate::sync_file::to_json(&other).unwrap()).unwrap();
        let merged = merge(&local, &remote, false, &HashSet::new(), 100);
        let marks: Vec<_> = merged.books[0].marks.iter().map(|m| (m.id.as_str(), m.note.as_str())).collect();
        assert_eq!(marks, [("同", "手元"), ("届", ""), ("新", "手元")]);

        // 届いたほうが新しければ、そちらにする
        let back = merge(&other, &crate::sync_file::parse(&crate::sync_file::to_json(&local).unwrap()).unwrap(), false, &HashSet::new(), 100);
        assert_eq!(back.books[0].marks.iter().find(|m| m.id == "新").unwrap().note, "手元");
    }
}
