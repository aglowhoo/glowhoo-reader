<script lang="ts">
  import { wood } from '../lib/wood.svelte'

  /** 本棚の木目の札。入っている本の背を3冊まで。lit なら真ん中の本が灯り色 */
  let { kind, count, lit = false }: { kind: number; count: number; lit?: boolean } = $props()
</script>

<span class="chip" style:background-image={wood('chip', kind)}>
  {#each [20, 25, 17].slice(0, count) as height, i}
    <i style:height="{height}px" class={{ lit: lit && i === Math.min(1, count - 1) }}></i>
  {/each}
</span>

<style>
  .chip {
    flex: none;
    width: 26px;
    height: 36px;
    display: flex;
    align-items: flex-end;
    justify-content: center;
    gap: 1px;
    padding-bottom: 3px;
    border-radius: 3px;
    background: #5a311c;
    box-shadow: 0 1px 3px rgb(0 0 0 / 0.4);
  }
  i {
    width: 5px;
    border-radius: 1px 1px 0 0;
    background: #cfc5b1;
  }
  .lit {
    background: var(--lamp);
  }
</style>
