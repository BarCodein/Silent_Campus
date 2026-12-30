package org.quietcampus.desktop;

import org.quietcampus.domain.Task;

import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.function.BiFunction;

/** 宿主提供的本地任务操作，不发起平台同步。apply 返回已保存的任务。 */
public interface TaskCommands extends BiFunction<Task, Task.Status, CompletionStage<Task>> {
    /** 返回当前全部本地任务，每个 ID 一条。读取失败时以异常完成，不能用空集合代替。 */
    CompletionStage<List<Task>> reload();
}
