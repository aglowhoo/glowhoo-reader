<script lang="ts">
  import { api, sizeText } from '../lib/api'
  import { drive } from '../lib/drive.svelte'
  import { LOOK_KEYS, prefs, type FontChoice, type LookKey } from '../lib/prefs.svelte'
  import { shelf } from '../lib/shelf.svelte'
  import Check from './Check.svelte'
  import FontRow from './FontRow.svelte'
  import Icon from './Icon.svelte'

  const TITLES = { main: '設定', perBook: '本ごとに覚える設定', fonts: 'フォントの管理', licenses: 'ライセンス' }
  const PRIVACY_URL = 'https://aglowhoo.github.io/glowhoo-reader-site/privacy.html'
  const page = $derived(shelf.settings ?? 'main')
  const s = $derived(prefs.now)

  const keys = Object.keys(LOOK_KEYS) as LookKey[]
  const perBook = $derived(keys.filter((k) => s.perBook.includes(k)))
  const setPerBook = (key: LookKey, on: boolean) => prefs.update({ perBook: keys.filter((k) => (k === key ? on : s.perBook.includes(k))) })

  function choose(title: string, options: string[], on: boolean, ok: (on: boolean) => void) {
    shelf.dialog = { kind: 'choice', title, options, selected: on ? 1 : 0, ok: (i) => ok(i === 1) }
  }

  function clearLooks() {
    shelf.dialog = {
      kind: 'confirm',
      title: '本ごとの設定をすべて消す',
      text: '全部の本の「この本だけの設定」を消して、共通の設定に戻します。元に戻せません。',
      label: '消す',
      ok: () => shelf.edit({ op: 'clearLooks' }),
    }
  }

  function disconnect() {
    shelf.dialog = {
      kind: 'confirm',
      title: 'ドライブとのつながりをやめる',
      text:
        'まだダウンロードしていないドライブの本（灰色の本）をこの端末の本棚から外し、同期もやめます。ダウンロードした本と、端末から取り込んだ本は残ります。' +
        'Google 側の許可も取り消すときは、Google アカウントの「サードパーティ製のアプリとサービス」から取り消してください。',
      label: 'やめる',
      ok: () => drive.disconnect(),
    }
  }

  /** アプリの色の選択肢（保存する値と、画面の名前） */
  const APP_THEMES = [
    { id: 'light', label: 'ライト' },
    { id: 'dark', label: 'ダーク' },
    { id: 'system', label: 'Windows に合わせる' },
  ] as const
  const appTheme = $derived(APP_THEMES.findIndex((t) => t.id === s.appTheme))

  function chooseAppTheme() {
    shelf.dialog = {
      kind: 'choice',
      title: 'アプリの色',
      options: APP_THEMES.map((t) => t.label),
      selected: appTheme,
      ok: (i) => prefs.update({ appTheme: APP_THEMES[i].id }),
    }
  }

  /** 「12月3日 9:05」の形 */
  function timeText(at: number) {
    const d = new Date(at)
    return `${d.getMonth() + 1}月${d.getDate()}日 ${d.getHours()}:${String(d.getMinutes()).padStart(2, '0')}`
  }

  /** ライセンスの文。大きいので、開いたときに読む。ライブラリの分は tools/licenses.py で作る */
  const licenses = async () =>
    (
      await Promise.all([
        import('../../../app/src/main/assets/fonts/ShipporiMincho-OFL.txt?raw'),
        import('../../../app/src/main/assets/fonts/ZenKakuGothicNew-OFL.txt?raw'),
        import('../licenses.txt?raw'),
      ])
    ).map((m) => m.default)

  async function addFont() {
    const font = await prefs.addFont()
    if (font) shelf.say(`「${font.label}」を読み込みました`)
  }

  function deleteFont(font: FontChoice) {
    shelf.dialog = {
      kind: 'confirm',
      title: 'フォントを削除',
      text: `「${font.label}」を削除します。このフォントで読んでいた本は、しっぽり明朝で表示されます。`,
      label: '削除',
      ok: () => prefs.deleteFont(font),
    }
  }
</script>

