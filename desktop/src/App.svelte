<script lang="ts">
  import { getCurrentWebview } from '@tauri-apps/api/webview'
  import { getCurrentWindow } from '@tauri-apps/api/window'
  import { onMount } from 'svelte'
  import { fade } from 'svelte/transition'
  import { drag } from './lib/drag.svelte'
  import { drive } from './lib/drive.svelte'
  import { rise } from './lib/motion'
  import { prefs } from './lib/prefs.svelte'
  import { reader } from './lib/reader.svelte'
  import { shelf } from './lib/shelf.svelte'
  import { grain } from './lib/wood.svelte'
  import Cover from './parts/Cover.svelte'
  import Dialogs from './parts/Dialogs.svelte'
  import DriveBooks from './parts/DriveBooks.svelte'
  import DriveExport from './parts/DriveExport.svelte'
  import Icon from './parts/Icon.svelte'
  import Main from './parts/Main.svelte'
  import ReaderView from './parts/ReaderView.svelte'
  import Settings from './parts/Settings.svelte'
  import Side from './parts/Side.svelte'

  /** EPUB を窓に重ねているあいだ */
  let dropping = $state(false)
  /** ドライブの画面なら、送る先のフォルダの名前 */
  let dropTo = $state<string | null>(null)
  let menu = $state<HTMLElement>()

  const picked = $derived(shelf.books.filter((b) => shelf.picked.has(b.id)))
  const grey = $derived(picked.filter((b) => b.isDrive && !b.downloaded && !(b.id in drive.downloads)))
  const downloaded = $derived(picked.filter((b) => b.isDrive && b.downloaded))

  $effect(() => {
    document.documentElement.dataset.theme = prefs.light ? 'light' : 'dark'
    document.documentElement.style.setProperty('--grain', grain(prefs.light))
  })

  async function start() {
    await prefs.load()
    await shelf.load()
    drive.load()
    if (!prefs.now.startWithLastBook) return
    const last = shelf.books.filter((b) => b.downloaded && !b.unread && b.lastReadAt > 0).sort((a, b) => b.lastReadAt - a.lastReadAt)[0]
    if (last) reader.open(last.id)
  }

  onMount(() => {
    start()
    const stops = [
      getCurrentWebview().onDragDropEvent(({ payload }) => {
        // 何かを聞いているあいだと、本を読んでいるあいだは受け取らない
        dropTo = shelf.drivePage ? (drive.page?.dropTo?.() ?? null) : null
        const busy = shelf.dialog || shelf.failed || reader.id || (shelf.drivePage && dropTo === null)
        dropping = (payload.type === 'enter' || (payload.type === 'over' && dropping)) && !busy
        if (payload.type === 'drop' && !busy && payload.paths.length) {
          shelf.menu = null
          if (shelf.drivePage) drive.page?.drop?.(payload.paths)
          else shelf.takeIn(payload.paths)
        }
      }),
      // 「元に戻す」を出しているあいだに閉じたら、消してから閉じる
      getCurrentWindow().onCloseRequested(async (e) => {
        await shelf.finishDelete()
        if (!drive.email) return
        // 窓は先に隠し、まだ送っていない変更を送ってから終える。待つのは15秒まで
        const window = getCurrentWindow()
        await window.hide()
        await Promise.race([drive.finish(), new Promise((done) => setTimeout(done, 15_000))])
        // 待っているあいだに開き直したら、閉じない
        if (await window.isVisible()) e.preventDefault()
      }),
      getCurrentWindow().onFocusChanged(({ payload }) => drive.focus(payload)),
    ]
    return () => stops.forEach(async (stop) => (await stop)())
  })

  // 窓からはみ出さない所に出し、キーでも選べるようにする
  $effect(() => {
    if (!menu || !shelf.menu) return
    const { x, y } = shelf.menu
    menu.style.left = `${Math.max(8, Math.min(x, innerWidth - menu.offsetWidth - 8))}px`
    menu.style.top = `${Math.max(8, Math.min(y, innerHeight - menu.offsetHeight - 8))}px`
    menu.querySelector<HTMLElement>('button:not(:disabled)')?.focus({ preventScroll: true })
  })

  function keydown(e: KeyboardEvent) {
    if (e.isComposing) return
    if (shelf.menu) {
      const items = [...menu!.querySelectorAll<HTMLButtonElement>('button:not(:disabled)')]
      const at = items.indexOf(document.activeElement as HTMLButtonElement)
      if (e.key === 'Escape') shelf.menu = null
      else if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
        e.preventDefault()
        items.at((at + (e.key === 'ArrowDown' ? 1 : -1)) % items.length)?.focus()
      }
      return
    }
    if (reader.id) {
      // 詳細情報を出しているあいだは、めくらない
      if (shelf.dialog) return
      if (e.key === 'f' && e.ctrlKey) {
        e.preventDefault()
        reader.openSearch()
        return
      }
      // ボタンの上のスペースと Enter は、ボタンを押すのに使う
      if (!(e.target instanceof HTMLButtonElement && (e.key === ' ' || e.key === 'Enter'))) reader.key(e.key, e.repeat)
      return
    }
    if (shelf.dialog) return
    if (shelf.drivePage && e.key === 'ArrowLeft' && e.altKey) {
      e.preventDefault()
      drive.page?.back()
      return
    }
    if (e.key === 'f' && e.ctrlKey) {
      e.preventDefault()
      if (shelf.drivePage) drive.page?.find?.()
      else if (shelf.query === null) {
        shelf.reset()
        shelf.query = ''
      }
      return
    }
    if (e.key !== 'Escape') return
    // いちばん上に出ているものから、1つずつ閉じる
    if (shelf.drivePage) drive.page?.back()
    else if (shelf.picked.size) shelf.picked = new Set()
    else if (shelf.selected) shelf.selected = null
    else if (shelf.settings && shelf.settings !== 'main') shelf.settings = 'main'
    else shelf.reset()
  }

  /** ドライブの画面での、マウスの横の「戻る」ボタン */
  function side(e: MouseEvent) {
    if (e.button < 3 || !shelf.drivePage || reader.id) return
    e.preventDefault()
    if (e.type !== 'mouseup' || e.button !== 3 || shelf.dialog) return
    if (shelf.menu) shelf.menu = null
    else drive.page?.back()
  }
