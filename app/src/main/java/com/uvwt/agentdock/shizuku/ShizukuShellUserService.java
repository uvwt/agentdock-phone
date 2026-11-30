package com.uvwt.agentdock.shizuku;

import android.content.Context;
import android.os.Bundle;

import androidx.annotation.Keep;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Shizuku UserService process boundary.
 *
 * Keep this class deliberately Java-only and dependency-light. The remote app_process instance
 * should not need Compose/coroutines/Kotlin runtime semantics just to expose the stable AIDL shell
 * primitive. AgentDock still accepts command + argv only; it never inserts an implicit sh -c.
 */
public final class ShizukuShellUserService extends IShizukuShellService.Stub {

    public static final String KEY_EXIT_CODE = "exit_code";
    public static final String KEY_STDOUT = "stdout";
    public static final String KEY_STDERR = "stderr";
    public static final String KEY_TIMED_OUT = "timed_out";
    public static final String KEY_STDOUT_TRUNCATED = "stdout_truncated";
    public static final String KEY_STDERR_TRUNCATED = "stderr_truncated";

    private static final long PROCESS_STOP_GRACE_MS = 250L;

    private final Map<String, Process> running = new ConcurrentHashMap<>();
    private final Set<String> cancelled = ConcurrentHashMap.newKeySet();
    private final ExecutorService outputExecutor = Executors.newCachedThreadPool();

    public ShizukuShellUserService() {
    }

    /**
     * Shizuku API v13 prefers this constructor when available.
     * Keep prevents shrinkers from deleting it in future release builds.
     */
    @Keep
    public ShizukuShellUserService(Context context) {
    }

    @Override
    public Bundle execute(
            String requestId,
            String command,
            String[] args,
            int timeoutMs,
            int maxOutputBytes
    ) {
        if (cancelled.remove(requestId)) {
            return cancelledResult();
        }

        List<String> argv = new ArrayList<>(args.length + 1);
        argv.add(command);
        for (String arg : args) {
            argv.add(arg);
        }

        final Process process;
        try {
            process = new ProcessBuilder(argv).start();
        } catch (IOException error) {
            return resultBundle(
                    127,
                    "",
                    error.getMessage() == null ? "" : error.getMessage(),
                    false,
                    false,
                    false
            );
        }

        try {
            process.getOutputStream().close();
        } catch (IOException ignored) {
        }

        Process previous = running.putIfAbsent(requestId, process);
        if (previous != null) {
            process.destroyForcibly();
            throw new IllegalStateException("duplicate shell request_id");
        }

        boolean wasCancelled = cancelled.contains(requestId);
        if (wasCancelled) {
            process.destroyForcibly();
        }

        Future<CapturedOutput> stdoutFuture =
                outputExecutor.submit(() -> capture(process.getInputStream(), maxOutputBytes));
        Future<CapturedOutput> stderrFuture =
                outputExecutor.submit(() -> capture(process.getErrorStream(), maxOutputBytes));

        try {
            boolean completed = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            if (!completed) {
                process.destroy();
                if (!process.waitFor(PROCESS_STOP_GRACE_MS, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly();
                    process.waitFor();
                }
            }

            wasCancelled = wasCancelled || cancelled.contains(requestId);
            CapturedOutput stdout = stdoutFuture.get();
            CapturedOutput stderr = stderrFuture.get();

            if (wasCancelled) {
                return cancelledResult();
            }

            IOException outputError = stdout.error != null ? stdout.error : stderr.error;
            if (completed && outputError != null) {
                throw new IllegalStateException(
                        outputError.getMessage() == null
                                ? "failed to capture shell output"
                                : outputError.getMessage(),
                        outputError
                );
            }

            return resultBundle(
                    completed ? process.exitValue() : -1,
                    stdout.text,
                    stderr.text,
                    !completed,
                    stdout.truncated,
                    stderr.truncated
            );
        } catch (InterruptedException error) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            return cancelledResult();
        } catch (ExecutionException error) {
            process.destroyForcibly();
            Throwable cause = error.getCause();
            throw new IllegalStateException(
                    cause == null || cause.getMessage() == null
                            ? "failed to capture shell output"
                            : cause.getMessage(),
                    cause
            );
        } finally {
            running.remove(requestId, process);
            cancelled.remove(requestId);
        }
    }

    @Override
    public void cancel(String requestId) {
        cancelled.add(requestId);
        Process process = running.get(requestId);
        if (process != null) {
            process.destroyForcibly();
        }
    }

    @Override
    public void destroy() {
        for (Process process : running.values()) {
            process.destroyForcibly();
        }
        running.clear();
        outputExecutor.shutdownNow();
        System.exit(0);
    }

    private static CapturedOutput capture(InputStream stream, int limit) {
        ByteArrayOutputStream output = new ByteArrayOutputStream(Math.min(limit, 8 * 1024));
        boolean truncated = false;
        IOException readError = null;
        byte[] buffer = new byte[8 * 1024];

        try {
            while (true) {
                int read = stream.read(buffer);
                if (read < 0) {
                    break;
                }

                int remaining = limit - output.size();
                if (remaining > 0) {
                    output.write(buffer, 0, Math.min(read, remaining));
                }
                if (read > remaining) {
                    // 达到输出上限后仍继续 drain，避免子进程因 pipe 写满而卡死。
                    truncated = true;
                }
            }
        } catch (IOException error) {
            // timeout/cancel 会主动销毁远端进程，此时 Shizuku 的 PFD reader 可能以
            // read interrupted 结束。保留已读取内容，由 execute 根据结束原因决定是否报错。
            readError = error;
        } finally {
            try {
                stream.close();
            } catch (IOException ignored) {
            }
        }

        return new CapturedOutput(
                new String(output.toByteArray(), StandardCharsets.UTF_8),
                truncated,
                readError
        );
    }

    private static Bundle cancelledResult() {
        return resultBundle(-1, "", "", false, false, false);
    }

    private static Bundle resultBundle(
            int exitCode,
            String stdout,
            String stderr,
            boolean timedOut,
            boolean stdoutTruncated,
            boolean stderrTruncated
    ) {
        Bundle bundle = new Bundle();
        bundle.putInt(KEY_EXIT_CODE, exitCode);
        bundle.putString(KEY_STDOUT, stdout);
        bundle.putString(KEY_STDERR, stderr);
        bundle.putBoolean(KEY_TIMED_OUT, timedOut);
        bundle.putBoolean(KEY_STDOUT_TRUNCATED, stdoutTruncated);
        bundle.putBoolean(KEY_STDERR_TRUNCATED, stderrTruncated);
        return bundle;
    }

    private static final class CapturedOutput {
        final String text;
        final boolean truncated;
        final IOException error;

        CapturedOutput(String text, boolean truncated, IOException error) {
            this.text = text;
            this.truncated = truncated;
            this.error = error;
        }
    }
}
