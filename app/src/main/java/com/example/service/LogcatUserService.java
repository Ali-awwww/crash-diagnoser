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
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class LogcatUserService extends ILogcatService.Stub {
    private static final String TAG = "LogcatUserService";
    private final Context context;
    private final AtomicBoolean isRunning = new AtomicBoolean(false);
    private Process logcatProcess;
    private ExecutorService executorService;
    private final RemoteCallbackList<ILogLinesCallback> callbacks = new RemoteCallbackList<>();

    public LogcatUserService(Context context) {
        this.context = context;
        Log.d(TAG, "LogcatUserService created");
    }

    @Override
    public void startStreaming() {
        if (isRunning.getAndSet(true)) {
            return;
        }
        Log.d(TAG, "Starting logcat streaming");
        executorService = Executors.newSingleThreadExecutor();
        executorService.execute(() -> {
            try {
                logcatProcess = Runtime.getRuntime().exec(new String[]{"logcat", "-v", "threadtime"});
                BufferedReader reader = new BufferedReader(new InputStreamReader(logcatProcess.getInputStream()));
                String line;
                List<String> batch = new ArrayList<>(50);
                while (isRunning.get() && (line = reader.readLine()) != null) {
                    batch.add(line);
                    if (batch.size() >= 50) {
                        dispatchBatch(new ArrayList<>(batch));
                        batch.clear();
                    }
                }
                if (!batch.isEmpty() && isRunning.get()) {
                    dispatchBatch(new ArrayList<>(batch));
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
        ExecutorService exec = Executors.newSingleThreadExecutor();
        exec.execute(() -> {
            try {
                Process proc = Runtime.getRuntime().exec(new String[]{"logcat", "-d", "-v", "threadtime", "-t", "5m"});
                BufferedReader reader = new BufferedReader(new InputStreamReader(proc.getInputStream()));
                String line;
                List<String> batch = new ArrayList<>(50);
                while ((line = reader.readLine()) != null) {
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
            }
        });
    }

    private synchronized void stopStreamingInternal() {
        isRunning.set(false);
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
