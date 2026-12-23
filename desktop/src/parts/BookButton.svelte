<script lang="ts">
  import type { Book } from '../lib/api'
  import { drag } from '../lib/drag.svelte'
  import { drive } from '../lib/drive.svelte'
  import { prefs } from '../lib/prefs.svelte'
  import { shelf } from '../lib/shelf.svelte'
  import Cover from './Cover.svelte'
  import Icon from './Icon.svelte'

  let { book, height, maxWidth }: { book: Book; height: number; maxWidth?: number } = $props()

  const picking = $derived(shelf.picked.size > 0)
  const picked = $derived(shelf.picked.has(book.id))

  function click(e: MouseEvent) {
    if (picking || e.ctrlKey) shelf.pick([book.id])
    else if (prefs.now.tapOpensBook) drive.read(book)
    else shelf.selected = shelf.selected === book.id ? null : book.id
  }
</script>

<!-- 押す：詳細（設定により、すぐ開く）。Ctrl を押しながら・長押し：選ぶ。右クリック：本の操作。引く：動かす -->
<button
  class={['book', { open: shelf.selected === book.id, picked, held: drag.book?.id === book.id }]}
  data-book={book.id}
  title={book.title}
  aria-label={book.title}
  aria-pressed={picking ? picked : undefined}
  onclick={click}
  oncontextmenu={(e) => shelf.openMenu(e, shelf.bookMenu(book))}
  onpointerdown={(e) => drag.press(e, book)}
>
  <Cover {book} {height} {maxWidth} />
  {#if picking}
    <span class={['mark', { on: picked }]}>{#if picked}<Icon name="check" size={16} />{/if}</span>
  {/if}
</button>

<style>
  .book {
    position: relative;
    flex: none;
    border-radius: 3px;
    touch-action: none;
  }
  .book:hover:not(:active) {
    translate: 0 -3px;
  }
  .book {
    transition:
      translate 0.16s var(--out),
      scale 0.16s var(--out);
  }
  .open,
  .picked {
    outline: 2px solid var(--lamp);
    outline-offset: 2px;
  }
  .picked :global(.cover) {
    filter: brightness(0.75);
  }
  .held {
    opacity: 0.3;
  }
  .mark {
    position: absolute;
    top: 5px;
    right: 5px;
    width: 22px;
    height: 22px;
    border-radius: 11px;
    display: grid;
    place-items: center;
    border: 1.5px solid rgb(255 255 255 / 0.9);
    background: rgb(0 0 0 / 0.35);
  }
  .mark.on {
    background: var(--lamp);
    border-color: var(--lamp);
    color: var(--on-lamp);
  }
</style>
