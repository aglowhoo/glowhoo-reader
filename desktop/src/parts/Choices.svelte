<script lang="ts" generics="T extends string | number">
  import type { Snippet } from 'svelte'

  /** 同じ幅で並べた選択肢。選んでいるものの下の線は、選び直すと隣へ滑る */
  let { label, options, selected, onselect, children }: {
    label: string
    options: { value: T; label: string }[]
    selected: T
    onselect: (value: T) => void
    children?: Snippet<[T]>
  } = $props()

  const at = $derived(options.findIndex((o) => o.value === selected))
</script>

<div class="choices" role="group" aria-label={label} style:--n={options.length} style:--at={at}>
  {#each options as o}
    <button type="button" class={{ on: o.value === selected }} title={children && o.label} aria-label="{label} {o.label}" aria-pressed={o.value === selected} onclick={() => onselect(o.value)}>
      {#if children}{@render children(o.value)}{:else}{o.label}{/if}
    </button>
  {/each}
</div>

<style>
  .choices {
    position: relative;
    display: grid;
    grid-template-columns: repeat(var(--n), 1fr);
  }
  .choices::after {
    content: '';
    position: absolute;
    left: calc(100% / var(--n) * 0.15);
    bottom: 0;
    width: calc(100% / var(--n) * 0.7);
    height: 2px;
    background: var(--lamp-ink);
    /* 動く長さは、線の幅（1つ分の7割）に対する割合で表す */
    translate: calc(var(--at) * 100% / 0.7) 0;
    transition: translate 0.2s var(--out);
  }
  button {
    display: grid;
    place-items: center;
    min-height: 44px;
    border-radius: 8px;
    font-size: 15px;
    color: var(--muted);
  }
  button:hover {
    background-color: rgb(var(--tint) / 0.05);
  }
  .on {
    color: var(--lamp-ink);
  }
</style>
