import { listen } from '@tauri-apps/api/event'
import { api, sizeText, type Book, type DriveFile, type Failure, type SyncStatus, type Upload } from './api'
import { compareNames } from './naturalOrder'
import { reader } from './reader.svelte'
import { shelf } from './shelf.svelte'

/** 道すじのいちばん上の名前 */
export const ROOT_NAME = 'Glowhoo Reader'
/** 同時に受け取る本の数。1冊ずつだと、本ごとの送り始めまでの待ちが積み重なって遅い */
const PARALLEL_DOWNLOADS = 3
/** 窓を行き来するたびに同期しないように、前の同期からあける時間 */
const SYNC_GAP_MS = 60_000

export const shownName = (f: { name: string; isFolder?: boolean }) => (f.isFolder ? f.name : f.name.replace(/\.[^.]*$/, ''))
/** フォルダを先に、名前はパソコンと同じ並べ方で */
export const boxOrder = (a: DriveFile, b: DriveFile) => Number(b.isFolder) - Number(a.isFolder) || compareNames(shownName(a), shownName(b)) || compareNames(a.name, b.name)

/** 隠しフォルダの中身。files は、階層をまたいだ全部の本とフォルダ */
export class Tree {
  #byId: Map<string, DriveFile>
  #byParent: Map<string, DriveFile[]>

  constructor(
    readonly root: string,
    readonly files: DriveFile[],
  ) {
    this.#byId = new Map(files.map((f) => [f.id, f]))
    this.#byParent = Map.groupBy(files, (f) => f.parent)
  }

  file = (id: string) => this.#byId.get(id)
  children = (folder: string) => this.#byParent.get(folder) ?? []

  /** いちばん上から folder までのフォルダ（いちばん上は含まない） */
  path(folder: string): DriveFile[] {
    const out: DriveFile[] = []
    for (let f = this.file(folder); f && !out.includes(f); f = this.file(f.parent)) out.unshift(f)
    return out
  }

  /** f と、フォルダならその中のもの全部 */
  under = (f: DriveFile): DriveFile[] => [f, ...this.children(f.id).flatMap(this.under)]

  /** files（フォルダは中身ごと）に入っている本 */
  booksIn = (files: DriveFile[]) => [...new Set(files.flatMap(this.under))].filter((f) => !f.isFolder)
}

/** まとめて進めている作業の「何件済んだ／全部で何件」。すべて済むと、次からは数え直す */
class Batch {
  #seen = new Set<string>()
  now = $state.raw<{ done: number; total: number } | null>(null)

