//! 本棚の操作。スマホ版の `data/Library.kt` と同じ決まりで、変えた時刻と消した記録を付ける
//! （同期で、どの端末の変更を残すかを決めるのに使う）。
//! 保存は `store`、本のファイルの出し入れは、ここではしない。

use std::cmp::Ordering;
use std::collections::{HashMap, HashSet};

use crate::model::{Book, LibraryState, Shelf, ShelfRow, UNSORTED, WOOD_COUNT, wood_of};

/// 消したしおり・マークの記録を残しておく長さ（60日）
const KEEP_TOMBSTONES: i64 = 60 * 24 * 60 * 60 * 1000;

pub struct Library {
    state: LibraryState,
    /// 起動してから本棚を変えた回数。まだ送っていない変更があるかを見分ける
    edits: u64,
    /// 今の時刻（1970年からのミリ秒）
    clock: Box<dyn Fn() -> i64 + Send>,
}

impl Library {
    pub fn new(state: LibraryState, clock: impl Fn() -> i64 + Send + 'static) -> Self {
        Self { state: with_positions(state), edits: 0, clock: Box::new(clock) }
    }

    pub fn state(&self) -> &LibraryState {
        &self.state
    }

    pub fn edits(&self) -> u64 {
        self.edits
    }

    /// 本棚・本を変える。変わったら true。
    /// - 本棚・段の構成か、ドライブの本の段・並びが変わったら layout_updated_at を進める。
    ///   本を加えただけでは進めない（並べ替えていないのに、ほかの端末の並びを上書きしないように）
    /// - しおり・マーク・ドライブの本が消えたら、tombstones に時刻を残す
    /// - 加えた本と、ほかの段へ移した本は、その段の左端に置く。placed は、並びを決めて置いた本
    fn update(&mut self, placed: Option<&str>, change: impl FnOnce(&mut LibraryState)) -> bool {
        let old = self.state.clone();
        change(&mut self.state);
        if self.state == old {
            return false;
        }
        self.edits += 1;
        let now = (self.clock)();
        let n = &mut self.state;
        let old_books: HashMap<&str, &Book> = old.books.iter().map(|b| (b.id.as_str(), b)).collect();
        place_at_left(&mut n.books, &old_books, placed);

        let moved = |b: &Book| b.is_drive() && old_books.get(b.id.as_str()).is_some_and(|o| o.row_id != b.row_id || o.pos != b.pos);
        if n.shelves != old.shelves || n.books.iter().any(moved) {
            // 端末どうしの時計がずれていても、見たものより後に変えたと分かるようにする
            n.layout_updated_at = now.max(old.layout_updated_at + 1);
        }

        for b in &n.books {
            let Some(o) = old_books.get(b.id.as_str()) else { continue };
            for m in o.bookmarks.iter().filter(|m| b.bookmarks.iter().all(|x| x.id != m.id)) {
                n.tombstones.insert(format!("b:{}", m.id), now);
            }
            for m in o.marks.iter().filter(|m| b.marks.iter().all(|x| x.id != m.id)) {
                n.tombstones.insert(format!("m:{}", m.id), now);
            }
        }
        let ids: HashSet<&str> = n.books.iter().map(|b| b.id.as_str()).collect();
        for o in old.books.iter().filter(|o| o.is_drive() && !ids.contains(o.id.as_str())) {
            n.tombstones.insert(format!("k:{}", o.id), now);
        }
        // 外した本の記録は、長く使わなかった端末から戻らないように、ずっと残す
        n.tombstones.retain(|k, at| k.starts_with("k:") || now - *at < KEEP_TOMBSTONES);
        true
    }

    /// 同期で合わせた結果をそのまま入れる（時刻の記録はせず、変えた回数にも数えない）。変わったら true
    pub fn apply_sync(&mut self, merged: LibraryState) -> bool {
        let merged = with_positions(merged);
        let changed = merged != self.state;
        self.state = merged;
        changed
    }

    // ---- 本棚 ----

    /// 本棚を加えて、その本棚に移る。加えた本棚の id を返す
    pub fn add_shelf(&mut self, name: &str) -> String {
        let new = uuid::Uuid::new_v4();
        let id = new.to_string();
        self.update(None, |s| {
            // 奥の壁の木目は、まだ使っていないものから選ぶ（全部使っていれば全体から）
            let used: Vec<i32> = s.shelves.iter().map(Shelf::wood_index).chain([wood_of(UNSORTED)]).collect();
            let mut free: Vec<i32> = (0..WOOD_COUNT).filter(|i| !used.contains(i)).collect();
            if free.is_empty() {
                free = (0..WOOD_COUNT).collect();
            }
            let wood = free[new.as_bytes()[0] as usize % free.len()];
            s.shelves.push(Shelf { id: id.clone(), name: name.into(), rows: vec![], wood });
            s.current_shelf_id = id.clone();
        });
        id
    }

