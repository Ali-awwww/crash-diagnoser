package com.example.service;

import com.example.service.ILogLinesCallback;

interface ILogcatService {
    void startStreaming();
    void stopStreaming();
    void setTargetPackage(String packageName);
    void scanLast5Mins();
    void destroy();
    void registerCallback(ILogLinesCallback callback);
    void unregisterCallback(ILogLinesCallback callback);
}
