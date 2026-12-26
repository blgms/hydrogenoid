// Hydrogenoid audio engine — diagnostic messages for the session log.
//
// The engine cannot write the application's log itself (the log lives on the
// Kotlin side): messages are queued here and fetched by the application
// (NativeBridge.nPollLog), which adds them to the session log. On Android they
// are also sent to logcat (tag "h2engine").
//
// logMessage() formats and takes a lock: call it from non real-time threads
// only (loader, export, device callbacks other than the audio callback). The
// audio thread reports through atomic counters (EngineStats) instead.
// Copyright (C) 2026 Hydrogenoid contributors. GPL-2.0-or-later.
#pragma once

#include <string>

namespace h2 {

enum class LogLevel : int { Debug = 0, Info = 1, Warn = 2, Error = 3 };

void logMessage(LogLevel level, const char* tag, const char* format, ...)
#if defined(__GNUC__) || defined(__clang__)
    __attribute__((format(printf, 3, 4)))
#endif
    ;

// Oldest pending message; false when there is none.
bool popLogMessage(int& level, std::string& tag, std::string& message);

// Messages dropped because nobody fetched them (queue full).
long long droppedLogMessages();

} // namespace h2

#define H2_LOGD(tag, ...) ::h2::logMessage(::h2::LogLevel::Debug, tag, __VA_ARGS__)
#define H2_LOGI(tag, ...) ::h2::logMessage(::h2::LogLevel::Info, tag, __VA_ARGS__)
#define H2_LOGW(tag, ...) ::h2::logMessage(::h2::LogLevel::Warn, tag, __VA_ARGS__)
#define H2_LOGE(tag, ...) ::h2::logMessage(::h2::LogLevel::Error, tag, __VA_ARGS__)
