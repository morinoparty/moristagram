/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

package party.morino.moristagram.client;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// Minecraft のタスクのキューと、tick ごとに実行する results を、どちらもリストで置き換える
class TaskQueueHopTest {
    private final List<Runnable> queue = new ArrayList<>();
    private final List<Runnable> results = new ArrayList<>();
    private final List<String> chat = new ArrayList<>();
    private final TaskQueueHop hop = new TaskQueueHop(queue::add, results::add);

    @Test
    @DisplayName("A result reaches the tick only after the task the same thread queued before it")
    void afterQueuedTask() {
        // バニラは、PNG を保存したスレッドから、メッセージをキューに積む
        queue.add(() -> chat.add("saved screenshot"));
        hop.send(() -> chat.add("post buttons"));

        // キューより先に tick が来ても、ボタンはまだ出ない
        runResults();
        assertEquals(List.of(), chat);

        runQueue();
        runResults();
        assertEquals(List.of("saved screenshot", "post buttons"), chat);
    }

    @Test
    @DisplayName("Results dropped with the queue on a disconnection are delivered by flush in the order they were sent")
    void flushAfterDrop() {
        hop.send(() -> chat.add("first"));
        hop.send(() -> chat.add("second"));
        queue.clear();

        hop.flush();
        runResults();
        assertEquals(List.of("first", "second"), chat);
    }

    @Test
    @DisplayName("A result is delivered once when flush runs before the queue")
    void flushThenQueue() {
        hop.send(() -> chat.add("buttons"));
        hop.flush();
        runQueue();
        runResults();
        assertEquals(List.of("buttons"), chat);
    }

    @Test
    @DisplayName("A result is delivered once when the queue runs before flush")
    void queueThenFlush() {
        hop.send(() -> chat.add("buttons"));
        runQueue();
        hop.flush();
        runResults();
        assertEquals(List.of("buttons"), chat);
    }

    @Test
    @DisplayName("Flush passes only the results the queue has not delivered")
    void flushOnlyPending() {
        hop.send(() -> chat.add("delivered"));
        runQueue();
        hop.send(() -> chat.add("dropped"));
        queue.clear();

        hop.flush();
        runResults();
        assertEquals(List.of("delivered", "dropped"), chat);
    }

    @Test
    @DisplayName("On the thread of the queue, the result is delivered at once")
    void sameThread() {
        TaskQueueHop direct = new TaskQueueHop(Runnable::run, results::add);
        direct.send(() -> chat.add("buttons"));
        runResults();
        assertEquals(List.of("buttons"), chat);
    }

    private void runQueue() {
        List<Runnable> tasks = List.copyOf(queue);
        queue.clear();
        tasks.forEach(Runnable::run);
    }

    private void runResults() {
        List<Runnable> tasks = List.copyOf(results);
        results.clear();
        tasks.forEach(Runnable::run);
    }
}