<main class="grain">
  <header>
    <button class="icon" title="戻る" aria-label="戻る" onclick={() => (shelf.settings = page === 'main' ? null : 'main')}><Icon name="back" /></button>
    <h1>{TITLES[page]}</h1>
  </header>
  {#key page}
    <div class="page thin">
      <div class="column">
        {#if page === 'main'}
          <h2>表示</h2>
          {@render item('アプリの色', { value: APP_THEMES[appTheme].label, run: chooseAppTheme })}

          <h2>本棚</h2>
          {@render item('本をクリックしたとき', {
            sub: s.tapOpensBook ? '詳細は、読書画面の目次の ⓘ で見られます' : '',
            value: s.tapOpensBook ? '本をすぐ開く' : '詳細メニューを出す',
            run: () => choose('本をクリックしたとき', ['詳細メニューを出す', '本をすぐ開く'], s.tapOpensBook, (tapOpensBook) => prefs.update({ tapOpensBook })),
          })}
          <Check label="読み終えた本に「読了」の印をつける" checked={s.showFinished} onchange={(showFinished) => prefs.update({ showFinished })} />
          {@render item('本を取り込む', { sub: 'ローカルのファイルから EPUB を選ぶ', run: () => shelf.chooseFiles() })}
          {@render item('本棚の情報', { sub: `${shelf.books.length}冊・${sizeText(shelf.books.reduce((sum, b) => sum + b.fileSize, 0))}` })}

          <h2>Google ドライブ</h2>
          {#if drive.waiting}
            {@render item('ブラウザーでログインしてください', { value: 'やめる', run: () => api.driveCancel() })}
          {:else if !drive.email}
            {@render item('Google ドライブとつなぐ', {
              sub: 'ドライブの中のアプリ専用の場所に EPUB を置き、本棚の構成・読書位置・しおり・ハイライトを端末どうしで同期します',
              value: '›',
              run: () => drive.connect(),
            })}
          {:else}
            {#if drive.expired}
              {@render item('アカウント', { sub: `${drive.email}（許可が切れました）`, value: 'つなぎ直す', run: () => drive.connect() })}
            {:else}
              {@render item('アカウント', { sub: drive.email })}
            {/if}
            {@render item('ドライブの本', {
              sub: `EPUB をアップロードしてフォルダで整理し、本棚に加えます（${shelf.books.filter((b) => b.isDrive).length}冊が本棚にあります）`,
              value: '›',
              run: () => (shelf.drivePage = 'books'),
            })}
            {@render item('ドライブの本を書き出す', {
              sub: drive.exporting?.running
                ? `書き出しています（${drive.exporting.done} / ${drive.exporting.total}冊）`
                : '全部の本を、フォルダ分けのまま EPUB でパソコンのフォルダに保存します',
              value: '›',
              run: () => (shelf.drivePage = 'export'),
            })}
            {@render item(drive.syncing ? '同期しています…' : '今すぐ同期', {
              sub: drive.syncError || (drive.lastSyncAt ? `最後に同期：${timeText(drive.lastSyncAt)}` : 'まだ同期していません'),
              run: () => drive.syncNow(),
            })}
            {@render item('ドライブとのつながりをやめる', { danger: true, run: disconnect })}
          {/if}

          <h2>読書</h2>
          {@render item('起動したときに開く画面', {
            value: s.startWithLastBook ? '最後に読んでいた本' : '本棚',
            run: () => choose('起動したときに開く画面', ['本棚', '最後に読んでいた本'], s.startWithLastBook, (startWithLastBook) => prefs.update({ startWithLastBook })),
          })}
          {@render item('本ごとに覚える設定', {
            sub: perBook.map((k) => LOOK_KEYS[k].label.split('（')[0]).join('・') || 'なし（全部の本で共通）',
            value: '›',
            run: () => (shelf.settings = 'perBook'),
          })}
          {@render item('フォントの管理', { sub: `読み込んだフォント ${prefs.custom.length}`, value: '›', run: () => (shelf.settings = 'fonts') })}

          <h2>このアプリについて</h2>
          {@render item('バージョン', { value: prefs.version })}
          {@render item('プライバシーポリシー', { value: '↗', run: () => api.openLink(PRIVACY_URL) })}
          {@render item('ライセンス', { sub: 'フォント（SIL Open Font License）など', value: '›', run: () => (shelf.settings = 'licenses') })}
        {:else if page === 'perBook'}
          <p>チェックした設定は、本ごとに覚えます。読書画面で変えると、その本だけが変わります。まだ変えていない本は「共通の設定」で開きます。</p>
          {#each keys as k}
            <Check label={LOOK_KEYS[k].label} checked={s.perBook.includes(k)} onchange={(on) => setPerBook(k, on)} />
          {/each}
          <hr />
          {@render item('本ごとの設定をすべて消す', { sub: '全部の本を、共通の設定で読むようにします', danger: true, run: clearLooks })}
        {:else if page === 'licenses'}
          {#await licenses() then [mincho, gothic, libraries]}
            {@render license('しっぽり明朝', 'SIL Open Font License 1.1', mincho)}
            {@render license('Zen Kaku Gothic New', 'SIL Open Font License 1.1', gothic)}
            {@render license('ライブラリ', '', libraries)}
          {/await}
        {:else}
          <h2>アプリに入っているフォント</h2>
          {#each prefs.fonts.filter((f) => !f.file) as font (font.id)}<FontRow {font} />{/each}
          <h2>読み込んだフォント</h2>
          {#each prefs.custom as font (font.id)}
            <FontRow {font} ondelete={() => deleteFont(font)} />
          {:else}
            <p>まだありません。TTF・OTF のファイルを読み込むと、読書画面のフォントに使えます。</p>
          {/each}
          {@render item('＋ TTF/OTF を読み込む', { run: addFont })}
        {/if}
      </div>
    </div>
  {/key}
</main>

<!-- run がなければ見るだけの行 -->
{#snippet item(title: string, { sub, value, danger, run }: { sub?: string; value?: string; danger?: boolean; run?: () => void })}
  <svelte:element this={run ? 'button' : 'div'} class={['item', { danger }]} onclick={run} role={run ? undefined : 'group'}>
    <span>{title}{#if sub}<small>{sub}</small>{/if}</span>
    {#if value}<i>{value}</i>{/if}
  </svelte:element>
{/snippet}

{#snippet license(name: string, kind: string, text: string)}
  <h2>{name}</h2>
  {#if kind}<h3>{kind}</h3>{/if}
  <pre>{text.trim()}</pre>
{/snippet}

<style>
  main {
    flex: 1;
    min-width: 0;
    display: flex;
    flex-direction: column;
    background-color: var(--grid);
  }
  header {
    flex: none;
    display: flex;
    align-items: center;
    height: 56px;
    padding: 0 8px;
    border-bottom: 1px solid var(--hair);
  }
  h1 {
    padding-left: 4px;
    font-size: 19px;
    font-weight: 600;
  }
  .page {
    flex: 1;
    min-height: 0;
    overflow-y: auto;
  }
  .column {
    max-width: 720px;
    margin: 0 auto;
    padding: 0 16px 32px;
  }
  h2 {
    margin-top: 8px;
    padding: 18px 16px 4px;
    border-top: 1px solid var(--hair);
    font-size: 15px;
    font-weight: 600;
  }
  h2:first-child {
    margin-top: 0;
    border-top: 0;
  }
  .item {
    display: flex;
    align-items: center;
    gap: 12px;
    width: 100%;
    min-height: 52px;
    padding: 8px 16px;
    border-radius: 8px;
    font-size: 15px;
  }
  button.item:hover:not(:disabled) {
    background-color: rgb(var(--tint) / 0.05);
  }
  .item span {
    flex: 1;
    min-width: 0;
  }
  small {
    display: block;
    margin-top: 2px;
    font-size: 12px;
    line-height: 17px;
    color: var(--muted);
  }
  i {
    font-size: 13px;
    font-style: normal;
    color: var(--muted);
  }
  .danger {
    color: var(--danger);
  }
  p {
    padding: 14px 16px;
    font-size: 13px;
    line-height: 21px;
    color: var(--muted);
  }
  h3 {
    padding: 0 16px;
    font-size: 13px;
    font-weight: 400;
  }
  pre {
    padding: 8px 16px;
    font-family: inherit;
    font-size: 11px;
    line-height: 16px;
    white-space: pre-wrap;
    overflow-wrap: anywhere;
    color: var(--muted);
    user-select: text;
  }
  hr {
    margin: 8px 0;
    border: 0;
    border-top: 1px solid var(--hair);
  }
</style>
