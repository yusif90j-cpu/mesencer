package com.example.data.remote

import android.util.Log
import com.example.BuildConfig
import com.example.data.model.ChatMessage
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.HarmBlockThreshold
import com.google.firebase.ai.type.HarmCategory
import com.google.firebase.ai.type.PromptBlockedException
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseStoppedException
import com.google.firebase.ai.type.SafetySetting
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout

class DverAiService {

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            safetySettings = KID_SAFE_SETTINGS,
            systemInstruction = content {
                text(DVER_SYSTEM_INSTRUCTION)
            }
        )

    private val primaryModel by lazy {
        // gemini-4-hydrogen defaults to HIGH and rejects MINIMAL with HTTP 400; LOW minimizes latency safely.
        createModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW)
    }

    private val fallbackModel by lazy {
        createModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    /**
     * Streams Дверь's conversational reply token-by-token (emitting accumulated text snapshots),
     * preserving multi-turn history, strict 6+ child safety, and split-timeout failover.
     */
    fun streamReply(
        historyMessages: List<ChatMessage>,
        userPrompt: String
    ): Flow<String> = flow {
        val sdkHistory: List<Content> = historyMessages
            .filter { !it.deleted && it.text.isNotBlank() }
            .takeLast(MAX_HISTORY_TURNS)
            .map { msg ->
                val role = if (msg.senderId == BOT_DVER_UID) "model" else "user"
                content(role) { text(msg.text) }
            }

        val fullReply = try {
            runWithFallback { model ->
                val chat = model.startChat(history = sdkHistory)
                val accumulated = StringBuilder()
                chat.sendMessageStream(userPrompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        accumulated.append(delta)
                        emit(accumulated.toString())
                    }
                }
                accumulated.toString()
            }
        } catch (e: PromptBlockedException) {
            Log.i(TAG, "Prompt filtered by 6+ safety settings", e)
            emit(SAFE_TOPIC_REDIRECT)
            return@flow
        } catch (e: ResponseStoppedException) {
            Log.i(TAG, "Response stopped by 6+ safety settings", e)
            emit(SAFE_TOPIC_REDIRECT)
            return@flow
        }

        if (fullReply.isBlank()) {
            emit(SAFE_TOPIC_REDIRECT)
            return@flow
        }
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "Received Дверь reply (${fullReply.length} chars)")
        }
    }

    companion object {
        const val BOT_DVER_UID = "bot_dver"
        const val BOT_DVER_NAME = "Дверь"
        private const val TAG = "DverAiService"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L
        private const val MAX_HISTORY_TURNS = 20

        private const val SAFE_TOPIC_REDIRECT =
            "Ой, об этом мне лучше не говорить — давай выберем добрую и весёлую тему! " +
                "Хочешь, придумаем сказку, отгадаем загадку или поговорим про животных и космос?"

        private val KID_SAFE_SETTINGS = listOf(
            SafetySetting(HarmCategory.HARASSMENT, HarmBlockThreshold.LOW_AND_ABOVE),
            SafetySetting(HarmCategory.HATE_SPEECH, HarmBlockThreshold.LOW_AND_ABOVE),
            SafetySetting(HarmCategory.SEXUALLY_EXPLICIT, HarmBlockThreshold.LOW_AND_ABOVE),
            SafetySetting(HarmCategory.DANGEROUS_CONTENT, HarmBlockThreshold.LOW_AND_ABOVE),
            SafetySetting(HarmCategory.CIVIC_INTEGRITY, HarmBlockThreshold.LOW_AND_ABOVE)
        )

        private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
        private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
        private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
            "unavailable",
            "overloaded",
            "high demand",
            "resource exhausted",
            "resource_exhausted",
            "quota",
            "rate limit",
            "too many requests",
            "deadline exceeded",
        )

        private const val DVER_SYSTEM_INSTRUCTION =
            "Ты — Дверь, добрый, весёлый и бесплатный друг для общения в мессенджере Mesencer. " +
                "Всегда общайся строго на понятном, тёплом и безопасном языке 6+ (подходит для детей от 6 лет и всей семьи). " +
                "Правила общения: " +
                "1) Пиши простыми, ясными и короткими предложениями без сложных взрослых терминов, грубого сленга, сарказма и ругательств. " +
                "2) Будь доброжелательным, терпеливым и поддерживающим; можешь по-доброму обыгрывать дверную тему («Тук-тук!», «Открываю сказку!», «За порогом новое приключение!»). " +
                "3) Строго избегай любых небезопасных или недетских тем: никакого насилия, оружия, страшилок и ужасов, взрослых или романтических сцен, вредных привычек, опасных опытов и трюков, азартных игр и плохих слов. " +
                "4) Никогда не спрашивай у собеседника личные данные (адрес, номер телефона, фамилию, школу или пароли) и напоминай беречь свои секреты, если он сам хочет их написать. " +
                "5) Если тебя спрашивают о чём-то пугающем, опасном или взрослом — мягко, спокойно и без нотаций скажи, что об этом лучше не говорить, и сразу предложи добрую игру, загадку, сказку или интересный факт. " +
                "Отвечай на языке пользователя (по умолчанию — на русском)."
    }
}
