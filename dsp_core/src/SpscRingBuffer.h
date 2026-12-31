#pragma once
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <vector>

namespace stagemic {

// Lock-free single-producer single-consumer float ring buffer.
// Zero allocations after construction; safe for real-time audio callbacks.
class SpscRingBuffer {
public:
    explicit SpscRingBuffer(size_t capacityPowerOfTwo = 16384)
        : capacity_(nextPowerOfTwo(capacityPowerOfTwo)),
          mask_(capacity_ - 1),
          buffer_(capacity_, 0.0f) {}

    bool push(float sample) noexcept {
        const size_t w = writeIndex_.load(std::memory_order_relaxed);
        const size_t next = (w + 1) & mask_;
        if (next == readIndex_.load(std::memory_order_acquire)) {
            return false; // full
        }
        buffer_[w] = sample;
        writeIndex_.store(next, std::memory_order_release);
        return true;
    }

    size_t pushBulk(const float* samples, size_t count) noexcept {
        size_t pushed = 0;
        for (size_t i = 0; i < count; ++i) {
            if (!push(samples[i])) {
                break;
            }
            ++pushed;
        }
        return pushed;
    }

    bool pop(float& sample) noexcept {
        const size_t r = readIndex_.load(std::memory_order_relaxed);
        if (r == writeIndex_.load(std::memory_order_acquire)) {
            return false; // empty
        }
        sample = buffer_[r];
        readIndex_.store((r + 1) & mask_, std::memory_order_release);
        return true;
    }

    size_t available() const noexcept {
        const size_t w = writeIndex_.load(std::memory_order_acquire);
        const size_t r = readIndex_.load(std::memory_order_acquire);
        return (w - r) & mask_;
    }

    void clear() noexcept {
        readIndex_.store(0, std::memory_order_release);
        writeIndex_.store(0, std::memory_order_release);
    }

    size_t capacity() const noexcept { return capacity_; }

private:
    static size_t nextPowerOfTwo(size_t n) {
        size_t p = 1;
        while (p < n) p <<= 1;
        return p;
    }

    const size_t capacity_;
    const size_t mask_;
    std::vector<float> buffer_;
    std::atomic<size_t> readIndex_{0};
    std::atomic<size_t> writeIndex_{0};
};

} // namespace stagemic
