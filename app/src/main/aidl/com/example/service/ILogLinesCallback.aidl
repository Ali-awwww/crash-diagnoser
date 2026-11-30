package com.example.service;

interface ILogLinesCallback {
    oneway void onLines(in List<String> lines);
}
