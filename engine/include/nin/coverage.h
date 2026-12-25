// How well a stroke covers a key or a direction.
#pragma once
#include <array>
#include <cstdint>
#include <vector>

#include "nin/geometry.h"

namespace nin {

// Running weighted mean (SummableFloat in the original).
struct RunningMean {
    int count = 0;
    float sum = 0;

    void add(float value, int times) {
        count += times;
        sum = float(times) * value + sum;
    }
    float mean() const { return count ? sum / float(count) : 1.0f; }
    // The mean as it would be after add(value, times).
    float mean_with(int times, float value) const {
        const int n = count + times;
        return n ? (float(times) * value + sum) / float(n) : 1.0f;
    }
};

// The same with fractional weights (WeightedFloats).
struct WeightedMean {
    float weight = 0, sum = 0;

    void add(float value, float w) {
        weight += w;
        sum = value * w + sum;
    }
    float mean() const { return weight < 0.001f ? 1.0f : sum / weight; }
};

// Best coverage seen per area (key), and the time range it was recorded in.
class PlanarCoverage {
public:
    static constexpr float kNone = -1.0f;

    void record(int area, float coverage, double time);
    float coverage(int area) const { return size_t(area) < areas_.size() ? areas_[size_t(area)] : kNone; }
    // True if an area of the set (bit i = area i) reaches the threshold.
    bool satisfied(uint64_t area_set, float threshold) const;

    float best() const { return best_; }
    bool empty() const { return !recorded_; }
    double first_time() const { return first_time_; }
    double last_time() const { return last_time_; }

private:
    double first_time_ = 0, last_time_ = 0;
    bool recorded_ = false;
    std::vector<float> areas_;
    float best_ = 0;
};

// Coverage of the directions a stroke moved in, in buckets of 11.25 degrees.
class DirectionalCoverage {
public:
    static constexpr int kBuckets = 32;

    // Marks the directions within `width` degrees of `dir`, falling off with the angle.
    void record(Vec2 dir, float width, float weight);
    void record(const DirectionalCoverage& other, float weight);
    static int bucket(Vec2 dir);
    float coverage(int bucket) const { return buckets_[size_t(bucket)]; }
    float coverage(Vec2 dir) const { return coverage(bucket(dir)); }

private:
    std::array<float, kBuckets> buckets_{};
};

// Score of a key at `key` for a stroke passing `a` and `b`; `unit` is the key size (Moopad +0x1f4a8).
float coverage_score(Vec2 a, Vec2 b, Vec2 key, float unit);

// Range of fractional point indexes around `index` in which a slow slide may cover a key.
struct IndexRange {
    float from, at, to;
};
IndexRange slow_slide_coverage_range(int index);

}  // namespace nin
