package org.quietcampus.desktop;

/** 单次检查的本地计数。无法读取时宿主应异常完成，不得用零代替未知。 */
public record WorkspaceHealth(long encryptedBytes, int sourceCount, int taskCount, int pendingActions) {
    public WorkspaceHealth {
        if (encryptedBytes < 0 || sourceCount < 0 || taskCount < 0 || pendingActions < 0) {
            throw new IllegalArgumentException("Invalid workspace counters");
        }
    }
}
