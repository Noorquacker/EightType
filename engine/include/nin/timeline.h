// The strokes of a word merged into one timeline: which points come when, which are important, and how many letters
// into the word each one probably is.
//
// TouchPoint, Stroke and Timeline are MooTouchPoint, Mootouch and the first half of PathSearch in the original.
// Comments give the offsets there.
#pragma once
#include <array>
#include <cstdint>
#include <map>
#include <vector>

#include "nin/coverage.h"
#include "nin/keys.h"

namespace nin {

struct Stroke;
struct TouchPoint;

// A key that a point may mean (TravKeyData).
struct KeyHit {
    static constexpr float kMaxScore = 6.0f;

    Vec2 key;
    int letter = 0;  // ' ' for the space bar
    int altness = 0;
    float score = 0;
    float slide_coverage = 1;  // +0x14: how well the finger's rest position covers the key
    mutable unsigned tried = 0;  // +0x18: last search step that considered this key
};

enum PointFlag : uint16_t {
    kForcedLetter = 1,      // before the anchor of a forced autocomplete
    kForcedComplete = 2,    // after it
    kForcedAnchor = 4,
    kPaceChange = 8,        // any of the next three
    kPause = 0x10,          // the finger nearly stopped
    kSpeedUp = 0x20,        // it was slow until here
    kSlowDown = 0x40,       // it was fast until here
    kSlowing = 0x80,
    kTurnedBack = 0x100,
    kDetachable = 0x200,    // may be an accident at the start or end of the stroke
    kDoubleSkippable = 0x400,  // surely is
    kFirstPoint = 0x800,
    kLastPoint = 0x1000,
    kCheckPoint = 0x2000,   // sampled in passing, not a stop of the finger ("CK point")
    kFilteredOut = 0x4000,
};

struct TouchPoint {
    struct Links {
        TouchPoint *prev = nullptr, *next = nullptr;
    };
    struct SlideTarget {
        TouchPoint* from;
        float weight;
    };
    struct NextTarget {
        float score;
        TouchPoint* point;
        const KeyHit* key;
    };

    // Sampled by the stroke
    Vec2 came_from;       // +0x00: the point before
    Vec2 rest;            // +0xd4: where the finger was when the point began
    Vec2 smoothed;        // +0xdc: where it is
    Vec2 slide_pos;       // +0xfc: extended in the direction of the movement
    Vec2 direction;       // +0x114
    double focus_time = 0;  // +0x120: last time the point moved with the finger
    double time = 0;      // +0x128: when the finger got there
    double settle_time = 0;  // +0x138: when it was closest
    double last_settle_time = 0;  // +0x140: the last time it was about as close
    double leave_time = 0;  // +0x148
    float arc_index = 0;  // +0x154
    float dwell = 0;      // +0x158
    float double_letter = 0;       // +0x16c: how much this looks like a letter typed twice
    float double_letter_hint = 0;  // +0x1a8
    int finger = 0;       // +0x21c: 1 or 2
    uint16_t flags = 0;   // +0x224
    float speed = 99999;  // +0x22c: lowest speed on a check point, pixels per second
    float duration = 0;   // +0x234
    float focus_duration = 0;  // +0x238: how long the finger rested
    int key_id = 0;       // +0x2f0
    float turn_angle = 0;  // +0x300: degrees
    std::vector<KeyHit> keys;  // +0x328, best last
    bool visitation = false;  // +0x34c: a stop, though not an important one
    bool important = false;   // +0x34d
    float importance = 0;     // +0x350
    float novisit_mult = 1, revisit_mult = 1;  // +0x354, +0x358
    float index_weight = 1;   // +0x360
    float letter_weight = 1;  // +0x364: letters this point adds to the soft index
    float first_stop_weight = 1;  // +0x35c
    float prev_pair_mult = 1, next_pair_mult = 1;  // +0x368, +0x36c: for visiting this stop and its neighbour

    // Filled in by the timeline
    Stroke* stroke = nullptr;        // +0x08
    TouchPoint* stop = nullptr;      // +0x0c: the stop a check point belongs to
    TouchPoint* stop_before = nullptr;  // +0x10
    Links in_stroke, among_stops, among_finger_stops, in_all, in_finger;  // +0x14, +0x1c, +0x24, +0x2c, +0x34
    std::vector<SlideTarget> slide_targets;  // +0x3c
    std::vector<NextTarget> next_same_finger, next_other_finger;  // +0x48, +0x60
    double first_next_same = 0, first_next_other = 0;  // +0x58, +0x70
    std::array<PlanarCoverage, 3> ahead_same, ahead_other;  // +0xa0, +0xac: keys covered 1-3 letters from here
    double ahead_other_from = 0, ahead_same_from = 0;  // +0xb8, +0xc0
    bool overlapped = false;      // +0xd0: the other finger was down as well
    int stop_index = 0;           // +0x308
    int nearest_stop_index = 0;   // +0x304
    int index = 0;                // +0x30c: among all points
    int finger_stop_index = 0;    // +0x310
    int finger_look_ahead = 0, look_ahead = 0;  // +0x314, +0x318: stops the search may skip
    // "Soft" indexes: the letter of the word this point is at, estimated
    float soft_index = 0;         // +0x31c: over both fingers
    float other_soft_index = 0;   // +0x320: of the other finger at this time
    float finger_soft_index = 0;  // +0x324: of this finger
    std::vector<KeyHit> merged_keys;  // +0x334: best keys of the check points around this stop
    float space_coverage = 1;     // +0x370

