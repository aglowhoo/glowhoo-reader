<script lang="ts">
  import { fade } from 'svelte/transition'
  import { UNSORTED } from '../lib/api'
  import { shelf } from '../lib/shelf.svelte'
  import { wood } from '../lib/wood.svelte'
  import Grid from './Grid.svelte'
  import RowStrip from './RowStrip.svelte'
  import TopBar from './TopBar.svelte'

  const searching = $derived(!!shelf.query?.trim())
</script>

<main>
  {#if shelf.grid}
    <div class="page night thin" data-scroll in:fade={{ duration: 220 }}>
      {#if shelf.grid.books.length || shelf.openRow !== null}
        <Grid row={shelf.grid.row} books={shelf.grid.books} />
      {:else if shelf.view && !shelf.view.books.length}
        {@render start()}
      {:else}
        <div class="guide"><h2>未分類の本はありません</h2></div>
      {/if}
    </div>
  {:else}
    <div class="wall" style:background-image={wood('wall', shelf.shelf?.wood ?? 0)}></div>
    <div class="page wooden thin" data-scroll>
      {#if !searching && !shelf.books.length}
        {@render start()}
      {:else if !searching && !shelf.rows.length && shelf.shelf?.id !== UNSORTED}
        <div class="guide">
          <h2>この本棚には段がありません</h2>
          <button class="go" onclick={shelf.addRow}>段を追加</button>
        </div>
      {/if}
      {#each shelf.rows as { row, books }, i (row.id)}
        <RowStrip {row} {books} index={i} />
      {/each}
    </div>
  {/if}
  <TopBar />
</main>

{#snippet start()}
  <div class="guide">
    <h2>まだ本がありません</h2>
    <p>EPUBファイルを取り込むと、ここに並びます。</p>
    <button class="go" onclick={() => shelf.chooseFiles()}>本を取り込む</button>
  </div>
{/snippet}

<style>
  main {
    position: relative;
    flex: 1;
    min-width: 0;
    overflow: hidden;
  }
  .wall {
    position: absolute;
    inset: 0;
    background: #5a311c;
    background-size: 100% 100%;
  }
  .wall::before,
  .wall::after {
    content: '';
    position: absolute;
    inset: 0;
  }
  .wall::before {
    background: linear-gradient(90deg, rgb(0 0 0 / 0.35), transparent 6%, transparent 94%, rgb(0 0 0 / 0.35));
  }
  .wall::after {
    background: radial-gradient(circle 1500px at 15% 0, rgb(240 181 74 / calc(0.36 * var(--glow))), rgb(240 181 74 / calc(0.12 * var(--glow))) 40%, transparent);
  }
  .page {
    position: absolute;
    inset: 0;
    padding-top: 56px;
    overflow-y: auto;
  }
  /* 木の上の案内の文と、キーボードの枠は、どちらの色でも同じ */
  .wooden {
    scrollbar-color: #94603a transparent;
    color: var(--on-wood);
  }
  .wooden :global(:focus-visible) {
    outline-color: var(--lamp);
  }
  .night {
    background: var(--grid);
  }
  .guide {
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 16px;
    padding: 72px 32px 48px;
    text-align: center;
  }
  h2 {
    font-size: 17px;
    font-weight: 600;
  }
  p {
    margin-top: -8px;
  }
</style>
