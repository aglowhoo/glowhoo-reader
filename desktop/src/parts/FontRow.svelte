<script lang="ts">
  import { familyOf, type FontChoice } from '../lib/prefs.svelte'
  import Icon from './Icon.svelte'

  /** フォントの1行。onclick があれば選べ、ondelete があれば消せる */
  let { font, on = false, onclick, ondelete }: { font: FontChoice; on?: boolean; onclick?: () => void; ondelete?: () => void } = $props()
</script>

<div class={{ on }}>
  {#if onclick}<button class="font" aria-pressed={on} {onclick}>{@render sample()}</button>{:else}<span class="font">{@render sample()}</span>{/if}
  {#if ondelete}<button class="icon" title="フォントを削除" aria-label="「{font.label}」を削除" onclick={ondelete}><Icon name="trash" size={18} /></button>{/if}
</div>

{#snippet sample()}
  <b class="cut" style:font-family={familyOf(font)}>夜更けに、本をひらく。</b>
  <span class="cut name">{font.label}</span>
  <small>{font.note}</small>
{/snippet}

<style>
  div {
    display: flex;
    align-items: center;
    border-left: 3px solid transparent;
  }
  div.on {
    border-color: var(--lamp-ink);
  }
  .font {
    flex: 1;
    min-width: 0;
    padding: 8px 13px;
  }
  button.font:hover {
    background-color: rgb(var(--tint) / 0.05);
  }
  b {
    font-size: 18px;
    font-weight: 400;
  }
  .name {
    font-size: 13px;
    color: var(--muted);
  }
  .on .name {
    color: var(--lamp-ink);
  }
  small {
    display: block;
    font-size: 11px;
    color: var(--muted);
  }
  .icon {
    color: var(--muted);
  }
</style>
