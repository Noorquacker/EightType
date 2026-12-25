// 2D vector maths of the engine (Point2D in the original).
//
// The order of the float operations is that of the original on purpose: the tests compare results bit for bit.
#pragma once
#include <cmath>

namespace nin {

inline constexpr double kPi = 3.141592653589793;

// The original divides by pi in double precision and rounds once.
inline float deg(float radians) { return float(double(radians * 180.0f) / kPi); }

// Angle of (x, y) in (-pi, pi]; 0 for the zero vector.
float angle_of(float x, float y);

struct Vec2 {
    float x = 0, y = 0;

    friend Vec2 operator+(Vec2 a, Vec2 b) { return {a.x + b.x, a.y + b.y}; }
    friend Vec2 operator-(Vec2 a, Vec2 b) { return {a.x - b.x, a.y - b.y}; }
    friend Vec2 operator*(Vec2 a, float k) { return {a.x * k, a.y * k}; }
    // Complex product: rotates a by the angle of b and scales it by b's length.
    friend Vec2 operator*(Vec2 a, Vec2 b) { return {a.x * b.x - a.y * b.y, b.x * a.y + a.x * b.y}; }
    friend Vec2 operator-(Vec2 a) { return {-a.x, -a.y}; }
    Vec2& operator+=(Vec2 b) { return *this = b + *this; }
    Vec2& operator-=(Vec2 b) { return *this = *this - b; }
    Vec2& operator*=(float k) { return *this = *this * k; }
    friend bool operator<(Vec2 a, Vec2 b) { return a.x < b.x || (a.x == b.x && a.y < b.y); }

    static Vec2 polar(float radians, float length);

    float length_squared() const { return x * x + y * y; }
    float length() const { return std::sqrt(length_squared()); }
    float manhattan_length() const { return std::fabs(x) + std::fabs(y); }
    Vec2 conjugate() const { return {x, -y}; }
    Vec2 normalized() const;  // the zero vector when shorter than 0.0001
    float angle() const { return angle_of(x, y); }
    float angle_deg() const { return deg(angle()); }
    // Compass heading with y up: 0 = up, clockwise.
    float clockwise_angle_deg() const { return deg(float(kPi / 2 - double(angle()))); }

    // Nearest of the eight compass directions, as a unit vector.
    Vec2 eight_way() const;
};

inline float dot(Vec2 a, Vec2 b) { return a.x * b.x + a.y * b.y; }
inline float distance_squared(Vec2 a, Vec2 b) { return (b - a).length_squared(); }
inline float distance(Vec2 a, Vec2 b) { return (b - a).length(); }
inline float manhattan_distance(Vec2 a, Vec2 b) { return (b - a).manhattan_length(); }
// Signed angle that rotates b onto a.
inline float angle_between(Vec2 a, Vec2 b) { return angle_of(b.x * a.x + a.y * b.y, b.x * a.y - a.x * b.y); }

Vec2 lerp(Vec2 a, Vec2 b, float t);
// a moved towards b by `step`, stopping at b.
Vec2 towards(Vec2 a, Vec2 b, float step);

// p in the frame of the line from..to: x along it (0 at `from`), y the signed distance from it.
Vec2 to_line_frame(Vec2 p, Vec2 from, Vec2 to);
// The same, with x = how far p lies past `to`: 0 inside the segment, negative before `from`.
Vec2 deviation_from_line(Vec2 p, Vec2 from, Vec2 to);
// Nearest point of the segment from..to.
Vec2 clamp_to_line(Vec2 p, Vec2 from, Vec2 to);
bool within_line(Vec2 p, Vec2 from, Vec2 to, float side_tolerance, float end_tolerance);
inline bool within_line(Vec2 p, Vec2 from, Vec2 to, float tolerance) { return within_line(p, from, to, tolerance, tolerance); }
// Crossing of the segments a0..a1 and b0..b1.
bool intersects(Vec2 a0, Vec2 a1, Vec2 b0, Vec2 b1, Vec2& at);

Vec2 bezier(float t, Vec2 a, Vec2 b, Vec2 c);
Vec2 bezier(float t, Vec2 a, Vec2 b, Vec2 c, Vec2 d);

}  // namespace nin
