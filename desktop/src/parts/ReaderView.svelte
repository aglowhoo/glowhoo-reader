<script lang="ts">
  import { onMount, untrack } from 'svelte'
  import { fade } from 'svelte/transition'
  import { READER_ORIGIN } from '../lib/api'
  import { reader } from '../lib/reader.svelte'
  import { shelf } from '../lib/shelf.svelte'
  import Icon from './Icon.svelte'
  import ImageZoom from './ImageZoom.svelte'
  import LoadingLine from './LoadingLine.svelte'
  import ReaderBar from './ReaderBar.svelte'
  import SearchBar from './SearchBar.svelte'
  import SearchPanel from './SearchPanel.svelte'

  let frame: HTMLIFrameElement
  const opener = document.activeElement

  // 閉じたら、開いたボタンに戻す
  onMount(() => () => setTimeout(() => opener instanceof HTMLElement && opener.focus({ preventScroll: true })))

  const marked = $derived(reader.here.length > 0)

  $effect(() => reader.apply())

  // 同期で届いた変更は、組み立てや、ほかの窓が済んでから受け取る
  $effect(() => {
    if (reader.late && !reader.loading && !shelf.dialog) untrack(() => reader.receive())
  })

  // バーやメニューを閉じたら、キーが本文に届くように戻す
  $effect(() => {
    if (!reader.bar && !reader.searching && !shelf.menu && !shelf.dialog) frame.focus()
  })

  /** マウスの横のボタン（戻る・進む）。ブラウザーとしての「戻る」は起こさない */
  function side(e: MouseEvent) {
    if (e.button < 3) return
    e.preventDefault()
    if (e.type === 'mouseup') reader.side(e.button === 3)
  }
</script>

<svelte:window onmessage={(m) => reader.message(m)} onmousedown={side} onmouseup={side} />

<div class="reader" style:background={reader.theme.bg} style:color={reader.theme.fg} out:fade={{ duration: 120 }}>
  <iframe class={{ shown: reader.shown && !reader.error }} title={reader.title} src="{READER_ORIGIN}/app/reader.html" bind:this={frame} onload={() => reader.start(frame)}></iframe>
  <LoadingLine loading={reader.loading} target={reader.progress} rtl={reader.vertical} />

  {#if reader.error}
    <div class="error" role="alert">
      <p>{reader.error}</p>
      <button onclick={() => reader.close()}>本棚に戻る</button>
    </div>
  {:else if reader.bar}
    <header class="grain" out:fade={{ duration: 90 }} in:fade={{ duration: 140 }}>
      <button class="icon" title="本棚に戻る" aria-label="本棚に戻る" onclick={() => reader.close()}><Icon name="close" /></button>
      <h1 class="cut">{reader.title}</h1>
      <button class={['icon', { marked }]} title={marked ? 'しおりを外す' : 'しおりを挟む'} aria-label={marked ? 'しおりを外す' : 'しおりを挟む'} onclick={() => reader.toggleBookmark()}>
        <Icon name={marked ? 'marked' : 'bookmark'} />
      </button>
      <button class="icon" title="本の中を検索" aria-label="本の中を検索" onclick={() => reader.openSearch()}><Icon name="search" /></button>
    </header>
    <ReaderBar />
  {:else if reader.searching}
    <SearchPanel />
  {:else if reader.hit >= 0}
    <SearchBar />
  {/if}
  {#if reader.image}<ImageZoom />{/if}
</div>

<style>
  .reader {
    position: fixed;
    inset: 0;
    z-index: 15;
  }
  iframe {
    display: block;
    width: 100%;
    height: 100%;
    border: 0;
    outline: 0;
    color-scheme: dark;
    opacity: 0;
    transition: opacity 0.15s;
  }
  .shown {
    opacity: 1;
  }
  header {
    position: absolute;
    inset: 0 0 auto;
    display: flex;
    align-items: center;
    height: 56px;
    padding: 0 6px;
    background-color: var(--night);
    color: var(--paper);
  }
  .icon {
    color: var(--muted);
  }
  .marked {
    color: var(--ribbon);
  }
  h1 {
    flex: 1;
    padding-left: 12px;
    font-size: 19px;
    font-weight: 600;
  }
  .error {
    position: absolute;
    inset: 0;
    display: grid;
    place-content: center;
    justify-items: center;
    gap: 12px;
    font-size: 16px;
  }
  .error button {
    min-height: 44px;
    padding: 0 18px;
    color: #8a5a00;
    font-weight: 600;
  }
</style>
