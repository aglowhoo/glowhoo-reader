import { invoke } from '@tauri-apps/api/core'

export type Row = { id: string; name: string }
export type Shelf = { id: string; name: string; rows: Row[]; wood: number }
/** この本だけの見た目の設定。ない項目は共通の設定を使う */
export type BookLook = { fontScale?: number; lineSpacing?: number; marginV?: number; marginH?: number; fontId?: string; theme?: string }
export type FontFile = { name: string; stamp: number }
export type Book = {
  id: string
  title: string
  author: string
  publisher: string
  language: string
  fileName: string
  fileSize: number
  rowId: string
  isDrive: boolean
  driveId: string
  downloaded: boolean
  vertical: boolean
  direction: 'auto' | 'vertical' | 'horizontal'
  look: BookLook
  hasMarks: boolean
  unread: boolean
  progress: number
  lastReadAt: number
  cover: number | null
}
/** books は段の中の並びの順。shelves の最後はいつも「未分類」 */
export type View = { shelves: Shelf[]; books: Book[]; currentShelfId: string; warning: string | null }

export type Edit =
  | { op: 'selectShelf' | 'deleteShelf' | 'deleteRow'; id: string }
  | { op: 'addShelf'; name: string }
  | { op: 'addRow'; shelfId: string; name: string }
  | { op: 'renameShelf' | 'renameRow'; id: string; name: string }
  | { op: 'moveShelf' | 'moveRow'; id: string; delta: 1 | -1 }
  | { op: 'placeBook'; id: string; rowId: string; before: string | null }
  | { op: 'moveBooks'; ids: string[]; rowId: string }
  | { op: 'markUnread' | 'deleteBooks' | 'removeDownloads'; ids: string[] }
  | { op: 'setLook'; id: string; look: BookLook }
  | { op: 'clearLooks' }
  | { op: 'setDirection'; id: string; direction: Book['direction'] }

/** 本の中の位置：章と、その章の本文の何文字目か */
export type Location = { spine: number; offset: number }
/** snippet は、挟んだページの始めの文 */
export type Bookmark = { id: string; location: Location; snippet: string; createdAt: number }
/** ハイライト・下線とメモ。end は、最後の文字の次 */
export type Mark = {
  id: string
  start: Location
  end: Location
  style: 'marker' | 'underline'
  color: string
  text: string
  note: string
  createdAt: number
  updatedAt: number
}
/** 読んでいる位置と書き込み。同期で変わることがある */
export type Reading = { location: Location | null; lastReadAt: number; bookmarks: Bookmark[]; marks: Mark[] }
/** 読書画面を始めるのに要るもの。パスは EPUB（ZIP）の中のパス */
export type Opened = Reading & {
  token: string
  title: string
  language: string
  vertical: boolean
  spine: string[]
  nav: string | null
  ncx: string | null
  imageSizes: Record<string, [number, number]>
}

/** ドライブの隠しフォルダにある、本かフォルダ */
export type DriveFile = { id: string; name: string; isFolder: boolean; size: number; modifiedTime: string; parent: string; md5: string }
/** ドライブへ送っている（待っている）本。sent は送ったバイト数、error はうまくいかなかったわけ */
export type Upload = { id: string; name: string; parent: string; size: number; sent?: number; error?: string }
/** 書き出す本。path は、いちばん上からのフォルダの名前 */
export type ExportItem = { id: string; name: string; path: string[]; size: number; md5: string }
/** ドライブとのやり取りがうまくいかなかったわけ。expired なら、つなぎ直す必要がある */
export type Failure = { expired: boolean; text: string }
export type SyncStatus = { running: boolean; lastSyncAt: number; failure: Failure | null }

export const UNSORTED = 'unsorted'
/** 表紙と読書画面のアドレス（src-tauri/src/reader.rs） */
export const READER_ORIGIN = 'http://gh.localhost'

