//! 端末2〜3台が1つの同期ファイルを読み書きしたときに、本棚がどう合うか。
//! 筋書きは `shared-tests/sync/scenarios.json` にあり、スマホ版（SyncScenarioTest）も同じ筋書きを通る。
//! 同期ファイルは、本物と同じく文字にして書き、読み戻して合わせる。

use std::collections::{BTreeMap, HashMap, HashSet};
use std::fmt::Debug;
use std::sync::Arc;
use std::sync::atomic::{AtomicI64, Ordering};

use serde_json::Value;

use crate::library::Library;
use crate::merge::merge;
use crate::model::{Book, Bookmark, LibraryState, Location, UNSORTED};
use crate::sync_file;

const SCENARIOS: &str = include_str!("../../../shared-tests/sync/scenarios.json");

/// 見るたびに進む時計（どの変更も時刻が違うように）
#[derive(Clone)]
struct Clock(Arc<AtomicI64>);

impl Clock {
    fn tick(&self) -> i64 {
        self.0.fetch_add(2, Ordering::Relaxed)
    }
}

struct Device {
    library: Library,
    synced: bool,
}

struct World {
    clock: Clock,
    /// ドライブの同期ファイル
    file: Option<String>,
    hidden: HashSet<String>,
    devices: HashMap<String, Device>,
    /// row で覚えた段の id
    rows: HashMap<String, String>,
}

type Check = Result<(), String>;

fn text(v: &Value) -> &str {
    v.as_str().unwrap_or_else(|| panic!("文字のはずの所が {v}"))
}

fn texts(v: &Value) -> Vec<String> {
    v.as_array().unwrap_or_else(|| panic!("並びのはずの所が {v}")).iter().map(|x| text(x).to_string()).collect()
}

fn location(v: &Value) -> Location {
    let n = |i: usize| v[i].as_i64().unwrap() as i32;
    Location { spine: n(0), offset: n(1) }
}

fn equal<T: PartialEq + Debug>(expected: T, actual: T) -> Check {
    if expected == actual { Ok(()) } else { Err(format!("期待 {expected:?}、実際 {actual:?}")) }
}

impl World {
    fn new() -> Self {
        let clock = Clock(Arc::new(AtomicI64::new(1_800_000_000_000)));
        Self { clock, file: None, hidden: HashSet::new(), devices: HashMap::new(), rows: HashMap::new() }
    }

    fn dev(&mut self, name: &Value) -> &mut Device {
        let clock = self.clock.clone();
        self.devices.entry(text(name).into()).or_insert_with(|| Device {
            library: Library::new(LibraryState::default(), move || clock.tick()),
            synced: false,
        })
    }

    fn row(&self, name: &Value) -> String {
        match text(name) {
            "UNSORTED" => UNSORTED.into(),
            v => self.rows[v].clone(),
        }
    }

    fn row_ids(&mut self, dev: &Value, row: &Value) -> Vec<String> {
        let row = self.row(row);
        self.dev(dev).library.row_books(&row).iter().map(|b| b.id.clone()).collect()
    }

    fn book(&mut self, dev: &Value, id: &Value) -> Book {
        let id = text(id);
        self.dev(dev).library.state().books.iter().find(|b| b.id == id).unwrap_or_else(|| panic!("{id} がない")).clone()
    }

    fn sync(&mut self, name: &Value) {
        let now = self.clock.tick();
        let (file, hidden) = (self.file.clone(), self.hidden.clone());
        let d = self.dev(name);
        if let Some(file) = file {
            let merged = merge(d.library.state(), &sync_file::parse(&file).unwrap(), !d.synced, &hidden, now);
            d.library.apply_sync(merged);
        }
        d.synced = true;
        self.file = Some(sync_file::to_json(d.library.state()).unwrap());
    }

    fn act(&mut self, step: &Value) {
        if step[0] == "*" {
            assert_eq!(step[1], "hidden", "知らない操作です");
            self.hidden = texts(&step[2]).into_iter().collect();
            return;
        }
        let now = self.clock.tick();
        let shelf_id = |d: &Device, name: &Value| d.library.state().shelves.iter().find(|s| s.name == text(name)).unwrap().id.clone();
        match text(&step[1]) {
            "shelf" => {
                self.dev(&step[0]).library.add_shelf(text(&step[2]));
            }
            "row" => {
                let d = self.dev(&step[0]);
                let shelf = shelf_id(d, &step[2]);
                let id = d.library.add_row(&shelf, text(&step[3]));
                self.rows.insert(text(&step[4]).into(), id);
            }
            "add" => {
                let source = step[3].as_str().unwrap_or("drive");
                let books = texts(&step[2]).iter().map(|id| new_book(id, source, now)).collect();
                self.dev(&step[0]).library.add_books(books);
            }
            "move" => {
                let row = self.row(&step[3]);
                self.dev(&step[0]).library.move_books(&texts(&step[2]), &row);
            }
            "place" => {
                let row = self.row(&step[3]);
                self.dev(&step[0]).library.place_book(text(&step[2]), &row, step[4].as_str());
            }
            "delete" => {
                self.dev(&step[0]).library.delete_books(&texts(&step[2]));
            }
            "deleteRow" => {
                let row = self.row(&step[2]);
                self.dev(&step[0]).library.delete_row(&row);
            }
            "renameShelf" => {
                let d = self.dev(&step[0]);
                let shelf = shelf_id(d, &step[2]);
                d.library.rename_shelf(&shelf, text(&step[3]));
            }
            "update" => {
                self.dev(&step[0]).library.update_book(text(&step[2]), |b| {
                    for (key, v) in step[3].as_object().unwrap() {
                        match key.as_str() {
                            "location" => b.location = Some(location(v)),
                            "lastReadAt" => b.last_read_at = v.as_i64().unwrap(),
                            "driveId" => b.drive_id = text(v).into(),
                            "removeBookmarks" => b.bookmarks.retain(|m| !texts(v).contains(&m.id)),
                            "addBookmarks" => b.bookmarks.extend(texts(v).into_iter().map(|id| Bookmark {
                                id,
                                location: Location { spine: 0, offset: 0 },
                                snippet: String::new(),
                                created_at: now,
                            })),
                            _ => panic!("知らない項目です：{key}"),
                        }
                    }
                });
            }
            "sync" => self.sync(&step[0]),
            other => panic!("知らない操作です：{other}"),
        }
    }

