<script lang="ts">
  import type { Book } from '../lib/api'
  import { prefs, THEMES } from '../lib/prefs.svelte'
  import { reader } from '../lib/reader.svelte'
  import Check from './Check.svelte'
  import OwnLook from './OwnLook.svelte'

  let { book }: { book: Book } = $props()

  /** 夜のテーマは全部の本で共通。昼のテーマは、本ごとに覚える設定に従う */
  function choose(id: string) {
    if (prefs.night) prefs.update({ nightTheme: id })
    else prefs.change(book, 'theme', { theme: id })
  }
</script>

{#if prefs.now.autoNight}<p>{prefs.night ? '夜のテーマ' : '昼のテーマ'}</p>{/if}
<div class="themes" role="group" aria-label="テーマ">
  {#each THEMES as t}
    {const on = $derived(t.id === reader.look.theme)}
    <button class={{ on }} aria-pressed={on} onclick={() => choose(t.id)}>
      <span class="page" style:background={t.bg} style:color={t.fg} aria-hidden="true">夜の灯り<br />本をひらく</span>
      {t.label}
    </button>
  {/each}
</div>
<div class="line">
  <Check label="ダークモードのときは夜のテーマにする" checked={prefs.now.autoNight} onchange={(autoNight) => prefs.update({ autoNight })} />
</div>
{#if !prefs.night}<OwnLook {book} keys={['theme']} />{/if}

<style>
  p {
    padding-top: 4px;
    text-align: center;
    font-size: 12px;
    color: var(--muted);
  }
  .themes {
    display: grid;
    grid-template-columns: repeat(5, 1fr);
    padding: 8px 0 12px;
  }
  button {
    display: grid;
    justify-items: center;
    gap: 5px;
    padding: 6px 0;
    border-radius: 8px;
    font-size: 12px;
  }
  button:hover {
    background-color: rgb(var(--tint) / 0.05);
  }
  .on {
    color: var(--lamp-ink);
  }
  /* 小さな縦書きのページ */
  .page {
    width: 50px;
    height: 70px;
    padding: 5px 7px;
    border-radius: 2px;
    box-shadow: 0 0 0 1px var(--line);
    writing-mode: vertical-rl;
    font-size: 10px;
    line-height: 15px;
    letter-spacing: 1px;
  }
  .on .page {
    box-shadow: 0 0 0 2px var(--lamp-ink);
  }
  .line {
    margin: 0 -16px;
    padding: 4px 0;
    border-top: 1px solid var(--hair);
  }
</style>
