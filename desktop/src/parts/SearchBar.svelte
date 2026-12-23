<script lang="ts">
  import { reader } from '../lib/reader.svelte'
  import { rise } from '../lib/motion'
  import Icon from './Icon.svelte'

  // 縦書きは左が先へ進む向きなので、並びも本の向きに合わせる
  const steps = $derived(reader.vertical ? ([1, -1] as const) : ([-1, 1] as const))
</script>

<!-- 検索の結果から本文に移ったあとに出す、前と次の結果へ移るバー -->
<div class="bar grain" role="group" aria-label="検索結果" in:rise out:rise>
  <button class="icon" title="検索結果の一覧" aria-label="検索結果の一覧" onclick={() => reader.openSearch()}><Icon name="search" /></button>
  <span class="cut">「{reader.query}」 {reader.hit + 1}/{reader.hits.length}</span>
  {#each steps as d}
    <button class="icon step" disabled={!reader.hits[reader.hit + d]} onclick={() => reader.stepHit(d)}>{d > 0 ? '次' : '前'}</button>
  {/each}
  <button class="icon" title="検索を終える" aria-label="検索を終える" onclick={() => reader.endSearch()}><Icon name="close" /></button>
</div>

<style>
  .bar {
    position: absolute;
    left: 50%;
    /* 本文の下の余白に収めて、行の終わりの字を隠さない */
    bottom: 5px;
    display: flex;
    align-items: center;
    width: 440px;
    margin-left: -220px;
    padding: 2px 8px;
    border-radius: 20px;
    background-color: rgb(20 27 43 / 0.92);
    color: var(--paper);
    box-shadow: 0 4px 16px rgb(0 0 0 / 0.3);
  }
  span {
    flex: 1;
    min-width: 0;
  }
  .bar .icon {
    height: 36px;
    border-radius: 18px;
  }
  .step {
    font-weight: 700;
  }
</style>
