// Turns the raw positions of a finger into the few points that may stand for letters (Mootouch).
#pragma once
#include <deque>
#include <vector>

#include "nin/chaser.h"
#include "nin/geometry.h"
#include "nin/keys.h"
#include "nin/timeline.h"

namespace nin {

class StrokeSampler {
public:
    // The keyboard has to outlive the sampler.
    StrokeSampler(const KeyboardGeometry& keyboard, double time);
    StrokeSampler(const StrokeSampler&) = delete;
    StrokeSampler& operator=(const StrokeSampler&) = delete;

    // The finger touches down at the first call and is moved by the others. Long ways are filled in every 4 pixels.
    void move(Vec2 pos, double time);
    // To be called for every frame on the screen while the finger is down, `elapsed` seconds after the last one. The
    // engine measures here how long the finger rests, even when no events arrive.
    void frame(double time, double elapsed);
    Stroke lift(Vec2 pos, double time);

    Vec2 down_pos() const { return down_pos_; }
    double start_time() const { return start_time_; }
    // The finger stayed where it touched down, for more than so many seconds (Mootouch::isStationaryHolding).
    bool rested(double seconds) const {
        return down_ && points_.size() < 2 && distance(down_pos_, pos_) <= keyboard_.key_width * 0.3f && start_time_ < now_ - seconds;
    }

    // The steps the above consist of, for replaying recordings.
    void record(Vec2 pos, double time);
    void record_sample(Vec2 pos, double time) { samples_.push_back({pos, time, false}); }
    void frame(double time, double elapsed, double frames);  // frames: elapsed time in units of 1/60 s
    Stroke release(double time);
    // The points so far, for f(vector of a class derived from TouchPoint).
    template <class F>
    auto with_points(F f) const { return f(points_); }

private:
    struct Vec3 {
        float x = 0, y = 0, z = 0;
        friend Vec3 operator+(Vec3 a, Vec3 b) { return {a.x + b.x, a.y + b.y, a.z + b.z}; }
        friend Vec3 operator-(Vec3 a, Vec3 b) { return {a.x - b.x, a.y - b.y, a.z - b.z}; }
        friend Vec3 operator*(Vec3 a, float k) { return {a.x * k, a.y * k, a.z * k}; }
        float length() const { return std::sqrt(x * x + y * y + z * z); }
    };
    struct Point : TouchPoint {
        Vec2 farthest;               // +0xe4: from the point before
        Vec2 trail_start, trail_end;  // +0xec, +0xf4: where the slow chaser was
        Vec2 heading;                // +0x10c: direction of the finger, from its lag
        bool resting = false;        // +0x170
        float roughness = 0;         // +0x210: speed towards the next point
        int slow_down = 0;           // +0x226: number of the slow down it belongs to
        float slow_down_ratio = 1;   // +0x228
        float reach = 9999;          // +0x230: how far keys may be from the point
        int first_sample = -1, last_sample = -1;  // +0x174, +0x17c
    };
    struct Sample {
        Vec2 pos;
        double time;
        bool frame;  // repeats the last position
    };

    bool track_key(Vec2 pos);
    bool sync_pace(Vec2 pos);
    float recent_speed() const;
    Point* point_at(double time);
    Point& push_point(bool check_point);
    void sync_reach();
    void find_keys(Point& p) const;
    void score_key(Point& p, const Key& key) const;
    float key_distance(const Point& p, Vec2 center, Vec2 from, bool forgive, float forward) const;
    void finish_paces();
    void refine_times();
    void sync_states();
    void sync_skipping();

    const KeyboardGeometry& keyboard_;
    std::vector<Point> points_, check_points_;
    std::vector<Sample> samples_;
    double start_time_, now_ = 0, end_time_ = 0;
    Vec2 down_pos_, pos_;
    bool down_ = false;
    int key_ = -1;

    Chaser<Vec2> fast_, slow_;     // +0x15c, +0x13c
    Chaser<Vec3> resting_;         // +0x17c
    float fast_moved_ = 0;         // +0x1ac
    Chaser<float> lag_;            // +0x1b0: distance of the slow chaser
    bool lag_shrinks_ = false;     // +0x1bc

    // Speed
    struct Pace {
        float duration;
        int speed;  // pixels per second
    };
    std::deque<Pace> paces_;       // +0x1ec
    Vec2 pace_pos_;                // +0x1d4
    double pace_time_ = 0;         // +0x1e0
    bool pace_started_ = false;    // +0x1e8
    Chaser<float> speed_;          // +0x214
    Chaser<float> cooldown_;       // +0x228: after a change of pace
    bool sped_up_ = false, slowed_down_ = false;  // +0x235, +0x236
    double slowed_down_time_ = 0;  // +0x238
    int slow_downs_ = 0;           // +0x240
};

}  // namespace nin
