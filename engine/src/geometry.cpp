#include "nin/geometry.h"

namespace nin {

float angle_of(float x, float y) {
    if (x == 0) return y > 0 ? float(kPi / 2) : y < 0 ? float(-kPi / 2) : 0;
    if (x > 0) return std::atan(y / x);
    return float(y >= 0 ? kPi - double(std::atan(y / -x)) : double(std::atan(y / x)) - kPi);
}

Vec2 Vec2::polar(float radians, float length) { return {std::cos(radians) * length, std::sin(radians) * length}; }

Vec2 Vec2::normalized() const {
    const float len = length();
    if (!(len >= 0.0001f)) return {};
    return {x / len, y / len};
}

Vec2 Vec2::eight_way() const {
    constexpr float d = 0.70710677f;
    constexpr Vec2 dirs[8] = {{1, 0}, {d, d}, {0, 1}, {-d, d}, {-1, 0}, {-d, -d}, {0, -1}, {d, -d}};
    float a = angle_deg();
    if (a < 0) a += 360.0f;
    int i = 0;
    while (i < 8 && a >= 22.5f + 45.0f * float(i)) ++i;
    return dirs[i & 7];
}

Vec2 lerp(Vec2 a, Vec2 b, float t) { return {(1 - t) * a.x + b.x * t, (1 - t) * a.y + b.y * t}; }

Vec2 towards(Vec2 a, Vec2 b, float step) {
    const Vec2 d = b - a;
    const float len = d.length();
    if (len < 0.003f) return b;
    const float t = std::fmin(step / len, 1.0f);
    return {a.x + d.x * t, a.y + d.y * t};
}

Vec2 to_line_frame(Vec2 p, Vec2 from, Vec2 to) {
    const Vec2 line = to - from, d = p - from;
    const float k = 1 / line.length();
    return {k * dot(line, d), k * (line.x * d.y - d.x * line.y)};
}

Vec2 deviation_from_line(Vec2 p, Vec2 from, Vec2 to) {
    Vec2 r = to_line_frame(p, from, to);
    const float len = (to - from).length();
    if (r.x >= 0) r.x = r.x <= len ? 0 : r.x - len;
    return r;
}

Vec2 clamp_to_line(Vec2 p, Vec2 from, Vec2 to) {
    const Vec2 line = to - from;
    const float len = line.length();
    const Vec2 dir = line * (1 / len);
    const Vec2 unit = dir.normalized();
    float along = (p.x - from.x) * unit.x - (p.y - from.y) * -unit.y;
    along = along >= 0 ? (len < along ? len : along) : 0;
    return {from.x + dir.x * along, from.y + dir.y * along};
}

bool within_line(Vec2 p, Vec2 from, Vec2 to, float side_tolerance, float end_tolerance) {
    const Vec2 r = to_line_frame(p, from, to);
    // Written as negations because a degenerate line (NaN) counts as hit.
    return !(r.y < -side_tolerance) && !(r.y > side_tolerance) && !(r.x < -end_tolerance) &&
           !(r.x > (to - from).length() + end_tolerance);
}

bool intersects(Vec2 a0, Vec2 a1, Vec2 b0, Vec2 b1, Vec2& at) {
    const Vec2 a = a1 - a0, b = b1 - b0, d = a0 - b0;
    const float det = b.y * a.x - b.x * a.y;
    if (det == 0) return false;
    const float tb = (a.x * d.y - d.x * a.y) / det;
    const float ta = (b.x * d.y - b.y * d.x) / det;
    if (!(tb >= 0 && tb <= 1 && ta >= 0 && ta <= 1)) return false;
    at = {a1.x * ta + a0.x * (1 - ta), a1.y * ta + a0.y * (1 - ta)};
    return true;
}

Vec2 bezier(float t, Vec2 a, Vec2 b, Vec2 c) {
    const Vec2 ab = lerp(a, b, t), bc = lerp(b, c, t);
    return lerp(ab, bc, t);
}

Vec2 bezier(float t, Vec2 a, Vec2 b, Vec2 c, Vec2 d) { return lerp(bezier(t, a, b, c), bezier(t, b, c, d), t); }

}  // namespace nin
