//! Glowhoo Reader のパソコン版。しくみは Rust、画面は `../src/`（Svelte）。

mod commands;
mod drive;
mod drive_export;
pub mod epub;
mod export;
mod fonts;
mod google;
mod image_size;
pub mod import;
pub mod library;
pub mod merge;
pub mod model;
mod reader;
pub mod store;
mod sync;
pub mod sync_file;
mod upload;
#[cfg(test)]
mod sync_scenarios;

use tauri::Manager;

pub fn run() {
    let mut builder = tauri::Builder::default();
    // 2つ開くと本棚の情報を上書きし合うので、もう開いていれば、その窓を前に出す。
    // 別の保存場所で確かめるときは、普段のアプリを開いたままでも動かせるようにする
    if commands::test_dir().is_none() {
        builder = builder.plugin(tauri_plugin_single_instance::init(|app, _, _| {
            if let Some(window) = app.get_webview_window("main") {
                // 閉じたあとの同期がまだ終わっていなければ、隠した窓をもう一度出す
                let _ = window.show();
                let _ = window.unminimize();
                let _ = window.set_focus();
            }
        }));
    }
    builder
        .plugin(tauri_plugin_dialog::init())
        .setup(|app| {
            app.manage(commands::App::start(commands::data_dir(app)?));
            sync::watch(app.handle().clone());
            Ok(())
        })
        .register_asynchronous_uri_scheme_protocol("gh", |context, request, responder| {
            // 表紙がたくさん並んでも窓が固まらないように、別のところで読む
            let app = context.app_handle().clone();
            std::thread::spawn(move || {
                let state = app.state::<commands::App>();
                responder.respond(reader::serve(&state.root, &state.reader, &request));
            });
        })
        .invoke_handler(tauri::generate_handler![
            commands::view,
            commands::edit,
            commands::pick_epubs,
            commands::import_books,
            commands::reload_cover,
            commands::open_book,
            commands::reading,
            commands::save_position,
            commands::add_bookmark,
            commands::remove_bookmarks,
            commands::save_mark,
            commands::delete_mark,
            commands::highlights_text,
            commands::save_highlights,
            commands::open_link,
            commands::web_search,
            commands::close_book,
            commands::prefs,
            commands::save_settings,
            commands::add_font,
            commands::delete_font,
            drive::drive_status,
            drive::drive_connect,
            drive::drive_cancel,
            drive::drive_disconnect,
            drive::drive_files,
            drive::drive_create_folder,
            drive::drive_rename,
            drive::drive_move,
            drive::drive_delete,
            drive::drive_add,
            drive::drive_cover,
            drive::drive_download,
            sync::drive_sync,
            upload::uploads,
            upload::upload_add,
            upload::upload_send,
            upload::upload_cancel,
            drive_export::pick_folder,
            drive_export::export_cancel,
            drive_export::export_books
        ])
        .run(tauri::generate_context!())
        .expect("error while running Glowhoo Reader");
}