    fn check(&mut self, step: &Value) -> Check {
        let set = |v: Vec<String>| v.into_iter().collect::<HashSet<_>>();
        match text(&step[1]) {
            "same" => {
                let (a, b) = (self.dev(&step[2]).library.state().clone(), self.dev(&step[3]).library.state().clone());
                equal(&a.shelves, &b.shelves)?;
                let places = |s: &LibraryState| {
                    s.books.iter().filter(|b| b.is_drive()).map(|b| (b.id.clone(), (b.row_id.clone(), b.pos))).collect::<BTreeMap<_, _>>()
                };
                equal(places(&a), places(&b))
            }
            "row" => equal(texts(&step[4]), self.row_ids(&step[2], &step[3])),
            "rowSet" => equal(set(texts(&step[4])), set(self.row_ids(&step[2], &step[3]))),
            "sameRow" => {
                let a = self.row_ids(&step[2], &step[4]);
                equal(a, self.row_ids(&step[3], &step[4]))
            }
            "shelves" => {
                let names = self.dev(&step[2]).library.state().shelves.iter().map(|s| s.name.clone()).collect();
                equal(texts(&step[3]), names)
            }
            "books" => {
                let ids = self.dev(&step[2]).library.state().books.iter().map(|b| b.id.clone()).collect();
                equal(set(texts(&step[3])), ids)
            }
            "absent" => equal(false, self.dev(&step[2]).library.state().books.iter().any(|b| b.id == text(&step[3]))),
            "bookRow" => {
                let row = self.row(&step[4]);
                equal(row, self.book(&step[2], &step[3]).row_id)
            }
            "location" => equal(Some(location(&step[4])), self.book(&step[2], &step[3]).location),
            "bookmarks" => {
                let ids = self.book(&step[2], &step[3]).bookmarks.into_iter().map(|m| m.id).collect();
                equal(set(texts(&step[4])), ids)
            }
            "driveId" => equal(text(&step[4]), &self.book(&step[2], &step[3]).drive_id),
            "noneDownloaded" => equal(false, self.dev(&step[2]).library.state().books.iter().any(|b| b.downloaded)),
            "sameLayoutTime" => {
                let a = self.dev(&step[2]).library.state().layout_updated_at;
                equal(a, self.dev(&step[3]).library.state().layout_updated_at)
            }
            "stable" => {
                let before = self.dev(&step[2]).library.state().clone();
                self.sync(&step[2]);
                equal(&before, self.dev(&step[2]).library.state())
            }
            other => panic!("知らない確かめ方です：{other}"),
        }
    }
}

fn new_book(id: &str, source: &str, now: i64) -> Book {
    let drive_id = if source == "drive" { format!("f-{id}") } else { String::new() };
    serde_json::from_value(serde_json::json!({
        "id": id, "title": id, "fileName": format!("{id}.epub"), "fileSize": 1,
        "source": source, "addedAt": now, "driveId": drive_id,
    }))
    .unwrap()
}

#[test]
fn 共通の筋書きをすべて通る() {
    let root: Value = serde_json::from_str(SCENARIOS).unwrap();
    let scenarios = root["scenarios"].as_array().unwrap();
    assert!(scenarios.len() >= 14, "筋書きが {} 件しかない", scenarios.len());
    let mut failed = vec![];
    for s in scenarios {
        let before = s["prelude"].as_str().map(|p| root["preludes"][p].as_array().unwrap().as_slice()).unwrap_or_default();
        let mut world = World::new();
        let mut checks = 0;
        for step in before.iter().chain(s["steps"].as_array().unwrap()) {
            if step[0] != "expect" {
                world.act(step);
                continue;
            }
            checks += 1;
            if let Err(e) = world.check(step) {
                failed.push(format!("「{}」の {step}：{e}", text(&s["name"])));
                break;
            }
        }
        assert!(checks > 0, "「{}」は何も確かめていない", text(&s["name"]));
        println!("{}（確かめた数 {checks}）", text(&s["name"]));
    }
    assert!(failed.is_empty(), "\n{}", failed.join("\n"));
}
