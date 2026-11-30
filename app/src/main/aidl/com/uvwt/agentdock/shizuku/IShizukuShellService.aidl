package com.uvwt.agentdock.shizuku;

import android.os.Bundle;

interface IShizukuShellService {
    Bundle execute(
        String requestId,
        String command,
        in String[] args,
        int timeoutMs,
        int maxOutputBytes
    ) = 1;

    void cancel(String requestId) = 2;

    // Shizuku UserService 约定的保留销毁事务号。
    void destroy() = 16777114;
}
