// Hydrogenoid audio engine — lock-free queues used between the UI/MIDI
// threads and the real-time audio thread.
// Copyright (C) 2026 Hydrogenoid contributors. GPL-2.0-or-later.
#pragma once

#include <atomic>
#include <cstddef>
#include <thread>

namespace h2 {

// Single-producer / single-consumer ring buffer. Capacity must be a power of 2.
template <typename T, size_t Capacity>
class SpscQueue {
    static_assert((Capacity & (Capacity - 1)) == 0, "Capacity must be a power of two");

public:
    bool push(const T& item) {
        const size_t head = head_.load(std::memory_order_relaxed);
        const size_t tail = tail_.load(std::memory_order_acquire);
        if (head - tail >= Capacity) return false;
        buffer_[head & (Capacity - 1)] = item;
        head_.store(head + 1, std::memory_order_release);
        return true;
    }

    bool pop(T& out) {
        const size_t tail = tail_.load(std::memory_order_relaxed);
        const size_t head = head_.load(std::memory_order_acquire);
        if (tail == head) return false;
        out = buffer_[tail & (Capacity - 1)];
        tail_.store(tail + 1, std::memory_order_release);
        return true;
    }

    bool empty() const {
        return tail_.load(std::memory_order_acquire) == head_.load(std::memory_order_acquire);
    }

private:
    T buffer_[Capacity];
    alignas(64) std::atomic<size_t> head_{0};
    alignas(64) std::atomic<size_t> tail_{0};
};

// Multiple producers (UI, pads, MIDI threads) serialised by a spinlock that is
// never taken by the consumer: the audio thread pops without blocking.
template <typename T, size_t Capacity>
class MpscQueue {
public:
    bool push(const T& item) {
        while (lock_.test_and_set(std::memory_order_acquire)) {
            std::this_thread::yield();
        }
        const bool ok = queue_.push(item);
        lock_.clear(std::memory_order_release);
        return ok;
    }

    bool pop(T& out) { return queue_.pop(out); }

private:
    SpscQueue<T, Capacity> queue_;
    std::atomic_flag lock_ = ATOMIC_FLAG_INIT;
};

} // namespace h2
