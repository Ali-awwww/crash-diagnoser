package com.example.service;

import com.example.service.ILogLinesCallback;

interface ILogcatService {
    void startStreaming();
    void stopStreaming();
    void destroy();
    void registerCallback(ILogLinesCallback callback);
    void unregisterCallback(ILogLinesCallback callback);
}
