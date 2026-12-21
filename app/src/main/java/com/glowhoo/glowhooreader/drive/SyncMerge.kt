package com.glowhoo.glowhooreader.drive

import com.glowhoo.glowhooreader.data.Book
import com.glowhoo.glowhooreader.data.LibraryState
import com.glowhoo.glowhooreader.data.Shelf
import com.glowhoo.glowhooreader.data.UNSORTED

/** 同期ファイルから読んだもの（ドライブの本だけ） */
internal class Remote(
    val layoutUpdatedAt: Long,
    val shelves: List<Shelf>,
    val books: List<Book>,
    val tombstones: Map<String, Long>,
)

/**
 * 手元の本棚と、同期ファイルの本棚を合わせる（決まりは SyncManager の説明のとおり）。
 * 読み書きはせず、2つから1つを作るだけ
 */
internal object SyncMerge {
    /**
     * firstTime：この端末が、この同期ファイルとまだ合わせたことがない。
     * hidden：隠しフォルダにある本のファイル id（つながり先が違うときに、どちらを残すかを決める）
     */
    fun merge(local: LibraryState, r: Remote, firstTime: Boolean, hidden: Set<String>, now: Long): LibraryState {
        val tomb = HashMap(local.tombstones)
        for ((k, v) in r.tombstones) tomb[k] = maxOf(v, tomb[k] ?: v)

        val remoteBooks = r.books.associateBy { it.id }
        // 初めてつないだ端末では、手元の本棚のほうが新しくても、ドライブの本棚を消さずに後ろへ足す
        val join = firstTime && local.books.none { it.id in remoteBooks } &&
            local.shelves.none { l -> r.shelves.any { it.id == l.id } }
        val useRemote = !join && r.layoutUpdatedAt > local.layoutUpdatedAt
        val shelves = if (join) r.shelves + local.shelves else if (useRemote) r.shelves else local.shelves
        val layoutAt = maxOf(r.layoutUpdatedAt, local.layoutUpdatedAt)

        // 並びは NaN にしておくと、Library が段の左端に置く
        fun Book.toInbox() = copy(rowId = UNSORTED, pos = Double.NaN)

        // 本棚から外したドライブの本は、外したあとに加え直していなければ、どの端末からも外す
        // （本の id はドライブのファイルから決まるので、加え直した本は前と同じ id になる）
        fun removed(b: Book, other: Book?) = !alive(tomb, "k:${b.id}", maxOf(b.addedAt, other?.addedAt ?: 0))
        val sameLayout = r.layoutUpdatedAt == local.layoutUpdatedAt
        val mine = local.books.filter { !it.isDrive || !removed(it, remoteBooks[it.id]) }.map { l ->
            val rb = remoteBooks[l.id]
            when {
                !l.isDrive -> l
                // 構成が同じ時刻なら、後から加え直したほうの置き場所にする
                rb != null -> mergeBook(l, rb, useRemote || (sameLayout && rb.addedAt > l.addedAt), hidden, tomb)
                useRemote -> l.toInbox()
                else -> l
            }
        }
        val myIds = local.books.map { it.id }.toSet()
        val theirs = r.books.filter { it.id !in myIds && !removed(it, null) }.map { b ->
            val n = b.copy(
                downloaded = false,
                hasCover = false,
                bookmarks = b.bookmarks.filter { alive(tomb, "b:${it.id}", it.createdAt) },
                marks = b.marks.filter { alive(tomb, "m:${it.id}", it.updatedAt) },
            )
            // 構成を変えていない（同じ時刻の）端末どうしなら、届いた置き場所をそのまま使える
            if (join || useRemote || sameLayout) n else n.toInbox()
        }

        val rowIds = (shelves.flatMap { s -> s.rows.map { it.id } } + UNSORTED).toSet()
        return local.copy(
            shelves = shelves,
            // 残したほうの構成にない段に置いていた本（端末から取り込んだ本など）は「未分類」へ
            books = (mine + theirs).map { if (it.rowId in rowIds) it else it.toInbox() },
            currentShelfId = if (shelves.any { it.id == local.currentShelfId }) local.currentShelfId else UNSORTED,
            layoutUpdatedAt = if (join && local.shelves.isNotEmpty()) maxOf(now, layoutAt + 1) else layoutAt,
            tombstones = tomb,
        )
    }

    private fun alive(tomb: Map<String, Long>, key: String, time: Long) = (tomb[key] ?: Long.MIN_VALUE) < time

    private fun mergeBook(l: Book, r: Book, remotePlace: Boolean, hidden: Set<String>, tomb: Map<String, Long>): Book {
        var b = l.copy(addedAt = maxOf(l.addedAt, r.addedAt))
        if (remotePlace) b = b.copy(rowId = r.rowId, pos = r.pos)
        if (r.lastReadAt > l.lastReadAt) b = b.copy(location = r.location, progress = r.progress, lastReadAt = r.lastReadAt)
        // ほかの端末で隠しフォルダへの移し替えが済んでいたら、写したほうのファイルにつなぐ
        if (l.driveId.isEmpty() || (r.driveId in hidden && l.driveId !in hidden)) b = b.copy(driveId = r.driveId)
        val bookmarks = (l.bookmarks + r.bookmarks.filter { rb -> l.bookmarks.none { it.id == rb.id } })
            .filter { alive(tomb, "b:${it.id}", it.createdAt) }
        val marks = (l.marks + r.marks).groupBy { it.id }.values.map { same -> same.maxBy { it.updatedAt } }
            .filter { alive(tomb, "m:${it.id}", it.updatedAt) }
            .sortedBy { it.createdAt }
        return b.copy(bookmarks = bookmarks, marks = marks)
    }
}