</script>

<svelte:window onmousedown={side} onmouseup={side} onkeydown={keydown} onblur={() => (shelf.menu = null)} oncontextmenu={(e) => !(e.target instanceof HTMLInputElement) && e.preventDefault()} />

{#if shelf.failed}
  <div class="failed"><p>{shelf.failed}</p></div>
{:else if shelf.view}
  <div class="app" inert={!!reader.id}><Side />{#if shelf.drivePage === 'books'}<DriveBooks />{:else if shelf.drivePage}<DriveExport files={null} onback={() => (shelf.drivePage = null)} />{:else if shelf.settings}<Settings />{:else}<Main />{/if}</div>
{/if}

{#if shelf.picked.size}
  <div class="tools grain" in:rise out:rise>
    <button onclick={() => (shelf.dialog = { kind: 'move', ids: picked.map((b) => b.id) })}><Icon name="move" />移動</button>
    {#if grey.length}
      <button
        onclick={() => {
          const n = drive.download(grey.map((b) => b.id))
          if (n > 1) shelf.say(`${n}冊をダウンロードしています`)
          shelf.picked = new Set()
        }}><Icon name="download" />ダウンロード</button
      >
    {/if}
    {#if picked.some((b) => !b.unread)}
      <button onclick={() => shelf.markUnread(picked.map((b) => b.id))}><Icon name="unread" />未読にする</button>
    {/if}
    {#if downloaded.length}
      <button
        onclick={() =>
          shelf.removeDownloads(
            downloaded.map((b) => b.id),
            `ドライブの本 ${downloaded.length}冊のファイルを端末から消します。本は灰色の本として本棚に残り、読書位置・しおり・ハイライトも残ります。`,
          )}><Icon name="cloudOff" />DLを消す</button
      >
    {/if}
    {#if picked.length === 1}
      <button onclick={(e) => shelf.openMenu(e, shelf.bookMenu(picked[0]))}><Icon name="more" />その他</button>
    {/if}
    <button class="danger" onclick={() => shelf.deleteSoon(picked.map((b) => b.id))}><Icon name="trash" />削除</button>
  </div>
{/if}

{#if reader.id}<ReaderView />{/if}

<div class="notices" role="status" style:left={reader.id ? '0' : undefined} style:bottom={shelf.drivePage === 'books' ? '88px' : undefined}>
  {#if shelf.importing}<div class="notice" in:rise out:rise>取り込み中…（{shelf.importing}冊）</div>{/if}
  {#if shelf.notice}<div class="notice" in:rise out:rise>{shelf.notice}</div>{/if}
  {#if shelf.deleting.length}
    <div class="notice" in:rise out:rise>{shelf.deleting.length}冊を削除しました<button onclick={() => shelf.undoDelete()}>元に戻す</button></div>
  {/if}
</div>

{#if shelf.menu}
  <!-- svelte-ignore a11y_click_events_have_key_events, a11y_no_static_element_interactions -->
  <div class="shade" onclick={() => (shelf.menu = null)} oncontextmenu={() => (shelf.menu = null)}></div>
  <div class="menu grain" role="menu" bind:this={menu} transition:fade={{ duration: 100 }}>
    {#if shelf.menu.title}<p>{shelf.menu.title}</p>{/if}
    {#each shelf.menu.items as item}
      <button
        role="menuitem"
        class={{ danger: item.danger }}
        disabled={item.disabled}
        onclick={() => {
          shelf.menu = null
          item.run()
        }}><span class="cut">{item.label}</span>{#if item.note}<small>{item.note}</small>{/if}</button
      >
    {/each}
  </div>
{/if}

{#key shelf.dialog}
  {#if shelf.dialog}<Dialogs dialog={shelf.dialog} />{/if}
{/key}

{#if drag.book}
  {#if drag.target}
    {const line = $derived(drag.target.line)}
    <div class="line" style:left="{line.x}px" style:top="{line.y}px" style:height="{line.h}px"></div>
  {/if}
  <div class={['carried', { small: drag.shelf }]} style:transform-origin="{drag.grip.x}px {drag.grip.y}px" style:left="{drag.x - drag.grip.x}px" style:top="{drag.y - drag.grip.y}px"><Cover book={drag.book} height={drag.grip.h} maxWidth={drag.grip.w} />{#if drag.shelf && drag.ids.length > 1}<b>{drag.ids.length}冊</b>{/if}</div>
{/if}

{#if dropping}
  <div class="drop" transition:fade={{ duration: 120 }}>
    <div>{dropTo === null ? 'ここに離すと、本棚に加えます' : `ここに離すと、「${dropTo}」にアップロードします`}<small>EPUB ファイル</small></div>
  </div>
{/if}

<style>
  .app {
    display: flex;
    height: 100%;
  }
  .failed {
    height: 100%;
    display: grid;
    place-items: center;
    padding: 40px;
  }
  .failed p {
    max-width: 560px;
    line-height: 1.8;
    user-select: text;
  }
  .tools {
    position: fixed;
    inset: auto 0 24px 248px;
    z-index: 5;
    margin: 0 auto;
    width: fit-content;
    min-width: 400px;
    display: flex;
    justify-content: space-evenly;
    padding: 6px 10px;
    border-radius: 20px;
    background-color: var(--night);
    box-shadow:
      0 0 0 1px rgb(var(--tint) / 0.08),
      0 6px 24px rgb(0 0 0 / 0.5);
  }
  .tools button {
    display: grid;
    justify-items: center;
    gap: 3px;
    min-width: 72px;
    padding: 7px 8px 5px;
    border-radius: 12px;
    font-size: 11px;
  }
  .tools button:hover {
    background-color: rgb(var(--tint) / 0.06);
  }
  .danger {
    color: var(--danger);
  }
  .notices {
    position: fixed;
    inset: auto 0 28px 248px;
    z-index: 20;
    display: grid;
    justify-items: center;
    gap: 8px;
    pointer-events: none;
  }
  .notice {
    max-width: 640px;
    overflow-wrap: anywhere;
    padding: 10px 20px;
    border-radius: 22px;
    background: var(--paper);
    color: var(--night);
    box-shadow: 0 6px 20px rgb(0 0 0 / 0.4);
    pointer-events: auto;
  }
  .notice button {
    margin-left: 18px;
    color: var(--notice-action);
    font-weight: 600;
  }
  .shade {
    position: fixed;
    inset: 0;
    z-index: 16;
  }
  .menu {
    position: fixed;
    z-index: 17;
    min-width: 200px;
    max-width: 320px;
    max-height: calc(100vh - 16px);
    overflow-y: auto;
    padding: 6px 0;
    border-radius: 10px;
    background-color: var(--night);
    box-shadow:
      0 0 0 1px rgb(var(--tint) / 0.1),
      0 10px 30px rgb(0 0 0 / 0.5);
  }
  .menu p {
    padding: 8px 18px 6px;
    font-size: 12px;
    color: var(--muted);
  }
  .menu small {
    flex: none;
    margin-left: auto;
    font-size: 12px;
    color: var(--lamp-ink);
  }
  .menu button {
    display: flex;
    align-items: center;
    gap: 14px;
    width: 100%;
    min-height: 40px;
    padding: 0 18px;
  }
  .menu button:hover:not(:disabled),
  .menu button:focus-visible {
    background: rgb(var(--tint) / 0.08);
    outline: 0;
  }
  .line {
    position: fixed;
    z-index: 11;
    width: 3px;
    border-radius: 1.5px;
    background: var(--lamp);
    pointer-events: none;
  }
  .carried {
    position: fixed;
    z-index: 10;
    scale: 1.06;
    opacity: 0.92;
    pointer-events: none;
    transition:
      scale 0.16s var(--out),
      translate 0.16s var(--out);
  }
  /* 左の本棚の名前を隠さないように */
  .small {
    translate: 34px 34px;
    scale: 0.4;
  }
  .carried b {
    position: absolute;
    top: -24px;
    right: -40px;
    padding: 4px 20px;
    border-radius: 26px;
    background: var(--lamp);
    color: var(--on-lamp);
    font-size: 30px;
    font-weight: 600;
  }
  .drop {
    position: fixed;
    inset: 0;
    z-index: 30;
    display: grid;
    place-items: center;
    background: rgb(20 27 43 / 0.82);
    color: var(--on-wood);
  }
  .drop div {
    padding: 46px 70px;
    border: 2px dashed var(--lamp);
    border-radius: 16px;
    text-align: center;
    font-size: 18px;
    font-weight: 600;
  }
  .drop small {
    display: block;
    margin-top: 6px;
    font-size: 13px;
    font-weight: 400;
    color: #a69f92;
  }
</style>