    pub fn rename_shelf(&mut self, id: &str, name: &str) -> bool {
        self.update(None, |s| {
            if let Some(shelf) = s.shelves.iter_mut().find(|x| x.id == id) {
                shelf.name = name.into();
            }
        })
    }

    /// 本棚を消す。中の本は「未分類」へ移す
    pub fn delete_shelf(&mut self, id: &str) -> bool {
        self.update(None, |s| {
            let Some(i) = s.shelves.iter().position(|x| x.id == id) else { return };
            let rows = s.shelves.remove(i).rows;
            for b in s.books.iter_mut().filter(|b| rows.iter().any(|r| r.id == b.row_id)) {
                b.row_id = UNSORTED.into();
            }
            if s.current_shelf_id == id {
                s.current_shelf_id = UNSORTED.into();
            }
        })
    }

    pub fn set_current_shelf(&mut self, id: &str) -> bool {
        self.update(None, |s| s.current_shelf_id = id.into())
    }

    /// 本棚の並びを1つ上（-1）か下（+1）へ動かす
    pub fn move_shelf(&mut self, id: &str, delta: isize) -> bool {
        self.update(None, |s| shift(&mut s.shelves, |x| x.id == id, delta))
    }

    // ---- 段 ----

    /// 段を本棚のいちばん下に加え、段の id を返す
    pub fn add_row(&mut self, shelf_id: &str, name: &str) -> String {
        let id = uuid::Uuid::new_v4().to_string();
        self.update(None, |s| {
            if let Some(shelf) = s.shelves.iter_mut().find(|x| x.id == shelf_id) {
                shelf.rows.push(ShelfRow { id: id.clone(), name: name.into() });
            }
        });
        id
    }

    pub fn rename_row(&mut self, id: &str, name: &str) -> bool {
        self.update(None, |s| {
            if let Some(row) = s.shelves.iter_mut().flat_map(|x| &mut x.rows).find(|r| r.id == id) {
                row.name = name.into();
            }
        })
    }

    /// 段を消す。中の本は「未分類」へ移す
    pub fn delete_row(&mut self, id: &str) -> bool {
        self.update(None, |s| {
            s.shelves.iter_mut().for_each(|x| x.rows.retain(|r| r.id != id));
            s.books.iter_mut().filter(|b| b.row_id == id).for_each(|b| b.row_id = UNSORTED.into());
        })
    }

    /// 段の並びを、本棚の中で1つ上（-1）か下（+1）へ動かす
    pub fn move_row(&mut self, id: &str, delta: isize) -> bool {
        self.update(None, |s| s.shelves.iter_mut().for_each(|x| shift(&mut x.rows, |r| r.id == id, delta)))
    }

    // ---- 本 ----

    /// 段に並んでいる本（左から）
    pub fn row_books(&self, row_id: &str) -> Vec<&Book> {
        sorted_row(&self.state.books, row_id)
    }

    /// 本を加える。段の左端に、この順で左から並ぶ
    pub fn add_books(&mut self, books: Vec<Book>) -> bool {
        self.update(None, |s| s.books.extend(books))
    }

    /// 本を段の中の好きな所に置く。before の本の左に置き、None なら右端に置く
    pub fn place_book(&mut self, id: &str, row_id: &str, before: Option<&str>) -> bool {
        self.update(Some(id), |s| {
            if s.books.iter().all(|b| b.id != id) {
                return;
            }
            let row: Vec<(String, f64)> = sorted_row(&s.books, row_id)
                .into_iter()
                .filter(|b| b.id != id)
                .map(|b| (b.id.clone(), b.pos.unwrap_or_default()))
                .collect();
            let i = before.and_then(|x| row.iter().position(|(b, _)| b == x)).unwrap_or(row.len());
            let prev = i.checked_sub(1).map(|k| row[k].1);
            let next = row.get(i).map(|r| r.1);
            let mut pos = match (prev, next) {
                (None, None) => 0.0,
                (None, Some(n)) => n - 1.0,
                (Some(p), None) => p + 1.0,
                (Some(p), Some(n)) => (p + n) / 2.0,
            };
            // 間が詰まりすぎたら、その段の並びを 0, 1, 2… に付け直す
            if let (Some(p), Some(n)) = (prev, next)
                && n - p < 1e-6
            {
                pos = i as f64;
                for b in &mut s.books {
                    if let Some(k) = row.iter().position(|(x, _)| *x == b.id) {
                        b.pos = Some(if k < i { k } else { k + 1 } as f64);
                    }
                }
            }
            for b in s.books.iter_mut().filter(|b| b.id == id) {
                b.row_id = row_id.into();
                b.pos = Some(pos);
            }
        })
    }