  update(active: string[]) {
    if (!active.length) this.#seen.clear()
    active.forEach((id) => this.#seen.add(id))
    this.now = active.length ? { done: this.#seen.size - active.length, total: this.#seen.size } : null
  }
}

/** 開いているドライブの画面。Esc・Ctrl+F・窓への EPUB のドラッグを、App から渡す */
export type Page = {
  back: () => void
  find?: () => void
  /** 窓に落とした EPUB を送る先の名前。今は受け取れなければ null */
  dropTo?: () => string | null
  drop?: (paths: string[]) => void
}

export type ExportState = { running: boolean; done: number; total: number; bytes: number; totalBytes: number; message: string; ok: boolean }

/** Google ドライブとのつながりと、ドライブの隠しフォルダの本 */
class Drive {
  /** つないでいるアカウント。空なら、つないでいない */
  email = $state('')
  /** ブラウザーでのログインを待っているか */
  waiting = $state(false)
  /** 許可が切れていて、つなぎ直す必要があるか */
  expired = $state(false)

  /** ほかの端末と同期しているか */
  syncing = $state(false)
  /** 最後に同期できた時刻。0 なら、まだ同期していない */
  lastSyncAt = $state(0)
  /** 前の同期がうまくいかなかったわけ */
  syncError = $state('')
  #syncedAt = 0

  /** 隠しフォルダの中身。まだ読んでいなければ null */
  tree = $state.raw<Tree | null>(null)
  /** 読み込めなかったわけ */
  error = $state('')

  /** ダウンロード中（待ちも含む）の本と、その進み具合（0〜1） */
  downloads = $state<Record<string, number>>({})
  downloading = new Batch()
  #slots = PARALLEL_DOWNLOADS
  #queue: (() => void)[] = []

  /** 送っている・待っている本 */
  uploads = $state<Upload[]>([])
  uploading = new Batch()
  #sending = false

  exporting = $state<ExportState | null>(null)

  page: Page | null = null

  /** この起動のあいだに表紙を取り出したか、取り出している本 */
  #coverTried = new Set<string>()
  #covers = Promise.resolve()

  async load() {
    listen<{ id: string; done: number }>('drive-download', ({ payload: { id, done } }) => {
      const book = shelf.view?.books.find((b) => b.id === id)
      if (id in this.downloads) this.downloads[id] = Math.min(1, done / Math.max(1, book?.fileSize ?? 0))
    })
    listen<{ id: string; done: number }>('drive-upload', ({ payload: { id, done } }) => {
      const u = this.uploads.find((u) => u.id === id)
      if (u) u.sent = done
    })
    listen<{ done: number; bytes: number }>('drive-export', ({ payload }) => {
      if (this.exporting?.running) Object.assign(this.exporting, payload)
    })
    listen<SyncStatus>('drive-sync', ({ payload }) => this.#showSync(payload))
    reader.onclosed = () => this.syncSoon()
    const status = await api.driveStatus()
    this.email = status.email
    this.lastSyncAt = status.lastSyncAt
    if (!this.email) return
    this.syncSoon()
    this.#setUploads(await api.uploads())
    this.sendUploads()
  }

  async connect() {
    if (this.waiting) return
    this.waiting = true
    try {
      const link = await api.driveConnect()
      if (!link) return shelf.say('Google ドライブとはつなぎませんでした')
      this.email = link.email
      this.expired = false
      this.tree = null
      shelf.say('Google ドライブとつなぎました')
      this.syncSoon()
      // まだドライブの本が1冊もなければ、そのまま本を選ぶ画面へ
      if (!shelf.books.some((b) => b.isDrive)) shelf.drivePage = 'books'
    } catch (e) {
      this.fail(e)
    } finally {
      this.waiting = false
    }
  }

  async disconnect() {
    try {
      await api.driveDisconnect()
      this.email = this.syncError = ''
      this.lastSyncAt = 0
      this.expired = false
      this.tree = null
      this.#setUploads([])
      shelf.refresh()
    } catch (e) {
      this.fail(e)
    }
  }

  /** 「Google ドライブ」：ドライブの本の画面を開く。まだつないでいなければ、先に設定へ */
  open() {
    shelf.reset()
    if (this.email) return (shelf.drivePage = 'books')
    shelf.settings = 'main'
    shelf.say('「Google ドライブとつなぐ」から、先にドライブとつないでください', 4000)
  }

  /** 失敗を知らせる。許可が切れていたら覚えておく */
  fail(e: unknown) {
    shelf.say(this.#why(e), 4000)
  }

  #why(e: unknown) {
    const { text, expired } = e as Partial<Failure>
    if (expired) this.expired = true
    return text ?? String(e)
  }

  // ---- 同期 ----

  /** 裏で同期する（アプリを開いたとき、本を閉じたときなど） */
  async syncSoon() {
    if (!this.email || this.syncing) return
    // 返事を待つあいだに開いた本の位置を、先に覚えてしまわないように
    this.syncing = reader.syncing = true
    await api.driveSync(false).catch(() => {})
  }

  /** 「今すぐ同期」と、上のバーのボタン */
  async syncNow() {
    if (!this.email) return this.open()
    if (this.syncing) return shelf.say('ほかの端末と同期しています')
    try {
      await api.driveSync(false)
      shelf.say('同期しました')
    } catch (e) {
      this.fail(e)
    }
  }

  /** 窓に戻ってきたら受け取り、離れたら、まだ送っていない変更を送る */
  focus(on: boolean) {
    if (!this.email || this.syncing) return
    if (on && Date.now() - this.#syncedAt > SYNC_GAP_MS) this.syncSoon()
    else if (!on) api.driveSync(true).catch(() => {})
  }

  /** 窓を閉じる前に、まだ送っていない変更を送る */
  async finish() {
    await reader.flush()
    if (this.email) await api.driveSync(true).catch(() => {})
  }

  async #showSync({ running, lastSyncAt, failure }: SyncStatus) {
    this.syncing = reader.syncing = running
    if (running) return
    this.#syncedAt = Date.now()
    this.lastSyncAt = lastSyncAt
    this.syncError = failure?.text ?? ''
    if (failure?.expired) this.expired = true
    reader.late = true
    await shelf.refresh()
    // ほかの端末から届いた灰色の本の表紙
    this.fetchCovers(shelf.books.filter((b) => b.isDrive && !b.downloaded && b.cover === null).map((b) => b.id))
  }

  // ---- 中身とフォルダ ----

  /** ドライブから読み直す */
  async refresh() {
    this.error = ''
    const { email } = this
    try {
      const { root, files } = await api.driveFiles()
      if (this.email !== email) return
      // 消したフォルダの中身が、少しのあいだ一覧に残って届くことがある。いちばん上からたどれるものだけにする
      const all = new Tree(root, files)
      this.tree = new Tree(root, all.children(root).flatMap(all.under))
    } catch (e) {
      this.error = this.#why(e)
    }
  }

  #put(f: DriveFile) {
    const { tree } = this
    if (tree) this.tree = new Tree(tree.root, [...tree.files.filter((x) => x.id !== f.id), f])
  }

  async createFolder(name: string, parent: string) {
    const f = await api.driveCreateFolder(name, parent)
    this.#put(f)
    return f
  }

  async rename(f: DriveFile, name: string) {
    this.#put(await api.driveRename(f.id, name))
  }

  async move(files: DriveFile[], to: string) {
    for (const f of files) if (f.parent !== to) this.#put(await api.driveMove(f.id, f.parent, to))
  }

  /** 隠しフォルダから完全に消す。フォルダは中身ごと消える。元に戻せない。消した本は本棚からも外れる */
  async delete(files: DriveFile[]) {
    try {
      for (const f of files) {
        const { tree } = this
        if (!tree) return
        const gone = new Set(tree.under(f).map((x) => x.id))
        await api.driveDelete(f.id, [...gone])
        this.tree = new Tree(tree.root, this.tree!.files.filter((x) => !gone.has(x.id)))
        // 消したフォルダへ送ろうとしていた本は、送るのをやめる
        this.uploads.filter((u) => gone.has(u.parent)).forEach((u) => this.cancelUpload(u.id))
      }
    } finally {
      await shelf.refresh()
    }
  }

  // ---- アップロード ----

  #setUploads(uploads: Upload[]) {
    this.uploads = uploads
    this.uploading.update(uploads.filter((u) => !u.error).map((u) => u.id))
  }

  async upload(paths: string[], parent: string) {
    if (!this.tree) return
    try {
      const known = this.tree.children(parent).map((f) => f.md5)
      const { added, skipped } = await api.uploadAdd(paths, parent, known)
      if (skipped.length === 1) shelf.say(skipped[0], 4000)
      else if (skipped.length) shelf.say(`${skipped.length}冊は、もうあるか、EPUB として読めないため送りませんでした`, 4000)
      this.#setUploads([...this.uploads, ...added])
      this.sendUploads()
    } catch (e) {
      this.fail(e)
    }
  }

  /** 送り終えた本。画面が、続けて本棚に加えられるようにチェックを付ける */
  onsent: ((f: DriveFile) => void) | null = null

  /** 待っている本を1冊ずつ送る。again なら、うまくいかなかった本ももう一度送る */
  async sendUploads(again = false) {
    if (again) this.#setUploads(this.uploads.map((u) => ({ ...u, error: '' })))
    if (this.#sending) return
    this.#sending = true
    for (let u; (u = this.uploads.find((u) => !u.error)); ) {
      const { id } = u
      try {
        const f = await api.uploadSend(id)
        if (f) {
          this.#put(f)
          this.onsent?.(f)
        }
        this.#setUploads(this.uploads.filter((u) => u.id !== id))
      } catch (e) {
        const error = this.#why(e)
        this.#setUploads(this.uploads.map((u) => (u.id === id ? { ...u, error } : u)))
      }
    }
    this.#sending = false
  }

  cancelUpload(id: string) {
    this.#setUploads(this.uploads.filter((u) => u.id !== id))
    api.uploadCancel(id)
  }

  // ---- 本棚へ ----

  /** 選んだドライブの本を「未分類」に加え、すぐにダウンロードを始める。加えた冊数を返す */
  async add(files: DriveFile[]) {
    const { view, ids } = await api.driveAdd([...files].sort(boxOrder))
    shelf.view = view
    this.download(ids)
    // 表紙を全部取り終えるのは待たない。まだ順番を待っている本の表紙を、そのあいだに取り出す
    this.fetchCovers(ids)
    return ids.length
  }

  /** 灰色の本の表紙と題名を、1冊ずつ裏で取り出す */
  fetchCovers(ids: string[]) {
    this.#covers = this.#covers.then(async () => {
      for (const id of ids) {
        const book = shelf.view?.books.find((b) => b.id === id)
        if (!book?.isDrive || book.downloaded || book.cover !== null || this.#coverTried.has(id)) continue
        this.#coverTried.add(id)
        // 通信の失敗なら、次のときにもう一度試す
        if (!(await api.driveCover(id).catch(() => false))) this.#coverTried.delete(id)
        else await shelf.refresh()
      }
    })
  }

  /** 本を開く。灰色の本は、ダウンロードだけする（何冊かまとめて受け取ることがあるので、済んでも開かない） */
  read(book: Book, fromStart = false) {
    if (!book.isDrive || book.downloaded) reader.open(book.id, fromStart)
    else if (book.id in this.downloads) shelf.say(`「${book.title}」はダウンロードの途中です。済むと開けます`)
    else this.download([book.id])
  }

  /** 灰色の本をダウンロードする（済んでも開かない）。始めた冊数を返す */
  download(ids: string[]) {
    const books = ids.map((id) => shelf.view?.books.find((b) => b.id === id)).filter((b): b is Book => !!b && b.isDrive && !b.downloaded && !(b.id in this.downloads))
    // 並んでいるあいだも「ダウンロード待ち」と分かるように、0 で入れておく
    for (const b of books) this.downloads[b.id] = 0
    this.downloading.update(Object.keys(this.downloads))
    if (books.length) this.#downloadAll(books.map((b) => b.id))
    return books.length
  }

  async #downloadAll(ids: string[]) {
    const errors = await Promise.all(ids.map((id) => this.#downloadOne(id)))
    const ok = ids.filter((_, i) => errors[i] === null).flatMap((id) => shelf.view?.books.filter((b) => b.id === id) ?? [])
    const failed = errors.filter((e) => e !== null)
    const what = `${ok.length}冊の本（${sizeText(ok.reduce((sum, b) => sum + b.fileSize, 0))}）をダウンロードしました`
    if (!failed.length && ok.length === 1) shelf.say(`「${ok[0].title}」をダウンロードしました`, 4000)
    else if (!failed.length && ok.length) shelf.say(what, 4000)
    else if (failed.length && !ok.length) shelf.say(failed.at(-1) || 'ダウンロードできませんでした', 4000)
    else if (failed.length) shelf.say(`${what}。${failed.length}冊はダウンロードできませんでした（灰色のまま残ります）`, 6000)
  }

  /** できなかったときは、そのわけを返す */
  async #downloadOne(id: string) {
    if (!this.#slots) await new Promise<void>((go) => this.#queue.push(go))
    else this.#slots--
    let error: string | null = null
    try {
      // 待っているあいだに本棚から外した本は飛ばす
      if (shelf.view?.books.some((b) => b.id === id)) await api.driveDownload(id)
      await shelf.refresh()
    } catch (e) {
      error = this.#why(e)
    }
    const next = this.#queue.shift()
    if (next) next()
    else this.#slots++
    delete this.downloads[id]
    this.downloading.update(Object.keys(this.downloads))
    return error
  }

  // ---- 書き出し ----

  async export(books: DriveFile[], to: string) {
    const { tree } = this
    if (!tree || this.exporting?.running) return
    this.exporting = { running: true, done: 0, total: books.length, bytes: 0, totalBytes: books.reduce((sum, b) => sum + b.size, 0), message: '', ok: false }
    const items = books.map(({ id, name, size, md5, parent }) => ({ id, name, size, md5, path: tree.path(parent).map((f) => f.name) }))
    const end = await api.exportBooks(items, to).catch((e) => ({ ok: false, message: this.#why(e) }))
    Object.assign(this.exporting, end, { running: false })
  }
}

export const drive = new Drive()
