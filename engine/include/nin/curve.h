// Piecewise linear tuning curve (FastCurveMapper in the original).
#pragma once
#include <cstddef>
#include <span>

namespace nin {

struct CurvePoint {
    float x, y;
};

class Curve {
public:
    template <size_t N>
    explicit constexpr Curve(const CurvePoint (&points)[N]) : points_(points) {}

    // Constant before the first and after the last point; points are sorted by x.
    constexpr float operator()(float x) const {
        for (size_t i = points_.size(); i-- > 0;) {
            const CurvePoint a = points_[i];
            if (!(a.x < x)) continue;
            if (i + 1 == points_.size()) return a.y;
            const CurvePoint b = points_[i + 1];
            const float t = (x - a.x) / (b.x - a.x);
            return (1 - t) * a.y + t * b.y;
        }
        return points_[0].y;
    }
    constexpr std::span<const CurvePoint> points() const { return points_; }

private:
    std::span<const CurvePoint> points_;
};

}  // namespace nin