    pub fn update_book(&mut self, id: &str, change: impl FnOnce(&mut Book)) -> bool {
        self.update(None, |s| {
            if let Some(b) = s.books.iter_mut().find(|b| b.id == id) {
                change(b);
            }
        })
    }

    /// 全部の本の「この本だけの設定」を消す
    pub fn clear_looks(&mut self) -> bool {
        self.update(None, |s| s.books.iter_mut().for_each(|b| b.look = Default::default()))
    }

    /// 本を未読に戻す。しおり・マークは残す。
    /// last_read_at を今にするのは、ほかの端末の読書位置より新しいと分かるようにするため
    pub fn mark_unread(&mut self, ids: &[String]) -> bool {
        let now = (self.clock)();
        self.update(None, |s| {
            for b in s.books.iter_mut().filter(|b| ids.contains(&b.id)) {
                b.location = None;
                b.progress = 0.0;
                b.last_read_at = now;
            }
        })
    }

    /// 本をまとめて同じ段へ移す
    pub fn move_books(&mut self, ids: &[String], row_id: &str) -> bool {
        self.update(None, |s| s.books.iter_mut().filter(|b| ids.contains(&b.id)).for_each(|b| b.row_id = row_id.into()))
    }

    /// 本をまとめて本棚から外す（ドライブのファイルはそのまま）
    pub fn delete_books(&mut self, ids: &[String]) -> bool {
        self.update(None, |s| s.books.retain(|b| !ids.contains(&b.id)))
    }
}

fn sorted_row<'a>(books: &'a [Book], row_id: &str) -> Vec<&'a Book> {
    let mut row: Vec<&Book> = books.iter().filter(|b| b.row_id == row_id).collect();
    row.sort_by(|a, b| {
        let pos = |x: &Book| x.pos.unwrap_or(f64::INFINITY);
        pos(a).total_cmp(&pos(b)).then_with(|| compare_titles(&a.title, &b.title))
    });
    row
}

fn shift<T>(list: &mut [T], found: impl Fn(&T) -> bool, delta: isize) {
    if let Some(i) = list.iter().position(found)
        && let Some(j) = i.checked_add_signed(delta)
        && j < list.len()
    {
        list.swap(i, j);
    }
}

fn left_end(books: &[Book], row_id: &str, except: &[usize]) -> Option<f64> {
    let row = books.iter().enumerate().filter(|(i, b)| b.row_id == row_id && !except.contains(i));
    row.filter_map(|(_, b)| b.pos).min_by(f64::total_cmp)
}

/// 段ごとに分ける
fn by_row(books: &[Book], picked: impl Fn(&Book) -> bool) -> Vec<(String, Vec<usize>)> {
    let mut groups: Vec<(String, Vec<usize>)> = vec![];
    for (i, b) in books.iter().enumerate().filter(|(_, b)| picked(b)) {
        match groups.iter_mut().find(|g| g.0 == b.row_id) {
            Some(g) => g.1.push(i),
            None => groups.push((b.row_id.clone(), vec![i])),
        }
    }
    groups
}

/// 加えた本と、並びを決めずにほかの段へ移した本を、その段の左端に置く。
/// 一度に何冊か入れたときは、加えた本は一覧の順、移した本は前の並びの順に、左から並べる
fn place_at_left(books: &mut [Book], old: &HashMap<&str, &Book>, placed: Option<&str>) {
    let needs = |b: &Book| {
        b.pos.is_none()
            || placed != Some(b.id.as_str()) && old.get(b.id.as_str()).is_some_and(|o| o.row_id != b.row_id && o.pos == b.pos)
    };
    for (row_id, mut group) in by_row(books, needs) {
        let count = group.len() as f64;
        let left = left_end(books, &row_id, &group).unwrap_or(count);
        let old_pos = |i: usize| old.get(books[i].id.as_str()).and_then(|o| o.pos).unwrap_or(f64::NEG_INFINITY);
        group.sort_by(|a, b| old_pos(*a).total_cmp(&old_pos(*b)));
        for (k, i) in group.into_iter().enumerate() {
            books[i].pos = Some(left - (count - k as f64));
        }
    }
}

