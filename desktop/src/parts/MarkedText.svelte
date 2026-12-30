<script lang="ts">
  import type { Mark } from '../lib/api'
  import { colorOf } from '../lib/marks'

  /** マークした文を、付けたとおりの見た目で出す。paper なら紙の上（下線は濃い色） */
  let { mark, paper = false }: { mark: Pick<Mark, 'text' | 'style' | 'color'>; paper?: boolean } = $props()

  const color = $derived(colorOf(mark))
</script>

<span class={{ underline: mark.style === 'underline', paper }} style:--fill={color.fill} style:--ink={color.line}>{mark.text}</span>

<style>
  span {
    background: var(--fill);
    color: #2a2214;
    box-decoration-break: clone;
  }
  .underline {
    background: none;
    color: inherit;
    text-decoration: underline 2px var(--fill);
    text-underline-offset: 4px;
    text-decoration-skip-ink: none;
  }
  .underline.paper,
  :global(:root[data-theme='light']) .underline {
    text-decoration-color: var(--ink);
  }
</style>
