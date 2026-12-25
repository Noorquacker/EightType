// std::sort as in GCC 4.x's libstdc++. Points can have equal times and candidates equal scores; which one comes
// first decides between words, so the order must not depend on the standard library in use.
#pragma once
#include <algorithm>
#include <cstddef>
#include <iterator>
#include <vector>

namespace nin {
namespace legacy {

template <class It, class Less>
void linear_insert(It at, Less less) {
    auto v = std::move(*at);
    for (It prev = at - 1; less(v, *prev); --prev) {
        *at = std::move(*prev);
        at = prev;
    }
    *at = std::move(v);
}

template <class It, class Less>
void insertion_sort(It first, It last, Less less) {
    if (first == last) return;
    for (It i = first + 1; i != last; ++i) {
        if (less(*i, *first)) {
            auto v = std::move(*i);
            std::move_backward(first, i, i + 1);
            *first = std::move(v);
        } else {
            linear_insert(i, less);
        }
    }
}

template <class It, class Less>
It split(It first, It last, Less less) {
    const It a = first + 1, b = first + (last - first) / 2, c = last - 1;
    if (less(*a, *b)) std::iter_swap(first, less(*b, *c) ? b : less(*a, *c) ? c : a);
    else std::iter_swap(first, less(*a, *c) ? a : less(*b, *c) ? c : b);
    const auto& pivot = *first;
    It lo = first + 1, hi = last;
    for (;;) {
        while (less(*lo, pivot)) ++lo;
        --hi;
        while (less(pivot, *hi)) --hi;
        if (!(lo < hi)) return lo;
        std::iter_swap(lo++, hi);
    }
}

template <class It, class Less>
void introsort(It first, It last, int depth, Less less) {
    while (last - first > 16) {
        if (depth-- == 0) {
            std::make_heap(first, last, less);
            std::sort_heap(first, last, less);
            return;
        }
        const It cut = split(first, last, less);
        introsort(cut, last, depth, less);
        last = cut;
    }
}

template <class It, class T, class Less>
void sift_up(It first, ptrdiff_t hole, T value, Less less) {
    for (ptrdiff_t parent = (hole - 1) / 2; hole > 0 && less(first[parent], value); parent = (hole - 1) / 2) {
        first[hole] = std::move(first[parent]);
        hole = parent;
    }
    first[hole] = std::move(value);
}

}  // namespace legacy

// push_heap and pop_heap on a whole vector; equal elements end up where libstdc++ puts them.
template <class T, class Less>
void legacy_push(std::vector<T>& heap, T value, Less less) {
    heap.push_back(value);
    legacy::sift_up(heap.begin(), ptrdiff_t(heap.size()) - 1, std::move(value), less);
}

template <class T, class Less>
T legacy_pop(std::vector<T>& heap, Less less) {
    T top = std::move(heap.front()), value = std::move(heap.back());
    heap.pop_back();
    if (heap.empty()) return top;
    const ptrdiff_t n = ptrdiff_t(heap.size());
    ptrdiff_t hole = 0, child = 0;
    while (child < (n - 1) / 2) {
        child = 2 * (child + 1);
        if (less(heap[size_t(child)], heap[size_t(child - 1)])) --child;
        heap[size_t(hole)] = std::move(heap[size_t(child)]);
        hole = child;
    }
    if ((n & 1) == 0 && child == (n - 2) / 2) {
        child = 2 * child + 1;
        heap[size_t(hole)] = std::move(heap[size_t(child)]);
        hole = child;
    }
    legacy::sift_up(heap.begin(), hole, std::move(value), less);
    return top;
}

template <class It, class Less>
void legacy_sort(It first, It last, Less less) {
    const auto n = last - first;
    if (n < 2) return;
    int log = 0;
    while (n >> (log + 1)) ++log;
    legacy::introsort(first, last, 2 * log, less);
    if (n > 16) {
        legacy::insertion_sort(first, first + 16, less);
        for (It i = first + 16; i != last; ++i) legacy::linear_insert(i, less);
    } else {
        legacy::insertion_sort(first, last, less);
    }
}

}  // namespace nin