/// 並びの決まっていない本（同期で「未分類」に入った本など）に並びを付ける。
/// 並びのある本がない段では題名の順に、ある段では左端に題名の順で置く
fn with_positions(mut s: LibraryState) -> LibraryState {
    for (row_id, mut group) in by_row(&s.books, |b| b.pos.is_none()) {
        let first = left_end(&s.books, &row_id, &group).map_or(0.0, |left| left - group.len() as f64);
        group.sort_by(|a, b| compare_titles(&s.books[*a].title, &s.books[*b].title));
        for (k, i) in group.into_iter().enumerate() {
            s.books[i].pos = Some(first + k as f64);
        }
    }
    s
}

/// 題名を日本語の並び順で比べる。読みが同じなら、スマホ版と同じくひらがなをカタカナより前にする
fn compare_titles(a: &str, b: &str) -> Ordering {
    use windows_sys::Win32::Globalization::{CSTR_EQUAL, CompareStringEx, NORM_IGNOREKANATYPE};
    let wide = |s: &str| s.encode_utf16().collect::<Vec<u16>>();
    let (x, y, locale) = (wide(a), wide(b), wide("ja-JP\0"));
    // 安全：どれも生きている配列で、長さも渡している
    let r = unsafe {
        CompareStringEx(locale.as_ptr(), NORM_IGNOREKANATYPE, x.as_ptr(), x.len() as i32, y.as_ptr(), y.len() as i32, std::ptr::null(), std::ptr::null(), 0)
    };
    // 0 は比べられなかったとき
    if r == 0 { a.cmp(b) } else { r.cmp(&CSTR_EQUAL).then_with(|| a.cmp(b)) }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn book(id: &str, title: &str) -> Book {
        serde_json::from_value(serde_json::json!({ "id": id, "title": title, "source": "drive" })).unwrap()
    }

    fn library() -> (Library, String) {
        let mut l = Library::new(LibraryState::default(), || 1000);
        let shelf = l.add_shelf("棚");
        let row = l.add_row(&shelf, "段");
        (l, row)
    }

    fn ids(l: &Library, row: &str) -> String {
        l.row_books(row).iter().map(|b| b.id.as_str()).collect()
    }

    #[test]
    fn 加えた本と移した本は左端に入る() {
        let (mut l, row) = library();
        l.add_books(vec![book("a", ""), book("b", "")]);
        l.add_books(vec![book("c", ""), book("d", "")]);
        assert_eq!(ids(&l, UNSORTED), "cdab");
        l.move_books(&["a".into()], &row);
        // 選んだ順ではなく、前の並びの順
        l.move_books(&["b".into(), "c".into()], &row);
        assert_eq!(ids(&l, &row), "cba");
        l.delete_row(&row);
        assert_eq!(ids(&l, UNSORTED), "cbad");
    }

    #[test]
    fn 同じすき間に何度置いても並びが崩れない() {
        let (mut l, _) = library();
        l.add_books(vec![book("a", ""), book("b", ""), book("c", ""), book("d", "")]);
        for i in 0..100 {
            let id = if i % 2 == 0 { "c" } else { "d" };
            l.place_book(id, UNSORTED, Some(if i % 2 == 0 { "d" } else { "c" }));
            l.place_book("b", UNSORTED, Some(id));
            assert_eq!(ids(&l, UNSORTED), if i % 2 == 0 { "abcd" } else { "abdc" });
        }
        assert!(!l.place_book("ない本", UNSORTED, None));
    }

    #[test]
    fn 変わらなければ時刻を進めない() {
        let (mut l, _) = library();
        l.add_books(vec![book("a", "")]);
        let at = l.state().layout_updated_at;
        assert!(!l.move_shelf(&l.state().shelves[0].id.clone(), 1));
        assert!(!l.rename_shelf("ない棚", "名前"));
        assert_eq!(l.state().layout_updated_at, at);
        // 時計が進んでいなくても、見たものより後にする
        l.place_book("a", UNSORTED, None);
        l.rename_shelf(&l.state().shelves[0].id.clone(), "別の名前");
        assert!(l.state().layout_updated_at > at);
    }

    #[test]
    fn 並びのない本は題名の順に置く() {
        let mut s = LibraryState::default();
        s.books = vec![book("1", "漢字"), book("2", "かな"), book("3", "abc"), book("4", "カナ")];
        assert_eq!(ids(&Library::new(s, || 0), UNSORTED), "3241");
    }

    #[test]
    fn 木目の番号はスマホ版と同じ() {
        // 期待する値は、Java の hashCode() で計算したもの
        assert_eq!(wood_of(UNSORTED), 6);
        assert_eq!(wood_of("棚-1b2c"), 9);
    }
}
