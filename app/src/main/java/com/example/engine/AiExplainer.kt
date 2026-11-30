package com.example.engine

interface AiExplainer {
    suspend fun explain(rawLog: String): String?
}

class NoOpAiExplainer : AiExplainer {
    override suspend fun explain(rawLog: String): String? = null
}