    bool is_stop() const { return important || visitation; }
    // The stop that is visited by typing a letter here.
    int visited_stop() const { return important ? stop_index : nearest_stop_index; }
    bool has(PointFlag f) const { return flags & f; }
    // Soft index of `other` minus this one's, on a common finger's scale if there is one.
    float soft_distance(const TouchPoint& other) const;
    // Whether a letter's key scores more than this.
    bool probably(char letter, float score) const;
    // How well the point covers a letter's key: 0 to 1.
    float letter_coverage(int letter) const;
};

// The importance of a point, and what it costs to pass it by or to use it again (syncScores).
void sync_importance(TouchPoint& p);

// Adds the keys of a point to the coverage.
void record_keys(PlanarCoverage& coverage, const TouchPoint& p, float weight);

// One finger from touching down to lifting.
struct Stroke {
    std::vector<TouchPoint> points;        // +0x244
    std::vector<TouchPoint> check_points;  // +0x250
    int order = 0;       // +0xd8: number among all touches since the start of the text
    int finger = 0;      // +0xec: 1 left, 2 right, 0 not known yet
    double start_time = 0, end_time = 0;  // +0xf8, +0x110
    bool released = false;  // +0xb5
    bool force_touch = false;  // +0x102
    Vec2 down_pos, up_pos;  // +0x128, +0x130
    bool starts_together = false;  // +0xed: with the first stroke of the word

    bool is_simple_tap(const KeyboardGeometry& keyboard) const;
    bool overlaps(const Stroke& other) const { return start_time < other.end_time && other.start_time < end_time; }
    bool encloses(const Stroke& other) const { return start_time < other.start_time && other.end_time < end_time; }
    float lowest_y() const;  // the largest one, 0 at least
    double first_focus_time() const { return points.empty() ? start_time : points.front().time; }
    TouchPoint* closest_stop(const TouchPoint& p);
};

// Piecewise linear map that is filled at run time (CurveMapper).
class TimeMap {
public:
    void set(float x, float y) { points_[x] = y; }
    float operator()(float x) const;    // constant outside the points
    float extrapolate(float x) const;   // continues the first and last piece
    bool empty() const { return points_.empty(); }
    void clear() { points_.clear(); }

private:
    std::map<float, float> points_;
};

struct TimelineOptions {
    bool hinted_double_letters = false;  // Moopad +0x2b578
    bool dwell_double_letters = false;   // Moopad +0x2b544
};

class Timeline {
public:
    // Takes the strokes of one word.
    void gather(std::vector<Stroke> strokes, const KeyboardGeometry& keyboard, const TimelineOptions& options);

    std::vector<Stroke> strokes;            // +0x1a0
    std::vector<TouchPoint*> all, stops;    // +0x1b0, +0x1bc
    std::vector<TouchPoint*> finger_stops[2], finger_all[2];  // +0x1c8, +0x1e0
    int important_count = 0;                // +0x348

    double start = 0, first_focus = 0, end = 0;  // +0x168, +0x170, +0x178
    int point_count = 0, slide_point_count = 0, dwell_point_count = 0;  // +0x324, +0x328, +0x32c
    bool any_slide = false;                 // +0x350
    bool only_taps = false;                 // +0x35a
    float backtravel_exponent = 1, backtouch_exponent = 1;  // +0x360, +0x364
    float last_soft_index = 0;              // +0x148
    float forced_soft_index = 0;            // +0x14c: the letters before a forced autocomplete
    float chars_per_minute = 0;             // +0x344
    int overlapped_count = 0;               // +0x340
    float word_score_weight = 0;            // +0x34c: how much word frequency counts; less when every stop is clear

    TimeMap time_at_index, index_at_time;   // +0x27c, +0x294
    TimeMap time_at_arc;                    // +0x2ac: single strokes only
    TimeMap finger_time_at_index[2], finger_index_at_time[2];  // +0x2c4, +0x2dc

    bool single_stroke() const { return strokes.size() == 1; }

private:
    void assign_fingers(int width);
    void order_points();
    void sync_stops(const KeyboardGeometry& keyboard);
    void sync_times();
    void sync_double_letters(const TimelineOptions& options);
    void sync_finger_index(std::vector<TouchPoint*>& points);
    void sync_other_finger_index(int finger);
    void sync_soft_index();
    void sync_check_point_index();
    void sync_time_maps();
    void sync_next_steps();
    void sync_slide_targets(const KeyboardGeometry& keyboard);
    void sync_overlaps();
    void sync_word_score_weight();
};

}  // namespace nin
