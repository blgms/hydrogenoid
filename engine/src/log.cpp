// Hydrogenoid audio engine — diagnostic messages for the session log.
// Copyright (C) 2026 Hydrogenoid contributors. GPL-2.0-or-later.
#include "log.h"

#include <cstdarg>
#include <cstdio>
#include <deque>
#include <mutex>

#ifdef __ANDROID__
#include <android/log.h>
#endif

namespace h2 {
namespace {

struct Entry {
    int level;
    std::string tag;
    std::string message;
};

// Bounded: if the application never fetches the messages (command-line
// renders, tests), the oldest ones are dropped.
constexpr size_t kCapacity = 512;

std::mutex& queueMutex() {
    static std::mutex m;
    return m;
}

std::deque<Entry>& queue() {
    static std::deque<Entry> q;
    return q;
}

long long gDropped = 0;

} // namespace

void logMessage(LogLevel level, const char* tag, const char* format, ...) {
    char buffer[768];
    va_list args;
    va_start(args, format);
    std::vsnprintf(buffer, sizeof(buffer), format, args);
    va_end(args);

#ifdef __ANDROID__
    static const int priorities[] = {ANDROID_LOG_DEBUG, ANDROID_LOG_INFO, ANDROID_LOG_WARN, ANDROID_LOG_ERROR};
    __android_log_print(priorities[static_cast<int>(level) & 3], "h2engine", "[%s] %s", tag, buffer);
#endif

    std::lock_guard<std::mutex> lock(queueMutex());
    auto& q = queue();
    if (q.size() >= kCapacity) {
        q.pop_front();
        ++gDropped;
    }
    q.push_back(Entry{static_cast<int>(level), tag != nullptr ? tag : "moteur", buffer});
}

bool popLogMessage(int& level, std::string& tag, std::string& message) {
    std::lock_guard<std::mutex> lock(queueMutex());
    auto& q = queue();
    if (q.empty()) return false;
    Entry& e = q.front();
    level = e.level;
    tag = std::move(e.tag);
    message = std::move(e.message);
    q.pop_front();
    return true;
}

long long droppedLogMessages() {
    std::lock_guard<std::mutex> lock(queueMutex());
    return gDropped;
}

} // namespace h2
