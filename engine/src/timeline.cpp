#include "nin/timeline.h"

#include <cmath>

#include "legacy_sort.h"
#include "nin/tuning.h"

namespace nin {
namespace {

// Linear interpolation in double precision, `from` when the span is empty.
float interpolate(double t, double t0, float from, double t1, float to) {
    double v = from;
    if (t1 - t0 > 0) v += (double(to) - v) * ((t - t0) / (t1 - t0));
    return float(v);
}

float signed_pow(float v, float e) { return v < 0 ? -std::pow(-v, e) : std::pow(v, e); }

template <TouchPoint::Links TouchPoint::*Link>
void link(std::vector<TouchPoint*>& points) {
    TouchPoint* last = nullptr;
    for (TouchPoint* p : points) {
        if (last) {
            (last->*Link).next = p;
            (p->*Link).prev = last;
        }
        last = p;
    }
}

void link_stroke(Stroke& s, std::vector<TouchPoint>& points) {
    TouchPoint* last = nullptr;
    for (TouchPoint& p : points) {
        p.stroke = &s;
        p.finger = s.finger;
        if (last) {
            last->in_stroke.next = &p;
            p.in_stroke.prev = last;
        }
        last = &p;
    }
}

// Coverage of the point's keys by the finger resting between a and b.
void sync_coverage(TouchPoint& p, Vec2 a, Vec2 b, const KeyboardGeometry& keyboard) {
    if (p.has(kCheckPoint)) {
        p.space_coverage = coverage_score(a, a, keyboard.clamp(p.smoothed), keyboard.unit);
        return;
    }
    p.space_coverage = 1;
    const float e = p.has(kFirstPoint) ? 0.25f : 0.6f;
    for (KeyHit& k : p.keys) k.slide_coverage = std::pow(coverage_score(a, b, k.key, keyboard.unit), e);
}

void consider_next_step(TouchPoint& p, TouchPoint& q) {
    constexpr int filtered = kCheckPoint | kFilteredOut;
    const bool same = p.finger == q.finger;
    const float dt = float(q.time - p.time);
    float w = 1;
    if ((q.flags & filtered) == filtered) return;
    if (same) {
        if (q.finger_stop_index < p.finger_stop_index) return;
        if (double(dt) > 0.14 && p.finger_look_ahead + p.finger_stop_index < q.finger_stop_index) return;
        if (dt < -0.07f) return;
        w = dt > 0.03f ? 1.0f : dt > 0 ? 0.76f : dt > -0.03f ? 0.4f : 0.1f;
        w *= tuning::PathSearch_considerAddingNextStep_0(q.finger_soft_index - p.finger_soft_index);
    }
    if (double(dt) > 0.34 && q.stop_index > p.look_ahead + p.stop_index) return;
    if (p.stop_index - 3 > q.stop_index && p.time - 0.16 > q.leave_time) return;
    if (p.time - 0.24 > q.leave_time) return;
    if (!same) {
        w = dt > -0.05f ? 1.0f : double(dt) > -0.15 ? 0.8f : dt > -0.3f ? 0.6f : 0.1f;
        w *= tuning::PathSearch_considerAddingNextStep_1(q.soft_index - p.soft_index);
    }
    auto& targets = same ? p.next_same_finger : p.next_other_finger;
    double& first = same ? p.first_next_same : p.first_next_other;
    for (const KeyHit& k : q.keys) {
        if (targets.empty() || !(first < q.time)) first = q.time;
        targets.push_back({w * k.score, &q, &k});
    }
}

void consider_slide(TouchPoint& p, TouchPoint& q, bool same_stroke, const KeyboardGeometry& keyboard) {
    if (!q.important || !p.important) return;
    const float dt = float(p.time - q.time);
    if (!(dt >= 0 && dt <= 1)) return;
    const float distance = keyboard.hybrid_distance(p.smoothed, q.smoothed);
    float w = tuning::MooTouchPoint_considerSlideVSHist_0(dt) * tuning::MooTouchPoint_considerSlideVSHist_1(distance);
    if (!same_stroke) w *= 0.5f;
    p.slide_targets.push_back({&q, w});
}

// Which keys the fingers cover about `letters` letters after p.
void sync_ahead(TouchPoint& p, int letters) {
    static constexpr struct {
        const Curve& curve;
        float limit, back;
    } kAhead[] = {{tuning::MooTouchPoint_syncFuturePlanarCoverage_2, 2.3f, -1.3f},
                  {tuning::MooTouchPoint_syncFuturePlanarCoverage_1, 3.5f, -1.1f},
                  {tuning::MooTouchPoint_syncFuturePlanarCoverage_0, 4.4f, -0.8f}};
    const auto& [curve, limit, back] = kAhead[letters - 1];

    PlanarCoverage& same = p.ahead_same[size_t(letters - 1)];
    for (const TouchPoint* q = &p; q; q = q->in_finger.next) {
        const float d = q->soft_index - p.soft_index, fd = q->finger_soft_index - p.finger_soft_index;
        if (limit < d && limit < fd) break;
        const float w = std::max(curve(d), curve(fd));
        if (w > 0.01f) record_keys(same, *q, w);
    }

    PlanarCoverage& other = p.ahead_other[size_t(letters - 1)];
    const float base = float(letters);
    const TouchPoint* q = &p;
    while (back + p.soft_index <= q->soft_index && q->in_all.prev) q = q->in_all.prev;
    for (; q; q = q->in_all.next) {
        if (q->finger == p.finger) continue;
        float d = q->soft_index - p.soft_index;
        const float fd = q->finger_soft_index - p.other_soft_index;
        // Up to one letter of lead of the other finger is forgiven.
        if (d < base) d = std::fabs(base - d) >= 1 ? d + 1 : base;
        if (limit < fd && limit < d) break;
        const float w = std::max(curve(d), curve(fd));
        if (w > 0.01f) record_keys(other, *q, w);
    }
}

}  // namespace

void record_keys(PlanarCoverage& coverage, const TouchPoint& p, float weight) {
    for (const KeyHit& k : p.keys)
        if (const int area = key_area(k.letter); coverable(area))
            coverage.record(area, weight * signed_pow(k.score / KeyHit::kMaxScore, p.has(kCheckPoint) ? 0.3f : 0.9f), p.time);
}

float TouchPoint::soft_distance(const TouchPoint& other) const {
    if (other.finger == finger) return other.finger_soft_index - finger_soft_index;
    const float mine = other.other_soft_index - finger_soft_index, theirs = other.finger_soft_index - other_soft_index;
    const bool later = time < other.time;
    return (later ? mine < theirs : theirs < mine) ? theirs : mine;
}

float TouchPoint::letter_coverage(int letter) const {
    const int area = key_area(letter);
    for (auto k = keys.rbegin(); k != keys.rend(); ++k)
        if (key_area(k->letter) == area) return k->score / KeyHit::kMaxScore;
    return 0;
}

float TimeMap::operator()(float x) const {
    if (points_.empty()) return 0;
    const auto after = points_.upper_bound(x);
    if (after == points_.begin()) return after->second;
    const auto before = std::prev(after);
    if (after == points_.end()) return before->second;
    const float t = (x - before->first) / (after->first - before->first);
    return (1 - t) * before->second + t * after->second;
}

float TimeMap::extrapolate(float x) const {
    if (points_.size() < 2) return points_.empty() ? 0 : points_.begin()->second;
    auto b = points_.upper_bound(x);
    if (b == points_.end()) --b;
    if (b == points_.begin()) ++b;
    const auto a = std::prev(b);
    const float t = (x - a->first) / (b->first - a->first);
    return (1 - t) * a->second + t * b->second;
}

bool TouchPoint::probably(char letter, float score) const {
    return std::any_of(keys.begin(), keys.end(), [&](const KeyHit& k) { return k.letter == letter && score < k.score; });
}

float Stroke::lowest_y() const {
    float y = 0;
    for (const TouchPoint& p : points) y = std::max(y, std::max(p.rest.y, p.smoothed.y));
    return y;
}

bool Stroke::is_simple_tap(const KeyboardGeometry& keyboard) const {
    const float screen_scale = keyboard.screen_scale;
    if (!released) return !(distance(down_pos, up_pos) > 10.0f);
    const float moved = points.empty() ? 0 : keyboard.unit_distance(down_pos, up_pos);
    if (screen_scale * 1.2f < moved) return false;
    if (points.empty()) return true;
    if (points.front().double_letter > 0.1f) return false;
    for (const TouchPoint& p : points)
        if (p.key_id != points.front().key_id) return false;
    const float allowed = tuning::Mootouch_isSimpleTap(float(end_time - start_time));
    return distance(points.front().rest, points.back().smoothed) < allowed * screen_scale * 40.0f;
}

TouchPoint* Stroke::closest_stop(const TouchPoint& p) {
    TouchPoint* last = nullptr;
    for (TouchPoint& q : points) {
        if (!q.is_stop()) continue;
        if (p.focus_time < q.focus_time + double(0.01f)) {
            if (!last) return &q;
            const float d0 = distance(p.smoothed, last->smoothed), d1 = distance(p.smoothed, q.smoothed);
            const float t0 = float(std::fabs(p.time - last->time)), t1 = float(std::fabs(p.time - q.time));
            return d0 / (d0 + d1) * 0.6f + t0 / (t0 + t1) * 0.4f < 0.5f ? last : &q;
        }
        last = &q;
    }
    return last;
}

void Timeline::gather(std::vector<Stroke> input, const KeyboardGeometry& keyboard, const TimelineOptions& options) {
    *this = {};
    strokes = std::move(input);
    assign_fingers(keyboard.width);
    order_points();
    sync_stops(keyboard);
    sync_times();
    sync_double_letters(options);
    only_taps = std::all_of(strokes.begin(), strokes.end(), [&](const Stroke& s) { return s.is_simple_tap(keyboard); });
    backtravel_exponent = only_taps ? 2.4f : 1.0f;
    backtouch_exponent = only_taps ? 3.9f : 1.0f;
    for (auto& points : finger_stops) sync_finger_index(points);
    sync_other_finger_index(1);
    sync_other_finger_index(2);
    sync_soft_index();
    sync_check_point_index();
    sync_time_maps();
    sync_next_steps();
    sync_slide_targets(keyboard);
    for (TouchPoint* p : all) {
        for (int letters = 1; letters <= 3; ++letters) sync_ahead(*p, letters);
        p->ahead_other_from = p->ahead_other[0].empty() ? p->time : p->ahead_other[0].first_time();
        p->ahead_same_from = p->ahead_same[0].first_time();
    }
    chars_per_minute = (last_soft_index + 1) / (std::fabs(float(end - start)) + 0.15f) * 60.0f / 5.0f;
    sync_overlaps();
    sync_word_score_weight();
}

// A stroke belongs to the finger of its half of the keyboard, unless that one is still busy.
void Timeline::assign_fingers(int width) {
    std::vector<Stroke*> by_start;
    for (Stroke& s : strokes) by_start.push_back(&s);
    std::stable_sort(by_start.begin(), by_start.end(), [](const Stroke* a, const Stroke* b) { return a->start_time < b->start_time; });
    for (Stroke* s : by_start) {
        if (s->finger == 0) {
            Vec2 sum;
            for (const TouchPoint& p : s->points) sum += p.smoothed;
            const Vec2 average = s->points.empty() ? s->up_pos : sum * (1.0f / float(s->points.size()));
            s->finger = average.x < float(width / 2) ? 1 : 2;
        }
        for (Stroke& t : strokes)
            if (t.finger == 0 && double(0.01f) + t.end_time > s->start_time && t.start_time < double(0.01f) + s->end_time) t.finger = 3 - s->finger;
    }
    for (Stroke& s : strokes) {
        for (TouchPoint& p : s.points) p.finger = s.finger;
        for (TouchPoint& p : s.check_points) p.finger = s.finger;
    }
}

void Timeline::order_points() {
    for (Stroke& s : strokes) {
        link_stroke(s, s.points);
        link_stroke(s, s.check_points);
        for (TouchPoint& p : s.points)
            if (p.is_stop()) all.push_back(&p);
        for (TouchPoint& p : s.check_points) all.push_back(&p);
    }
    legacy_sort(all.begin(), all.end(), [](const TouchPoint* a, const TouchPoint* b) { return a->time < b->time; });
    int index = 0;
    for (TouchPoint* p : all) {
        const int f = p->finger == 2;
        p->stop_index = int(stops.size());
        p->index = index++;
        p->finger_stop_index = int(finger_stops[f].size());
        finger_all[f].push_back(p);
        if (!p->is_stop()) continue;
        stops.push_back(p);
        finger_stops[f].push_back(p);
        important_count += p->important;
    }
    link<&TouchPoint::in_all>(all);
    link<&TouchPoint::among_stops>(stops);
    for (int f = 0; f < 2; ++f) {
        link<&TouchPoint::in_finger>(finger_all[f]);
        link<&TouchPoint::among_finger_stops>(finger_stops[f]);
    }
}

void Timeline::sync_stops(const KeyboardGeometry& keyboard) {
    for (Stroke& s : strokes) {
        for (TouchPoint& c : s.check_points) {
            c.stop = s.closest_stop(c);
            c.stop_before = &s.points.front();
            for (TouchPoint& p : s.points) {
                if (c.time < p.time) break;
                c.stop_before = &p;
            }
            sync_coverage(c, keyboard.clamp(c.stop->smoothed), keyboard.clamp(c.stop->rest), keyboard);
            if (c.stop->visitation || c.keys.empty()) continue;
            const KeyHit& k = c.keys.front();
            auto& merged = c.stop->merged_keys;
            const auto known = std::find_if(merged.begin(), merged.end(), [&](const KeyHit& m) { return m.letter == k.letter; });
            if (known == merged.end()) merged.push_back(k);
            else if (known->score < k.score) *known = k;
        }
        for (TouchPoint& p : s.points) sync_coverage(p, keyboard.clamp(p.smoothed), keyboard.clamp(p.rest), keyboard);
        for (TouchPoint& p : s.points)
            if (!p.is_stop()) p.nearest_stop_index = s.closest_stop(p)->stop_index;
        for (TouchPoint& c : s.check_points) c.nearest_stop_index = c.stop->stop_index;
    }
}

void Timeline::sync_times() {
    bool first = true;
    for (Stroke& s : strokes) {
        start = first ? s.start_time : std::min(start, s.start_time);
        end = first ? s.end_time : std::max(end, s.end_time);
        first_focus = first ? s.first_focus_time() : std::min(first_focus, s.first_focus_time());
        first = false;
        const int n = int(s.points.size());
        point_count += n;
        if (n > 1) {
            any_slide = true;
            slide_point_count += n;
        }
        for (const TouchPoint& p : s.points) dwell_point_count += p.dwell > 0.04f;
    }
    for (Stroke& s : strokes) s.starts_together = s.start_time - start < 0.04;
}

void Timeline::sync_double_letters(const TimelineOptions& options) {
    if (stops.empty()) return;
    if (options.hinted_double_letters)
        for (TouchPoint* p : stops) p->double_letter = std::max(p->double_letter, p->double_letter_hint);
    if (!options.dwell_double_letters) return;
    // A stop is a double letter if the finger rested much longer than on average, with the other one up.
    float total = 0;
    for (TouchPoint* p : stops)
        if (!p->stroke->force_touch) {
            p->double_letter = 0;
            total += p->dwell;
        }
    const float threshold = total / float(stops.size()) * 1.6f;
    for (TouchPoint* p : stops) {
        if (p->stroke->force_touch || !(threshold < p->dwell)) continue;
        const bool alone = std::none_of(strokes.begin(), strokes.end(), [&](const Stroke& s) {
            return p->stroke != &s && p->time < s.end_time + double(0.04f) && s.start_time - double(0.04f) < p->time;
        });
        if (alone) p->double_letter = tuning::PathSearch_syncDoubleLetterAllowances(p->dwell);
    }
}

void Timeline::sync_finger_index(std::vector<TouchPoint*>& points) {
    float index = 0;
    for (size_t i = 0; i < points.size(); ++i) {
        TouchPoint& p = *points[i];
        float letters = 0;
        for (size_t j = i + 1; j < points.size() && !(letters >= 1.98f); ++j) {
            letters += points[j]->index_weight;
            p.finger_look_ahead = int(j - i);
        }
        const float half = p.double_letter * 0.5f;
        index += half;
        p.finger_soft_index = index;
        index = half + index + (p.has(kDoubleSkippable) ? p.letter_weight * 0.5f : p.letter_weight);
    }
}

void Timeline::sync_other_finger_index(int finger) {
    TouchPoint* last = nullptr;
    TouchPoint* cur = all.empty() ? nullptr : all.front();
    for (TouchPoint* p : all) {
        if (!p->important || p->finger != finger) continue;
        for (; cur != p; cur = cur->in_all.next)
            if (cur->finger != finger)
                cur->other_soft_index = last ? interpolate(cur->time, last->time, last->finger_soft_index, p->time, p->finger_soft_index)
                                             : p->finger_soft_index;
        last = p;
    }
    if (!last) return;
    for (; cur; cur = cur->in_all.next)
        if (cur->finger != finger) cur->other_soft_index = last->finger_soft_index;
}

// The index over both fingers advances with either finger's own index.
void Timeline::sync_soft_index() {
    struct Entry {
        TouchPoint* point;
        double time;
        int finger;
        float index[2];
    };
    std::vector<Entry> entries;
    for (TouchPoint* p : stops) {
        const bool first = p->finger == 1;
        entries.push_back({p, p->time, p->finger,
                           {first ? p->finger_soft_index : p->other_soft_index, first ? p->other_soft_index : p->finger_soft_index}});
    }
    float last[2] = {};
    if (!finger_stops[0].empty() && !finger_stops[1].empty()) {
        // Before its first point a finger ramps up to index 0; the later finger does more of that.
        const double t0 = finger_stops[0].front()->time, t1 = finger_stops[1].front()->time;
        const float d0 = float(t0 - start), d1 = float(t1 - start);
        const float lead = tuning::PathSearch_syncGenericForelookAllowances(std::fabs(d0 - d1));
        const float share = (d0 + lead) / ((d0 + d1) + (lead + lead));
        for (int i = 0; i < 20; ++i) {
            const float back = -(float(i) / 20.0f);
            const double dt = double(float(i) / 20.0f * 0.2f);
            last[0] = share * back;
            last[1] = (1 - share) * back;
            entries.push_back({nullptr, t0 - dt, 1, {last[0], 0}});
            entries.push_back({nullptr, t1 - dt, 2, {0, last[1]}});
        }
    }
    legacy_sort(entries.begin(), entries.end(), [](const Entry& a, const Entry& b) { return a.time < b.time; });

    // The ramp entries of one finger get the other finger's index interpolated.
    Entry *pending[2] = {}, *seen[2] = {};
    for (Entry& e : entries) {
        const int f = e.finger != 1, o = !f;
        if (!e.point) pending[f] = &e;
        if (Entry* w = pending[o]) {
            const Entry* s = seen[f];
            w->index[f] = s ? interpolate(w->time, s->time, s->index[f], e.time, e.index[f]) : e.index[f];
            pending[o] = nullptr;
        }
        seen[f] = &e;
    }
    for (int f = 0; f < 2; ++f)
        if (pending[f]) pending[f]->index[!f] = seen[!f]->index[!f];
    for (int f = 0; f < 2; ++f) {
        float least = 999;
        for (auto e = entries.rbegin(); e != entries.rend(); ++e)
            if (e->index[f] < 0 || least < 0) e->index[f] = least = std::min(e->index[f], least);
    }

    float index = 0, forced = 0, lowest = 9999;
    for (const Entry& e : entries) {
        const float step = (e.index[0] - last[0]) + (e.index[1] - last[1]);
        index += step;
        if (e.point) {
            if (e.point->has(kForcedLetter)) forced += step;
            e.point->soft_index = index;
            lowest = std::min(lowest, index);
        }
        last[0] = e.index[0];
        last[1] = e.index[1];
    }
    last_soft_index = index;
    forced_soft_index = forced;
    if (lowest + 0.01f < index)
        for (TouchPoint* p : stops) p->soft_index = index + index / (index - lowest) * (p->soft_index - index);

    for (size_t i = 0; i < stops.size(); ++i) {
        float letters = 0;
        for (size_t j = i + 1; j < stops.size(); ++j) {
            letters += stops[j]->soft_index - stops[j - 1]->soft_index;
            stops[i]->look_ahead = int(j - i);
            if (letters >= 2.98f) break;
        }
    }
}

void Timeline::sync_check_point_index() {
    TouchPoint* last = nullptr;
    for (TouchPoint* p : all) {
        if (p->has(kCheckPoint)) {
            const TouchPoint& s = *p->stop;
            const bool after = !(p->time < s.time);
            const TouchPoint* o = after ? s.among_finger_stops.next : s.among_finger_stops.prev;
            p->finger_soft_index = !o     ? s.finger_soft_index
                                   : after ? interpolate(p->time, s.time, s.finger_soft_index, o->time, o->finger_soft_index)
                                           : interpolate(p->time, o->time, o->finger_soft_index, s.time, s.finger_soft_index);
        }
        if (!p->important) continue;
        if (last)
            for (TouchPoint* q = last->in_all.next; q != p; q = q->in_all.next)
                if (q->has(kCheckPoint)) q->soft_index = interpolate(q->time, last->time, last->soft_index, p->time, p->soft_index);
        last = p;
    }
    if (!last) return;
    for (TouchPoint* q = last->in_all.next; q; q = q->in_all.next)
        if (q->has(kCheckPoint)) q->soft_index = last->soft_index;
}

void Timeline::sync_time_maps() {
    for (const TouchPoint* p : stops) {
        const float t = float(p->focus_time - start);
        time_at_index.set(p->soft_index, t);
        index_at_time.set(t, p->soft_index);
        if (single_stroke()) time_at_arc.set(p->arc_index, t);
    }
    for (int f = 0; f < 2; ++f)
        for (const TouchPoint* p : finger_stops[f]) {
            const float t = float(p->focus_time - start);
            finger_time_at_index[f].set(p->finger_soft_index, t);
            finger_index_at_time[f].set(t, p->finger_soft_index);
        }
}

void Timeline::sync_next_steps() {
    for (Stroke& s : strokes)
        for (TouchPoint& p : s.points) {
            for (Stroke& t : strokes) {
                for (TouchPoint& q : t.points) consider_next_step(p, q);
                for (TouchPoint& q : t.check_points) consider_next_step(p, q);
            }
            legacy_sort(p.next_same_finger.begin(), p.next_same_finger.end(),
                        [](const auto& a, const auto& b) { return b.score < a.score; });
        }
}

void Timeline::sync_slide_targets(const KeyboardGeometry& keyboard) {
    for (Stroke& s : strokes)
        for (TouchPoint& p : s.points) {
            for (Stroke& t : strokes) {
                if (!(t.start_time < s.end_time)) continue;
                for (TouchPoint& q : t.points)
                    if (&p != &q && q.time < p.time) consider_slide(p, q, &t == &s, keyboard);
            }
            // (The original orders equal weights by address.)
            std::sort(p.slide_targets.begin(), p.slide_targets.end(), [](const auto& a, const auto& b) {
                return a.weight != b.weight ? b.weight < a.weight : a.from->index < b.from->index;
            });
            if (p.slide_targets.size() > 3) p.slide_targets.resize(3);
        }
}

void Timeline::sync_overlaps() {
    for (Stroke& s : strokes)
        for (TouchPoint& c : s.check_points) {
            const float t = float(c.time - start);
            c.overlapped = std::any_of(strokes.begin(), strokes.end(), [&](const Stroke& o) {
                return (o.finger == 1) != (s.finger == 1) && float(o.start_time - start) + -0.03f <= t && t < float(o.end_time - start) + 0.03f;
            });
            overlapped_count += c.overlapped;
        }
}

void Timeline::sync_word_score_weight() {
    // Groups of strokes that overlap in time.
    std::vector<int> group(strokes.size(), -1);
    int groups = 0;
    for (size_t i = 0; i < strokes.size(); ++i) {
        if (group[i] != -1) continue;
        for (size_t j = 0; j < strokes.size() && group[i] == -1; ++j)
            if (i != j && strokes[i].overlaps(strokes[j])) group[i] = group[j];
        if (group[i] != -1) continue;
        group[i] = groups;
        for (size_t j = 0; j < strokes.size(); ++j)
            if (i != j && strokes[i].overlaps(strokes[j])) group[j] = groups;
        ++groups;
    }
    const float taps = point_count ? 1 - float(slide_point_count) / float(point_count) : 1;
    const float separate = important_count ? float((groups - 1) / important_count) * 0.5f : 0;
    const float shortness = tuning::PathSearch_syncWordMultness(float(important_count));
    const float certainty = (1 - shortness) + shortness * (separate + taps * 0.5f);
    const float dwells = single_stroke() ? std::pow(std::clamp(float(dwell_point_count) / 3.0f, 0.0f, 1.0f), 0.4f)
                                         : std::clamp(float(dwell_point_count) / 5.0f, 0.0f, 1.0f);
    word_score_weight = 1 - (dwells + (1 - dwells) * certainty);
}

}  // namespace nin
