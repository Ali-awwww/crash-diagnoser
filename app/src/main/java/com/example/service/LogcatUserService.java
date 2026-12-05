package com.example.service;

import android.content.Context;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.util.Log;

import com.example.service.ILogcatService;
import com.example.service.ILogLinesCallback;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class LogcatUserService extends ILogcatService.Stub {
    private static final String TAG = "LogcatUserService";
    private final Context context;
    private final AtomicBoolean isRunning = new AtomicBoolean(false);
    private Process logcatProcess;
    private ScheduledExecutorService executorService;
    private ScheduledExecutorService pidCheckerService;
    private String targetPackage = null;
    private final Set<String> activePids = new HashSet<>();
    // The line filter (LogcatLineFilter, pure Java): one shared filter
    // for the live stream and the 5-minute scan, including the ANR
    // follow-through window (E2, v1.0.7).
    private final LogcatLineFilter lineFilter = new LogcatLineFilter();
    private final RemoteCallbackList<ILogLinesCallback> callbacks = new RemoteCallbackList<>();
    private final List<String> liveBatch = new ArrayList<>();
    private ScheduledExecutorService flushService;

    public LogcatUserService(Context context) {
        this.context = context;
        Log.d(TAG, "LogcatUserService created");
    }

    @Override
    public synchronized void setTargetPackage(String packageName) {
        this.targetPackage = packageName;
        lineFilter.setTargetPackage(packageName);
        // 441 (v1.0.10): this method is synchronized on `this`, but
        // the live-stream and scan threads read activePids under
        // `synchronized (activePids)` — two different locks on the
        // same HashSet, and HashSet is not thread-safe: a clear()
        // racing a contains() could throw ConcurrentModification-
        // Exception or corrupt the set inside the user service.
        // The clear now uses the SAME lock as every reader (and as
        // updatePids below). The method-level `synchronized` stays:
        // it serializes retargets against each other.
        synchronized (activePids) {
            activePids.clear();
        }
        if (packageName != null && !packageName.isEmpty()) {
            updatePids();
        }
    }

    private void updatePids() {
        if (targetPackage == null || targetPackage.isEmpty()) return;
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"pidof", targetPackage});
            BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line = reader.readLine();
            if (line != null) {
                String[] pids = line.trim().split("\\s+");
                synchronized (activePids) {
                    activePids.clear();
                    for (String pid : pids) {
                        if (!pid.isEmpty()) {
                            activePids.add(pid);
                        }
                    }
                }
            }
            p.destroy();
        } catch (Exception e) {
            Log.e(TAG, "Error fetching pids for " + targetPackage, e);
        }
    }

    @Override
    public void startStreaming() {
        if (isRunning.getAndSet(true)) {
            return;
        }
        Log.d(TAG, "Starting logcat streaming with PID filtering for: " + targetPackage);

        pidCheckerService = Executors.newSingleThreadScheduledExecutor();
        pidCheckerService.scheduleAtFixedRate(this::updatePids, 0, 2, TimeUnit.SECONDS);

        // Flush partial batches every second: a short-lived app may produce
        // fewer than 50 lines, which would otherwise sit in the buffer forever
        // and never reach the app (no logs, no crashes recorded).
        flushService = Executors.newSingleThreadScheduledExecutor();
        flushService.scheduleAtFixedRate(() -> {
            List<String> toSend = null;
            synchronized (liveBatch) {
                if (!liveBatch.isEmpty()) {
                    toSend = new ArrayList<>(liveBatch);
                    liveBatch.clear();
                }
            }
            if (toSend != null) {
                dispatchBatch(toSend);
            }
        }, 1, 1, TimeUnit.SECONDS);

        executorService = Executors.newSingleThreadScheduledExecutor();
        executorService.execute(() -> {
            try {
                logcatProcess = Runtime.getRuntime().exec(new String[]{"logcat", "-v", "threadtime"});
                BufferedReader reader = new BufferedReader(new InputStreamReader(logcatProcess.getInputStream()));
                String line;
                while (isRunning.get() && (line = reader.readLine()) != null) {
                    // One shared filter (see LogcatLineFilter): pid match,
                    // package text in the line, or the ANR follow-through
                    // window. activePids is read under its own lock
                    // because updatePids() mutates it every 2 seconds.
                    synchronized (activePids) {
                        if (!lineFilter.accept(line, activePids)) {
                            continue;
                        }
                    }
                    synchronized (liveBatch) {
                        liveBatch.add(line);
                        if (liveBatch.size() >= 50) {
                            dispatchBatch(new ArrayList<>(liveBatch));
                            liveBatch.clear();
                        }
                    }
                }
                synchronized (liveBatch) {
                    if (!liveBatch.isEmpty() && isRunning.get()) {
                        dispatchBatch(new ArrayList<>(liveBatch));
                        liveBatch.clear();
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "Error reading logcat", e);
            } finally {
                stopStreamingInternal();
            }
        });
    }

    @Override
    public void stopStreaming() {
        stopStreamingInternal();
    }

    @Override
    public void scanLast5Mins() {
        updatePids();
        ScheduledExecutorService exec = Executors.newSingleThreadScheduledExecutor();
        exec.execute(() -> {
            try {
                Process proc = Runtime.getRuntime().exec(new String[]{"logcat", "-d", "-v", "threadtime", "-t", "5m"});
                BufferedReader reader = new BufferedReader(new InputStreamReader(proc.getInputStream()));
                String line;
                List<String> batch = new ArrayList<>(50);
                while ((line = reader.readLine()) != null) {
                    // Same shared filter as the live stream.
                    synchronized (activePids) {
                        if (!lineFilter.accept(line, activePids)) {
                            continue;
                        }
                    }
                    batch.add(line);
                    if (batch.size() >= 50) {
                        dispatchBatch(new ArrayList<>(batch));
                        batch.clear();
                    }
                }
                if (!batch.isEmpty()) {
                    dispatchBatch(new ArrayList<>(batch));
                }
                proc.destroy();
            } catch (Exception e) {
                Log.e(TAG, "Error scanning last 5 mins in userService", e);
            } finally {
                exec.shutdown();
            }
        });
    }

    private synchronized void stopStreamingInternal() {
        isRunning.set(false);
        if (flushService != null) {
            flushService.shutdownNow();
            flushService = null;
        }
        if (pidCheckerService != null) {
            pidCheckerService.shutdownNow();
            pidCheckerService = null;
        }
        if (logcatProcess != null) {
            logcatProcess.destroy();
            logcatProcess = null;
        }
        if (executorService != null) {
            executorService.shutdownNow();
            executorService = null;
        }
        Log.d(TAG, "Logcat streaming stopped");
    }

    @Override
    public void destroy() {
        stopStreamingInternal();
        callbacks.kill();
        System.exit(0);
    }

    @Override
    public void registerCallback(ILogLinesCallback callback) throws RemoteException {
        if (callback != null) {
            callbacks.register(callback);
        }
    }

    @Override
    public void unregisterCallback(ILogLinesCallback callback) throws RemoteException {
        if (callback != null) {
            callbacks.unregister(callback);
        }
    }

    private void dispatchBatch(List<String> lines) {
        int n = callbacks.beginBroadcast();
        for (int i = 0; i < n; i++) {
            try {
                callbacks.getBroadcastItem(i).onLines(lines);
            } catch (RemoteException e) {
                Log.e(TAG, "Failed to dispatch lines callback", e);
            }
        }
        callbacks.finishBroadcast();
    }
}
