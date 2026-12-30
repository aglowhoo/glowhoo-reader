<script lang="ts">
  import { fade } from 'svelte/transition'
  import { slideIn } from '../lib/motion'
  import { reader, type Hit } from '../lib/reader.svelte'
  import Icon from './Icon.svelte'

  let query = $state(reader.query)

  /** 章ごとにまとめた結果。章は、結果のページより前にある、いちばん近い目次の項目 */
  const groups = $derived.by(() => {
    const chapters = (reader.toc ?? []).filter((e) => e.page >= 0).sort((a, b) => a.page - b.page)
    const out: { label: string; hits: { hit: Hit; index: number }[] }[] = []
    reader.hits.forEach((hit, index) => {
      const label = chapters.length ? (chapters.findLast((e) => e.page <= hit.page)?.label ?? 'はじめ') : ''
      if (out.at(-1)?.label !== label) out.push({ label, hits: [] })
      out.at(-1)!.hits.push({ hit, index })
    })
    return out
  })

  const focus = (input: HTMLInputElement) => input.select()
  /** 開き直したときは、今いる結果が見える所から */
  const showCurrent = (list: HTMLElement) => list.querySelector('[aria-current="true"]')?.scrollIntoView({ block: 'center' })

  function submit(e: SubmitEvent) {
    e.preventDefault()
    reader.search(query.trim())
  }

  function keydown(e: KeyboardEvent) {
    const d = { ArrowDown: 1, ArrowUp: -1 }[e.key]
    if (!d || e.isComposing) return
    e.preventDefault()
    const stops = [...(e.currentTarget as HTMLElement).querySelectorAll<HTMLElement>('input, .hit')]
    stops[Math.max(0, Math.min(stops.length - 1, stops.indexOf(document.activeElement as HTMLElement) + d))]?.focus()
  }
</script>

<!-- svelte-ignore a11y_click_events_have_key_events, a11y_no_static_element_interactions -->
<div class="shade" onclick={() => reader.leaveSearch()} transition:fade={{ duration: 140 }}></div>
<!-- svelte-ignore a11y_no_noninteractive_element_interactions -->
<section class="grain" aria-label="本の中を検索" onkeydown={keydown} in:slideIn out:slideIn>
  <form onsubmit={submit}>
    <button type="button" class="icon" title="閉じる" aria-label="閉じる" onclick={() => reader.leaveSearch()}><Icon name="close" /></button>
    <input placeholder="本の中を検索" aria-label="本の中を検索" bind:value={query} {@attach focus} />
    <button class="icon" title="検索" aria-label="検索"><Icon name="search" /></button>
  </form>
  {#if reader.searched}
    <p role="status">
      {#if !reader.hits.length}「{reader.query}」は見つかりませんでした{:else}{reader.hits.length}件{reader.hits.length >= 500 ? '（500件まで表示）' : ''}{/if}
    </p>
  {/if}
  <div class="list thin" {@attach showCurrent}>
    {#each groups as g}
      {#if g.label}<h2><span class="cut">{g.label}</span><small>{g.hits.length}</small></h2>{/if}
      {#each g.hits as { hit, index } (index)}
        <button class="hit" aria-current={index === reader.hit} onclick={() => reader.openHit(index)}>
          <span>…{hit.before}<mark>{hit.match}</mark>{hit.after}…</span>{#if hit.page >= 0}<i>{hit.page + 1}</i>{/if}
        </button>
      {/each}
    {/each}
  </div>
</section>

<style>
  .shade {
    position: absolute;
    inset: 0;
    background: rgb(0 0 0 / 0.18);
  }
  section {
    position: absolute;
    inset: 0 0 0 auto;
    display: flex;
    flex-direction: column;
    width: 440px;
    background-color: var(--night);
    color: var(--paper);
    box-shadow: -6px 0 24px rgb(0 0 0 / 0.3);
  }
  form {
    display: flex;
    align-items: center;
    flex: none;
    height: 56px;
    padding: 0 6px;
    border-bottom: 1px solid var(--hair);
  }
  .icon {
    color: var(--muted);
  }
  input {
    flex: 1;
    min-width: 0;
    height: 44px;
    padding: 0 8px;
    border: 0;
    background: none;
    color: inherit;
    font: inherit;
    font-size: 16px;
    outline: 0;
  }
  input::placeholder {
    color: var(--muted);
  }
  p {
    padding: 10px 16px;
    font-size: 13px;
    overflow-wrap: anywhere;
    color: var(--muted);
  }
  .list {
    flex: 1;
    min-height: 0;
    overflow-y: auto;
    padding-bottom: 16px;
  }
  h2 {
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 14px 16px 4px;
    border-top: 1px solid var(--hair);
    font-size: 15px;
    font-weight: 600;
  }
  h2 span {
    flex: 1;
  }
  small {
    font-size: 12px;
    font-weight: 400;
    color: var(--muted);
  }
  .hit {
    display: flex;
    align-items: center;
    width: 100%;
    padding: 8px 16px 8px 26px;
    line-height: 21px;
    color: var(--weak);
  }
  .hit:hover {
    background-color: rgb(var(--tint) / 0.05);
  }
  .hit[aria-current='true'] {
    box-shadow: inset 3px 0 var(--lamp-ink);
  }
  .hit:focus-visible {
    outline-offset: -2px;
  }
  .hit:active {
    scale: 1;
  }
  .hit span {
    flex: 1;
    min-width: 0;
    display: -webkit-box;
    -webkit-box-orient: vertical;
    -webkit-line-clamp: 2;
    line-clamp: 2;
    overflow: hidden;
    overflow-wrap: anywhere;
  }
  mark {
    background: rgb(240 181 74 / 0.33);
    color: var(--paper);
  }
  i {
    flex: none;
    margin-left: 12px;
    font-size: 13px;
    font-style: normal;
    color: var(--muted);
  }
</style>
