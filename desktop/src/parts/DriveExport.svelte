<script lang="ts">
  import { onMount } from 'svelte'
  import { api, sizeText, type DriveFile } from '../lib/api'
  import { drive, shownName } from '../lib/drive.svelte'
  import { shelf } from '../lib/shelf.svelte'
  import Icon from './Icon.svelte'

  /** files はフォルダか本（null なら全部）。書き出しているあいだに離れても続き、もう一度開くと進み具合が出る */
  let { files, onback }: { files: DriveFile[] | null; onback: () => void } = $props()

  const tree = $derived(drive.tree)
  const books = $derived(tree ? tree.booksIn(files ?? tree.files) : [])
  const state = $derived(drive.exporting)
  const head = $derived.by(() => {
    if (!files) return 'ドライブの本すべて'
    if (files.length > 1) return '選んだ本'
    return files[0].isFolder ? `フォルダ「${files[0].name}」` : `「${shownName(files[0])}」`
  })

  function back() {
    if (!drive.exporting?.running) drive.exporting = null
    onback()
  }

  onMount(() => {
    const before = drive.page
    drive.page = { back }
    if (!files || !tree) drive.refresh()
    return () => (drive.page = before)
  })

  async function choose() {
    const to = await api.pickFolder()
    if (to) drive.export(books, to)
    else shelf.say('保存先を選ばなかったので、書き出していません')
  }
</script>

<main class="grain">
  <header>
    <button class="icon" title="戻る" aria-label="戻る" onclick={back}><Icon name="back" /></button>
    <h1>ドライブの本を書き出す</h1>
  </header>
  <div class="column">
    {#if state}
      <h2>{state.running ? '書き出しています' : state.ok ? '書き出しが終わりました' : '書き出しは終わっていません'}</h2>
      <div class="bar"><i style:width="{(state.bytes / Math.max(1, state.totalBytes)) * 100}%"></i></div>
      <small>{state.done} / {state.total}冊・{sizeText(state.bytes)} / {sizeText(state.totalBytes)}</small>
      <p>{state.running ? '終わるまで、アプリを閉じないでください。止まっても、あとで残りだけを書き出せます' : state.message}</p>
      {#if state.running}<button class="text" onclick={() => api.exportCancel()}>やめる</button>{:else}<button class="go" onclick={back}>閉じる</button>{/if}
    {:else if drive.error}
      <p class="error">{drive.error}</p>
      <button class="text" onclick={() => drive.refresh()}>もう一度</button>
    {:else if !tree}
      <p>読み込んでいます…</p>
    {:else if !books.length}
      <p>この中に本はありません</p>
    {:else}
      <h2>{head}</h2>
      <p>{books.length}冊・{sizeText(books.reduce((sum, b) => sum + b.size, 0))}</p>
      <p>選んだ保存先に「Glowhoo Reader」フォルダを作り、フォルダ分けのまま EPUB を入れます。保存先にあるファイルは上書きしません。前に書き出した本は飛ばします。</p>
      <p>ドライブからダウンロードするので、冊数が多いときは時間がかかります。ドライブの本と本棚は変わりません。</p>
      <button class="go" onclick={choose}>保存先を選ぶ</button>
    {/if}
  </div>
</main>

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
  .column {
    width: 100%;
    max-width: 720px;
    margin: 0 auto;
    padding: 24px 32px;
    overflow-y: auto;
  }
  h2 {
    font-size: 16px;
    font-weight: 600;
  }
  p {
    margin-top: 10px;
    line-height: 22px;
    color: var(--muted);
  }
  .error {
    color: var(--danger);
  }
  .bar {
    height: 3px;
    margin: 14px 0 8px;
    border-radius: 2px;
    background: var(--hair);
    overflow: hidden;
  }
  .bar i {
    display: block;
    height: 100%;
    background: var(--lamp-ink);
  }
  small {
    font-size: 13px;
    color: var(--muted);
  }
  .go {
    margin-top: 24px;
  }
  .text {
    min-height: 44px;
    margin-top: 12px;
    color: var(--lamp-ink);
  }
</style>