export const api = {
  view: () => invoke<View>('view'),
  edit: (edit: Edit) => invoke<{ view: View; added: string | null }>('edit', { edit }),
  pickEpubs: () => invoke<string[]>('pick_epubs'),
  importBooks: (paths: string[], rowId: string) =>
    invoke<{ view: View; ok: number; failed: number; reason: string | null }>('import_books', { paths, rowId }),
  reloadCover: (id: string) => invoke<View | null>('reload_cover', { id }),
  openBook: (id: string) => invoke<Opened>('open_book', { id }),
  reading: (id: string) => invoke<Reading>('reading', { id }),
  /** 覚えた時刻を返す */
  savePosition: (id: string, location: Location, progress: number) => invoke<number>('save_position', { id, location, progress }),
  addBookmark: (id: string, location: Location, snippet: string) => invoke<Bookmark[]>('add_bookmark', { id, location, snippet }),
  removeBookmarks: (id: string, bookmarks: string[]) => invoke<Bookmark[]>('remove_bookmarks', { id, bookmarks }),
  /** id が空なら新しく付ける */
  saveMark: (id: string, mark: Mark) => invoke<Mark[]>('save_mark', { id, mark }),
  deleteMark: (id: string, mark: string) => invoke<Mark[]>('delete_mark', { id, mark }),
  highlightsText: (id: string) => invoke<string>('highlights_text', { id }),
  /** 保存する場所を選ぶ窓を出す。やめたら false */
  saveHighlights: (id: string) => invoke<boolean>('save_highlights', { id }),
  openLink: (url: string) => invoke<void>('open_link', { url }),
  webSearch: (text: string) => invoke<void>('web_search', { text }),
  prefs: () => invoke<{ settings: object | null; fonts: FontFile[]; version: string }>('prefs'),
  saveSettings: (settings: object) => invoke<void>('save_settings', { settings }),
  addFont: () => invoke<{ fonts: FontFile[]; name: string } | null>('add_font'),
  deleteFont: (name: string) => invoke<FontFile[]>('delete_font', { name }),
  closeBook: (id: string) => invoke<void>('close_book', { id }),
  driveStatus: () => invoke<{ email: string; lastSyncAt: number }>('drive_status'),
  /** edited なら、まだ送っていない変更があるときだけ同期する */
  driveSync: (edited: boolean) => invoke<void>('drive_sync', { edited }),
  /** ブラウザーでログインしてもらう。やめたら null */
  driveConnect: () => invoke<{ email: string } | null>('drive_connect'),
  driveCancel: () => invoke<void>('drive_cancel'),
  driveDisconnect: () => invoke<void>('drive_disconnect'),
  driveFiles: () => invoke<{ root: string; files: DriveFile[] }>('drive_files'),
  driveCreateFolder: (name: string, parent: string) => invoke<DriveFile>('drive_create_folder', { name, parent }),
  driveRename: (id: string, name: string) => invoke<DriveFile>('drive_rename', { id, name }),
  driveMove: (id: string, from: string, to: string) => invoke<DriveFile>('drive_move', { id, from, to }),
  /** gone は、いっしょに消えるもの全部の id */
  driveDelete: (id: string, gone: string[]) => invoke<void>('drive_delete', { id, gone }),
  driveAdd: (files: DriveFile[]) => invoke<{ view: View; ids: string[] }>('drive_add', { files }),
  /** 通信がうまくいかず、あとで試し直したほうがよいときは false */
  driveCover: (id: string) => invoke<boolean>('drive_cover', { id }),
  driveDownload: (id: string) => invoke<void>('drive_download', { id }),
  uploads: () => invoke<Upload[]>('uploads'),
  uploadAdd: (paths: string[], parent: string, known: string[]) => invoke<{ added: Upload[]; skipped: string[] }>('upload_add', { paths, parent, known }),
  /** 途中でやめたら null */
  uploadSend: (id: string) => invoke<DriveFile | null>('upload_send', { id }),
  uploadCancel: (id: string) => invoke<void>('upload_cancel', { id }),
  /** 保存先を選ぶ窓を出す。やめたら null */
  pickFolder: () => invoke<string | null>('pick_folder'),
  exportBooks: (books: ExportItem[], to: string) => invoke<{ ok: boolean; message: string }>('export_books', { books, to }),
  exportCancel: () => invoke<void>('export_cancel'),
}

export function sizeText(bytes: number) {
  if (bytes < 1024 ** 2) return `${Math.max(1, Math.floor(bytes / 1024))}KB`
  return bytes < 1024 ** 3 ? `${(bytes / 1024 ** 2).toFixed(2)}MB` : `${(bytes / 1024 ** 3).toFixed(2)}GB`
}

export const coverUrl = (b: Book) => `${READER_ORIGIN}/cover/${b.id}?v=${b.cover}`
