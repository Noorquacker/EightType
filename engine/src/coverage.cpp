#include "nin/coverage.h"

#include <algorithm>

#include "nin/tuning.h"

namespace nin {

void PlanarCoverage::record(int area, float coverage, double time) {
    if (areas_.size() <= size_t(area)) areas_.resize(size_t(area) + 1, kNone);
    float& slot = areas_[size_t(area)];
    slot = std::max(slot, coverage);
    best_ = std::max(best_, coverage);
    first_time_ = recorded_ ? std::min(first_time_, time) : time;
    last_time_ = recorded_ ? std::max(last_time_, time) : time;
    recorded_ = true;
}

bool PlanarCoverage::satisfied(uint64_t area_set, float threshold) const {
    for (size_t i = 0; i < areas_.size() && i < 64; ++i)
        if ((area_set >> i & 1) && threshold <= areas_[i]) return true;
    return false;
}

void DirectionalCoverage::record(Vec2 dir, float width, float weight) {
    const float angle = dir.angle_deg();
    for (int i = 0; i < kBuckets; ++i) {
        float diff = float(i * 360) * (1.0f / kBuckets) - angle;
        diff -= float(int(diff) / 360 * 360);
        while (diff >= 180.0f) diff -= 360.0f;
        while (diff < -180.0f) diff += 360.0f;
        const float closeness = std::max(1.0f - std::fabs(diff) / width, 0.0f);
        buckets_[size_t(i)] = std::max(buckets_[size_t(i)], std::pow(closeness, 1.2f) * weight);
    }
}

void DirectionalCoverage::record(const DirectionalCoverage& other, float weight) {
    for (size_t i = 0; i < kBuckets; ++i) buckets_[i] = std::max(buckets_[i], other.buckets_[i] * weight);
}

int DirectionalCoverage::bucket(Vec2 dir) {
    float a = dir.angle_deg();
    if (a < 0) a += 360.0f;
    return int(a / (360.0f / kBuckets) + 0.5f) % kBuckets;
}

float coverage_score(Vec2 a, Vec2 b, Vec2 key, float unit) {
    auto dist = [&](Vec2 p) {
        const Vec2 d = p - key;
        return Vec2{d.x / unit, d.y / unit}.length();
    };
    return tuning::calculate_coverage_score(std::min(dist(a), dist(b)));
}

IndexRange slow_slide_coverage_range(int index) {
    const float n = float(index);
    const float w = std::min(std::pow(n / 1.3f, 0.9f), float(double(std::pow(n * 0.3f, 0.65f)) + 1.3));
    return {std::min(n - w, n - 0.1f), n, std::max(n + w, n + 0.1f)};
}

}  // namespace nin
