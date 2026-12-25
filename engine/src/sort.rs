//! Sorting that treats equal elements as Nintype did, which was built with the C++ library of an old GCC. Points can have equal
//! times and words equal scores; which one comes first decides between words, so it must always be the same one.

type Less<'a, T> = &'a mut dyn FnMut(&T, &T) -> bool;

pub fn sort<T: Copy>(v: &mut [T], mut less: impl FnMut(&T, &T) -> bool) {
    if v.len() < 2 {
        return;
    }
    let depth = 2 * v.len().ilog2();
    introsort(v, depth, &mut less);
    let sorted = v.len().min(16);
    insertion_sort(&mut v[..sorted], &mut less);
    for i in sorted..v.len() {
        insert(v, i, &mut less);
    }
}

/// The same for what is not `Copy`.
pub fn sort_vec<T>(v: Vec<T>, mut less: impl FnMut(&T, &T) -> bool) -> Vec<T> {
    let mut order: Vec<usize> = (0..v.len()).collect();
    sort(&mut order, |&a, &b| less(&v[a], &v[b]));
    let mut all: Vec<Option<T>> = v.into_iter().map(Some).collect();
    order.into_iter().filter_map(|i| all[i].take()).collect()
}

fn insert<T: Copy>(v: &mut [T], mut at: usize, less: Less<T>) {
    let value = v[at];
    while at > 0 && less(&value, &v[at - 1]) {
        v[at] = v[at - 1];
        at -= 1;
    }
    v[at] = value;
}

fn insertion_sort<T: Copy>(v: &mut [T], less: Less<T>) {
    for i in 1..v.len() {
        if less(&v[i], &v[0]) {
            v[..=i].rotate_right(1);
        } else {
            insert(v, i, less);
        }
    }
}

fn split<T: Copy>(v: &mut [T], less: Less<T>) -> usize {
    let (a, b, c) = (1, v.len() / 2, v.len() - 1);
    let median = if less(&v[a], &v[b]) {
        if less(&v[b], &v[c]) {
            b
        } else if less(&v[a], &v[c]) {
            c
        } else {
            a
        }
    } else if less(&v[a], &v[c]) {
        a
    } else if less(&v[b], &v[c]) {
        c
    } else {
        b
    };
    v.swap(0, median);
    let pivot = v[0];
    let (mut low, mut high) = (1, v.len());
    loop {
        while low < v.len() && less(&v[low], &pivot) {
            low += 1;
        }
        high -= 1;
        while high > 0 && less(&pivot, &v[high]) {
            high -= 1;
        }
        if low >= high {
            return low;
        }
        v.swap(low, high);
        low += 1;
    }
}

fn introsort<T: Copy>(mut v: &mut [T], mut depth: u32, less: Less<T>) {
    while v.len() > 16 {
        if depth == 0 {
            heap_sort(v, less);
            return;
        }
        depth -= 1;
        let cut = split(v, less);
        let (left, right) = v.split_at_mut(cut);
        introsort(right, depth, less);
        v = left;
    }
}

fn heap_sort<T: Copy>(v: &mut [T], less: Less<T>) {
    for parent in (0..v.len() / 2).rev() {
        sift(v, parent, v[parent], less);
    }
    for last in (1..v.len()).rev() {
        let value = v[last];
        v[last] = v[0];
        sift(&mut v[..last], 0, value, less);
    }
}

fn sift_up<T: Copy>(v: &mut [T], top: usize, mut hole: usize, value: T, less: Less<T>) {
    while hole > top {
        let parent = (hole - 1) / 2;
        if !less(&v[parent], &value) {
            break;
        }
        v[hole] = v[parent];
        hole = parent;
    }
    v[hole] = value;
}

/// Puts a value into the heap below `hole`.
fn sift<T: Copy>(v: &mut [T], mut hole: usize, value: T, less: Less<T>) {
    let (n, top) = (v.len(), hole);
    let mut child = hole;
    while child < (n - 1) / 2 {
        child = 2 * (child + 1);
        if less(&v[child], &v[child - 1]) {
            child -= 1;
        }
        v[hole] = v[child];
        hole = child;
    }
    if n % 2 == 0 && child == (n - 2) / 2 {
        child = 2 * child + 1;
        v[hole] = v[child];
        hole = child;
    }
    sift_up(v, top, hole, value, less);
}

pub fn heap_push<T: Copy>(heap: &mut Vec<T>, value: T, mut less: impl FnMut(&T, &T) -> bool) {
    heap.push(value);
    let hole = heap.len() - 1;
    sift_up(heap, 0, hole, value, &mut less);
}

pub fn heap_pop<T: Copy>(heap: &mut Vec<T>, mut less: impl FnMut(&T, &T) -> bool) -> Option<T> {
    let value = heap.pop()?;
    let Some(&top) = heap.first() else { return Some(value) };
    sift(heap, 0, value, &mut less);
    Some(top)
}
