#include "nin/sampler.h"

#include <algorithm>
#include <cmath>
#include <map>

#include "legacy_sort.h"
#include "nin/tuning.h"

namespace nin {
namespace {

// 0 also for NaN
float clamp01(float v) { return v >= 0 ? (v > 1 ? 1.0f : v) : 0.0f; }

float turn(Vec2 before, Vec2 at, Vec2 after) {
    return deg(std::acos(dot((at - before).normalized(), (after - at).normalized())));
}

// A finger that stayed for long may move further before that counts as a new point.
float insensitivity(float duration) {
    const float f = duration / -0.28f + 1.7f;
    return f >= 0.45f ? (f > 1.7f ? 1.7f : f) : 0.45f;
}

}  // namespace

void sync_importance(TouchPoint& p) {
    const bool end = p.flags & (kFirstPoint | kLastPoint);
    float importance = 0;
    if (!p.has(kCheckPoint)) {
        const float f = p.focus_duration / 0.07f;
        importance = f >= 0 ? (f > 5 ? 5.0f : f) : 0.0f;
        if (p.has(kFirstPoint)) importance = std::max(importance, 7.0f);
        if (p.has(kLastPoint)) importance = std::max(importance, 4.5f);
        if (p.turn_angle > 30) importance = std::max(importance, p.turn_angle > 90 ? 6.0f : p.turn_angle > 45 ? 4.6f : 3.34f);
    }
    if (p.has(kPaceChange)) importance = std::max(importance, 0.73f);
    p.importance = importance;
    p.important = importance > 0.7f;

    p.novisit_mult = p.has(kDoubleSkippable) ? 1.0f
                     : end                   ? 0.4f
                     : p.dwell > 0.11f       ? 0.1f
                     : p.has(kPaceChange)    ? 0.3f
                                             : tuning::MooTouchPoint_novisitMultpen(p.turn_angle);

    float penalty = (1 - clamp01(p.focus_duration / 0.3f)) * 5.0f;
    if (p.turn_angle > 30) penalty = std::min(penalty, p.turn_angle > 90 ? 2.0f : p.turn_angle > 45 ? 3.3f : 4.5f);
    if (end) penalty = std::min(penalty, 1.25f);
    p.revisit_mult = std::pow(penalty / -5.0f * 0.5f + 1.0f, 3.0f);
}

StrokeSampler::StrokeSampler(const KeyboardGeometry& keyboard, double time) : keyboard_(keyboard), start_time_(time) {}

void StrokeSampler::move(Vec2 pos, double time) {
    const Vec2 from = pos_;
    const double last = now_;
    const int steps = down_ ? std::max(int(std::ceil(distance(from, pos) * 0.25f)), 1) : 1;
    for (int i = 1; i <= steps; ++i) {
        const float f = float(i) / float(steps);
        const Vec2 at = steps == 1 ? pos : lerp(from, pos, f);
        const double t = steps == 1 ? time : time * double(f) + last * (1.0 - double(f));
        record(at, t);
        record_sample(at, t);
    }
}

void StrokeSampler::frame(double time, double elapsed) { frame(time, elapsed, elapsed * 60.0); }

Stroke StrokeSampler::lift(Vec2 pos, double time) {
    record(pos, time);
    return release(time);
}

// Whether the finger came to another key.
bool StrokeSampler::track_key(Vec2 pos) {
    const int x = int(pos.x), y = int(pos.y);
    if (key_ >= 0) {
        const Key& k = keyboard_.keys[size_t(key_)];
        if (k.left <= x && x <= k.right && k.top <= y && y <= k.bottom) return false;
    }
    const int before = key_;
    key_ = keyboard_.find_key(x, y);
    return key_ != before;
}

float StrokeSampler::recent_speed() const {
    double duration = 0, way = 0;
    for (auto p = paces_.rbegin(); p != paces_.rend(); ++p) {
        duration += double(p->duration);
        way += double(p->duration * float(p->speed));
        if (duration > double(0.05f)) break;
    }
    return duration >= double(0.001f) ? float(way / std::max(duration, double(0.05f))) : 0.0f;
}

// The point the finger was at, as far as it did not turn since.
StrokeSampler::Point* StrokeSampler::point_at(double time) {
    Point* best = nullptr;
    float least = 9999, turned = 0;
    for (size_t i = points_.size(); i-- > 0;) {
        Point& p = points_[i];
        const float d = float(std::fabs(time - (i + 1 == points_.size() ? end_time_ : p.leave_time)));
        if (!best || d < least) {
            least = d;
            best = &p;
        }
        if (i + 1 < points_.size() && i > 0) {
            p.turn_angle = turn(points_[i - 1].smoothed, p.smoothed, points_[i + 1].smoothed);
            turned += p.turn_angle;
            if (turned > 20) break;
        }
    }
    return best;
}

// Watches the speed, and marks the points where it changes. True if the finger is pausing at the last one.
bool StrokeSampler::sync_pace(Vec2 pos) {
    if (!pace_started_) {
        pace_pos_ = pos;
        pace_time_ = now_;
        pace_started_ = true;
        return false;
    }
    const float moved = manhattan_distance(pos, pace_pos_), elapsed = float(now_ - pace_time_);
    if (!(elapsed > 0.001f)) return false;
    paces_.push_back({elapsed, int(moved / elapsed)});
    if (paces_.size() > 50) paces_.pop_front();

    const float speed = recent_speed();
    if (!check_points_.empty()) check_points_.back().speed = std::min(check_points_.back().speed, speed);

    // The speed 0.05 to 0.14 s ago
    float earlier = 0, seen = 0;
    {
        double duration = 0, way = 0;
        float skipped = 0;
        for (auto p = paces_.rbegin(); p != paces_.rend(); ++p) {
            if (!(skipped > 0.05f)) {
                skipped += p->duration;
                continue;
            }
            duration += double(p->duration);
            way += double(p->duration * float(p->speed));
            if (duration > double(0.09f)) break;
        }
        if (duration >= double(0.001f)) {
            earlier = float(way / std::max(duration, double(0.09f)));
            seen = duration >= double(0.09f) ? float(duration) : 0.09f;
        }
    }
    speed_.target = speed;
    speed_.chase(speed_.value < speed ? 0.4f : 0.7f, elapsed / 0.02f);
    cooldown_.chase(0.3f, elapsed / 0.02f);

    bool pausing = false;
    if (earlier < 900 && speed > earlier + 400 && seen > 0.01f && speed > earlier * 1.8f) {
        if (!sped_up_ && cooldown_.value < 0.15f) {
            if (Point* p = point_at(now_ + -double(0.085f))) {
                p->flags |= kPaceChange | kSpeedUp;
                pausing = p == &points_.back();
            }
            sped_up_ = true;
        }
    } else if (speed < earlier) {
        sped_up_ = false;
    }
    if (earlier < speed) cooldown_.reset(0);
    if (earlier > 1000 && speed < earlier * 0.52f) {
        if (!slowed_down_) {
            slowed_down_ = true;
            slowed_down_time_ = now_;
            ++slow_downs_;
        }
        if (Point* p = point_at(now_ + -double(0.025f))) {
            p->flags |= kPaceChange | kSlowDown;
            p->slow_down = slow_downs_;
            p->slow_down_ratio = std::min(p->slow_down_ratio, speed / earlier);
            cooldown_.value = cooldown_.middle = 1;
        }
    } else if (slowed_down_ && now_ - slowed_down_time_ > 0.04) {
        slowed_down_ = false;
    }
    if (speed < 140 && speed < speed_.value * 0.25f) {
        pausing = true;
        cooldown_.value = cooldown_.middle = 1;
    }
    pace_pos_ = pos;
    pace_time_ = now_;
    return pausing;
}

// How far around the last point keys count, from how closely the finger was followed.
void StrokeSampler::sync_reach() {
    if (points_.empty()) return;
    Point& p = points_.back();
    if (points_.size() == 1) {
        p.reach = 67;
    } else if (!p.has(kTurnedBack)) {
        const float x = lag_.target * 0.03125f;
        const float reach = (x < 0 ? -std::pow(-x, 0.6f) : std::pow(x, 0.6f)) * 32.0f;
        if (!(p.reach <= reach)) p.reach = reach;
        if (p.reach < 44) p.reach = 44;
    }
}

StrokeSampler::Point& StrokeSampler::push_point(bool check_point) {
    auto& points = check_point ? check_points_ : points_;
    Vec2 before = pos_;
    if (!points.empty()) {
        Point& last = points.back();
        last.trail_end = slow_.value;
        last.leave_time = now_;
        last.flags &= uint16_t(~kLastPoint);
        before = last.smoothed;
    }
    Point& p = points.emplace_back();
    p.speed = speed_.target;
    p.came_from = before;
    p.rest = p.smoothed = p.farthest = pos_;
    p.trail_start = p.trail_end = points.size() == 1 ? pos_ : slow_.value;
    p.focus_time = p.time = p.settle_time = p.last_settle_time = now_;
    p.flags = uint16_t(kLastPoint | (check_point ? kCheckPoint : 0));
    p.key_id = key_;
    if (!check_point) sync_reach();

    if (points.size() > 1) {
        Point& last = points[points.size() - 2];
        if (points.size() > 2) last.turn_angle = turn(points[points.size() - 3].smoothed, last.smoothed, p.smoothed);
        sync_importance(last);
        const Vec2 lag = last.smoothed - (last.trail_start + last.trail_end) * 0.5f;
        if (check_point) {
            last.slide_pos = last.smoothed;
            find_keys(last);
        } else {
            last.slide_pos = last.smoothed + lag * 0.25f;
            if (lag.length() > 1) last.heading = lag.normalized();
        }
    }
    return p;
}

void StrokeSampler::record(Vec2 pos, double time) {
    now_ = time;
    if (!down_) down_pos_ = pos;
    down_ = true;
    const bool pausing = sync_pace(pos);
    const bool new_key = track_key(pos);
    end_time_ = now_;
    pos_ = pos;

    // The check point on a key drifts to where the finger comes closest to its center.
    if (!check_points_.empty() && check_points_.back().key_id >= 0) {
        Point& p = check_points_.back();
        const Vec2 center = keyboard_.keys[size_t(p.key_id)].center;
        if (distance(pos, center) < distance(p.smoothed, center)) {
            p.smoothed = pos;
            p.settle_time = p.last_settle_time = p.time = now_;
        }
    }
    if (new_key) push_point(true);

    if (points_.empty()) {
        Point& p = push_point(false);
        slow_.reset(pos);
        fast_.reset(pos);
        const float z = keyboard_.key_width * -5.0f;
        resting_.value = {pos.x, pos.y, z};
        resting_.middle = resting_.target = {pos.x, pos.y, 0};
        p.flags |= kFirstPoint | kLastPoint;
        return;
    }
    const float scale = keyboard_.screen_scale;
    if (points_.size() == 1) {
        if (scale * 14.0f <= distance(points_[0].rest, pos)) push_point(false);
        return;
    }
    // Does the finger still go the way from the last but one point to the last?
    Point& p = points_.back();
    const Vec2 origin = points_[points_.size() - 2].smoothed;
    const Vec2 way = pos - origin, first_way = p.rest - origin;
    const float length = way.length(), first_length = first_way.length();
    const float aside = std::fabs((way * first_way.normalized().conjugate()).y);
    const float tolerance = insensitivity(p.duration);
    if (length < first_length + -3.0f) p.flags |= kTurnedBack;
    if (pausing) p.flags |= uint16_t(kPaceChange | kPause | (first_length > 5.6f ? kSlowing : 0));
    if (lag_shrinks_ && distance(pos, slow_.value) < scale * 22.4f) p.flags |= kSlowing;
    if (aside < scale * tolerance * 9.8f && (p.farthest - origin).length() < length) p.farthest = pos;

    if (aside < scale * tolerance * 4.2000003f && (p.smoothed - origin).length() < length && !p.has(kSlowing)) {
        p.smoothed = pos;
        p.focus_time = now_;
        sync_reach();
        return;
    }
    if (!p.has(kTurnedBack) && distance(p.smoothed, pos) < scale * tolerance * 14.0f) return;
    // The corner is where the finger was farthest.
    const Vec2 beyond = p.farthest - p.smoothed;
    if (beyond.length() > scale * 0.1f && dot(beyond.normalized(), (pos - p.smoothed).normalized()) < 0) p.smoothed = p.farthest;
    push_point(false);
}

void StrokeSampler::frame(double time, double elapsed, double frames) {
    const float steps = float(frames);
    record(pos_, time);
    const Vec2 fast_before = fast_.value;
    const Vec3 resting_before = resting_.value;
    resting_.target = {pos_.x, pos_.y, 0};
    fast_.target = slow_.target = pos_;
    fast_.step(std::pow(0.32999998f, steps));
    resting_.chase(0.67f, steps);
    slow_.step(std::pow(0.8f, steps));
    fast_moved_ = distance(fast_before, fast_.value);
    const float resting_moved = (resting_.value - resting_before).length();
    const float lag_before = lag_.value;
    lag_.target = distance(slow_.value, pos_);
    lag_.chase(0.8f, steps);
    lag_shrinks_ = lag_.value < lag_before;

    Point& p = points_.back();
    p.duration = float(elapsed + double(p.duration));
    if (resting_moved < keyboard_.key_width * 0.012f) p.dwell = float(elapsed + double(p.dwell));
    const float rest = clamp01((2.5f - fast_moved_) / 2.5f);
    if (const bool resting = rest > 0.25f; resting != p.resting) {
        p.resting = resting;
        if (resting) p.time = now_;
    }
    p.focus_duration = float(double(rest) * elapsed + double(p.focus_duration));
    sync_reach();
    samples_.push_back({samples_.empty() ? Vec2{} : samples_.back().pos, time, true});
}

// The distance of a key's center, with small vertical errors forgiven.
float StrokeSampler::key_distance(const Point& p, Vec2 center, Vec2 from, bool forgive, float forward) const {
    Vec2 d = center - from;
    if (forgive) {
        if (std::fabs(forward + -1.0f) > 0.01f) d += p.heading * -((1 - forward) * dot(p.heading, d));
        d.x /= keyboard_.x_forgiveness;
    }
    const float slack = keyboard_.row_height * 0.3f;
    if (d.y > 0) d.y -= std::min(d.y, slack);
    else d.y += std::min(-d.y, slack);
    return d.length();
}

void StrokeSampler::score_key(Point& p, const Key& key) const {
    if (key.letter == 0 || key.letter == ' ') return;
    // Fast fingers cut corners and overshoot, so places before and after the point count as well.
    const Vec2 way = p.smoothed - p.came_from;
    const bool important = p.important;
    const float forward = important ? tuning::Moopad_addTraversal_0(p.roughness) : 1.0f;
    const float at = key_distance(p, key.center, p.smoothed, important, forward);
    const float before = key_distance(p, key.center, p.came_from + way * 0.8f, important, forward);
    const float after = key_distance(p, key.center, p.came_from + way * 1.15f, important, forward);
    float d = at;
    if (before < at) d = at * 0.3f + before * 0.7f;
    if (after < at) d = at * 0.3f + after * 0.7f;
    float tap = 1;
    if (important) {
        const float rest = key_distance(p, key.center, p.rest, true, forward);
        if (rest < d) d = d * 0.5f + rest * 0.5f;
        if (p.has(kFirstPoint) && p.has(kLastPoint)) tap = 0.77f;
    }
    d = tap * std::min(d, key_distance(p, key.center, p.slide_pos, important, forward));
    if (!(d < 160)) return;

    float score;
    if (p.has(kCheckPoint)) {
        Vec2 v = key.center - p.smoothed;
        v.x /= keyboard_.key_width;
        v.y /= keyboard_.row_height;
        const float near = 1 - v.length();
        score = near >= 0 ? std::max(std::min(near, 1.0f) * 4.5f, 1.5f) : 1.5f;
    } else {
        score = clamp01((p.reach - d) / p.reach);
        if (p.dwell > 0.06f) score = std::pow(score, tuning::Moopad_addTraversal_1(p.dwell + -0.06f));
        score *= p.importance;
        if (!(score > 0.1f)) return;
    }
    p.keys.push_back({key.center, key.letter, key.altness, score, 1});
    if (key.alt_letter != key.letter) {
        const Vec2 shift{key.alt_letter == kWildcard ? keyboard_.key_width * 0.5f : 10.0f, 0};
        p.keys.push_back({key.center + shift, key.alt_letter, key.altness, score * 0.7f, 1});
    }
}

void StrokeSampler::find_keys(Point& p) const {
    p.keys.clear();
    if (p.has(kCheckPoint)) {
        if (p.key_id >= 0) score_key(p, keyboard_.keys[size_t(p.key_id)]);
    } else if (p.important) {
        for (const Key& k : keyboard_.keys) score_key(p, k);
    }
    legacy_sort(p.keys.begin(), p.keys.end(), [](const KeyHit& a, const KeyHit& b) { return a.score < b.score; });
}

// Drops marks that say the same as another one close by.
void StrokeSampler::finish_paces() {
    std::map<int, Point*> slowest;
    for (Point& p : points_) {
        if (!p.has(kSlowDown)) continue;
        Point*& best = slowest[p.slow_down];
        if (best && best->slow_down_ratio < p.slow_down_ratio) {
            p.flags &= uint16_t(~kSlowDown);
            continue;
        }
        if (best) best->flags &= uint16_t(~kSlowDown);
        best = &p;
    }
    const float unit = keyboard_.unit, near = unit * 0.6f;
    float way = 0, slow_way = -999, slow_time = -999;
    Vec2 slow_direction;
    Point* last = nullptr;
    for (Point& p : points_) {
        Vec2 direction;
        float since = 0, step = 9999;
        if (last) {
            step = distance(last->smoothed, p.smoothed);
            way += distance(p.smoothed, last->smoothed);
            direction = (p.smoothed - last->smoothed).normalized();
            since = float((p.leave_time - start_time_) - double(slow_time));
        }
        if (p.has(kSlowDown)) {
            slow_direction = direction;
            slow_time = float(p.leave_time - start_time_);
            slow_way = way;
        }
        const float slow_step = way - slow_way;
        if (p.has(kPause) && last && step < unit * 0.7f &&
            (since < 0.05f || (step < near && !(last->flags & (kFirstPoint | kLastPoint)) && last->dwell > 0.11f && p.dwell < last->dwell * 0.2f)))
            p.flags &= uint16_t(~kPause);
        if (slow_step < unit * 1.6f && p.has(kSpeedUp)) {
            float same = 2;
            if (since >= 0.05f && near <= slow_step)
                same = tuning::Mootouch_finalizeSlownessDetection_0(dot(direction, slow_direction)) +
                       tuning::Mootouch_finalizeSlownessDetection_1(slow_step / unit) +
                       tuning::Mootouch_finalizeSlownessDetection_2(since);
            if (same > 1.9f) p.flags &= uint16_t(~kSpeedUp);
        }
        last = &p;
    }
    for (Point& p : points_) {
        p.flags &= uint16_t(~kPaceChange);
        if (p.flags & (kPause | kSpeedUp | kSlowDown)) p.flags |= kPaceChange;
    }
}

// Points move while the finger is near them. Their times are looked up in the recording once they are final.
void StrokeSampler::refine_times() {
    const int count = int(samples_.size());
    int i = 0;
    const Point* before = nullptr;
    for (Point& p : points_) {
        if (!p.important) continue;
        float radius = 28;
        if (before) radius = std::min(distance(p.smoothed, before->smoothed) * 0.5f, radius);
        bool found = false;
        float last = 0;
        for (; i < count; ++i) {
            const Sample& s = samples_[size_t(i)];
            if (s.frame) continue;
            const float d = distance(s.pos, p.smoothed);
            if (found) {
                p.last_sample = i;
                if (last < d || d < 5) break;
            } else if (d < radius) {
                if (p.first_sample == -1) p.first_sample = i;
                if (!before || d <= distance(before->smoothed, s.pos)) {
                    p.time = s.time;
                    p.last_sample = i;
                    found = true;
                }
            }
            last = d;
        }
        before = &p;
    }
    for (Point& p : points_) {
        if (!p.important) continue;
        float least = 99999;
        const int to = std::min(p.last_sample + 15, count - 1);
        for (int k = std::max(p.first_sample, 0); k <= to; ++k) {
            const Sample& s = samples_[size_t(k)];
            const float d = distance(s.pos, p.smoothed);
            if (k <= p.last_sample && d < least) {
                p.settle_time = p.last_settle_time = s.time;
                least = d;
            }
            if (d < least + 2.5f) p.last_settle_time = s.time;
        }
        p.time = std::max(p.time, p.settle_time + -0.04);
    }
}

void StrokeSampler::sync_states() {
    float arc = 0;
    Point* last = nullptr;
    for (Point& p : points_) {
        if (last) {
            arc += keyboard_.unit_distance(p.smoothed, last->smoothed);
            p.arc_index = arc;
            p.direction = (p.smoothed - last->smoothed).normalized();
            if (last->has(kFirstPoint)) last->direction = p.direction;
        }
        if (!p.has(kLastPoint)) {
            if (!p.has(kFirstPoint)) {
                if (double(p.duration) < 0.025) {
                    p.flags |= kDoubleSkippable;
                    sync_importance(p);
                }
            } else if (!(double(p.duration) >= 0.025 && p.last_settle_time - p.settle_time >= 0.025)) {
                p.flags |= kDetachable;
            }
        } else if (!p.has(kFirstPoint)) {
            if (p.leave_time - p.settle_time < double(0.025f) && keyboard_.unit_distance(last->smoothed, p.smoothed) < 0.8f)
                p.flags |= kDetachable;
        }
        last = &p;
    }
}

// How likely neighbouring points are the same letter.
void StrokeSampler::sync_skipping() {
    const float scale = keyboard_.screen_scale;
    const double lasted = end_time_ - start_time_;
    for (size_t i = 1; i < points_.size(); ++i) {
        Point &p = points_[i], &last = points_[i - 1];
        const float units = keyboard_.unit_distance(last.smoothed, p.smoothed);
        if (i == 1)
            last.first_stop_weight = tuning::Mootouch_syncDampeningState_0(units / scale) *
                                     tuning::Mootouch_syncDampeningState_1(float(p.time - last.time));
        const float way = distance(p.smoothed, last.smoothed);
        const float cosine = dot((last.slide_pos - last.smoothed).normalized(), (p.slide_pos - p.smoothed).normalized());
        const bool whole = last.has(kFirstPoint) && p.has(kLastPoint);
        double gap = std::fabs(p.settle_time - last.last_settle_time);
        float hurry = 1;
        if (whole) {
            gap = std::min(gap, lasted + -0.04);
            hurry = tuning::Mootouch_syncDampeningState_2(float(lasted));
        }
        const float exponent = last.has(kFirstPoint) ? 1.0f : tuning::Mootouch_syncDampeningState_3(cosine);
        const float at_once = tuning::Mootouch_syncDampeningState_4(float(gap + gap));
        const float skippable = last.has(kDoubleSkippable) ? 0.5f : 1.0f;
        const float close = tuning::Mootouch_syncDampeningState_5(way / keyboard_.unit * hurry * skippable / scale);
        float weight = std::pow(1 - at_once * close, exponent);
        if (p.has(kPause)) weight = weight * 0.5f + 0.5f;
        last.letter_weight = p.index_weight = weight;

        Vec2 d = p.smoothed - last.smoothed;
        d.x = float(1.0 / double(keyboard_.key_width) * double(d.x));
        d.y = float(1.0 / double(keyboard_.row_height) * double(d.y));
        const float apart = tuning::Mootouch_syncDampeningState_6(hurry * d.length() / scale);
        float e = tuning::Mootouch_syncDampeningState_7(float(gap));
        if (whole) e *= tuning::Mootouch_syncDampeningState_8(float(lasted));
        last.next_pair_mult = p.prev_pair_mult = std::pow(apart, e);
    }
}

Stroke StrokeSampler::release(double time) {
    now_ = end_time_ = time;
    finish_paces();
    for (auto* points : {&points_, &check_points_}) {
        if (points->empty()) continue;
        Point& p = points->back();
        p.smoothed = p.farthest = pos_;
        p.trail_end = slow_.value;
        p.leave_time = now_;
        sync_importance(p);
        const Vec2 lag = p.smoothed - (p.trail_start + p.trail_end) * 0.5f;
        if (p.has(kCheckPoint)) {
            p.slide_pos = p.smoothed;
            find_keys(p);
        } else {
            p.slide_pos = p.smoothed + lag * 0.25f;
            if (lag.length() > 1) p.heading = lag.normalized();
        }
        for (Point& q : *points) sync_importance(q);
    }
    refine_times();
    std::erase_if(points_, [](const Point& p) { return !p.important; });
    if (!points_.empty()) points_.back().flags |= kLastPoint;
    sync_states();
    sync_skipping();

    Point* last = nullptr;
    for (Point& p : points_) {
        if (last) {
            const float elapsed = float(p.time - last->last_settle_time);
            if (elapsed > 0.03f) p.roughness = distance(last->smoothed, p.smoothed) / elapsed / 1000.0f;
            else p.roughness = last->has(kFirstPoint) ? 0 : last->roughness;
            if (last->has(kFirstPoint)) last->roughness = p.roughness;
        }
        last = &p;
    }
    for (Point& p : points_) {
        find_keys(p);
        float best = 0;
        for (const KeyHit& k : p.keys) best = std::max(best, k.score);
        if (best > 0.001f)
            for (KeyHit& k : p.keys) k.score *= KeyHit::kMaxScore / best;
    }
    float arc = 0;
    last = nullptr;
    for (Point& p : check_points_) {
        p.time = p.focus_time;
        if (last) p.arc_index = arc += keyboard_.unit_distance(p.smoothed, last->smoothed);
        last = &p;
    }

    Stroke s;
    s.points.assign(points_.begin(), points_.end());
    s.check_points.assign(check_points_.begin(), check_points_.end());
    s.start_time = start_time_;
    s.end_time = end_time_;
    s.released = true;
    s.down_pos = down_pos_;
    s.up_pos = pos_;
    return s;
}

}  // namespace nin
