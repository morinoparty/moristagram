/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.client;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * ほかのスレッドから結果を渡すときに、Minecraft のタスクのキュー (Minecraft.execute) を一度通してから渡す。
 *
 * <p>同じスレッドが先にキューへ積んだ処理の後に届く。F2 では、バニラの「保存しました」のメッセージの後に、
 * 投稿のボタンが出る。
 *
 * <p>キューの処理は切断するときに捨てられる (Minecraft.dropAllTasks)。そのため、まだ届いていない結果を
 * {@link #flush} でキューを通さずに渡せるようにする。どちらの道を通っても、結果は 1 回だけ届く。
 */
final class TaskQueueHop {
    private final Executor queue;
    private final Consumer<Runnable> sink;
    private final Queue<Entry> pending = new ConcurrentLinkedQueue<>();

    /**
     * @param queue Minecraft のタスクのキュー
     * @param sink 結果を受け取る先。どのスレッドから呼ばれてもよいこと
     */
    TaskQueueHop(Executor queue, Consumer<Runnable> sink) {
        this.queue = queue;
        this.sink = sink;
    }

    /** どのスレッドからも呼べる。 */
    void send(Runnable result) {
        Entry entry = new Entry(result);
        pending.add(entry);
        queue.execute(() -> deliver(entry));
    }

    /** まだ届いていない結果を、送った順に渡す。キューが捨てられた後 (切断の後) に呼ぶ。 */
    void flush() {
        for (Entry entry : pending) {
            deliver(entry);
        }
    }

    private void deliver(Entry entry) {
        if (entry.delivered.compareAndSet(false, true)) {
            pending.remove(entry);
            sink.accept(entry.result);
        }
    }

    private static final class Entry {
        private final Runnable result;
        private final AtomicBoolean delivered = new AtomicBoolean();

        private Entry(Runnable result) {
            this.result = result;
        }
    }
}
