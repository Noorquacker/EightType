//! The word list as a compressed trie: every node holds up to eight letters.

use std::collections::BTreeMap;
use std::ops::Range;

use crate::keys::{WILDCARD, dictionary_letter};
use crate::text::lower;

#[derive(Clone, Debug, Default, PartialEq)]
pub struct Word {
    /// In lower case, with accents and apostrophes, but "iPhone"; see [`crate::text`] for the rest.
    pub text: String,
    /// How common it is.
    pub score: u8,
    pub flags: u32,
}

impl Word {
    /// Besides one of the next two: "us", "bill"
    pub const LOWER_CASE_TOO: u32 = 1 << 5;
    /// "London", "I'll"
    pub const FIRST_CAPITAL: u32 = 1 << 6;
    /// "USB"; both: "Aids"
    pub const ALL_CAPITALS: u32 = 1 << 7;
    pub const DISABLED: u32 = 1 << 17;

    pub fn new(text: &str, score: u8) -> Word {
        Word { text: text.to_owned(), score, flags: 0 }
    }

    pub fn has(&self, flag: u32) -> bool {
        self.flags & flag != 0
    }
}

pub const NODE_LETTERS: usize = 8;
pub const ROOT: u32 = 0;

#[derive(Clone, Copy, Debug, Default)]
pub struct Node {
    letters: [u8; NODE_LETTERS],
    length: u8,
    /// Letters from this node's start to the nearest end of a word.
    pub shortest: u8,
    /// The best of its words.
    pub score: u8,
    pub parent: u32,
    /// Letters before this node.
    pub depth: u32,
    first_child: u32,
    child_count: u32,
    first_word: u32,
    word_count: u32,
}

impl Node {
    pub fn letters(&self) -> &[u8] {
        &self.letters[..self.length as usize]
    }

    pub fn ends_word(&self) -> bool {
        self.word_count != 0
    }

    pub fn end_depth(&self) -> u32 {
        self.depth + u32::from(self.length)
    }

    fn children(&self) -> Range<usize> {
        self.first_child as usize..(self.first_child + self.child_count) as usize
    }

    fn words(&self) -> Range<usize> {
        self.first_word as usize..(self.first_word + self.word_count) as usize
    }

    fn set_letters(&mut self, letters: &[u8]) {
        self.letters = [0; NODE_LETTERS];
        self.letters[..letters.len()].copy_from_slice(letters);
        self.length = letters.len() as u8;
    }
}

#[derive(Clone, Debug)]
pub struct Dictionary {
    nodes: Vec<Node>,
    children: Vec<u32>,
    words: Vec<Word>,
}

impl Default for Dictionary {
    /// No words
    fn default() -> Dictionary {
        Dictionary { nodes: vec![Node { shortest: 255, ..Node::default() }], children: Vec::new(), words: Vec::new() }
    }
}

/// How a word is spelled in the trie: lower case letters, and wildcards for everything else.
pub fn spell(text: &str) -> Vec<u8> {
    text.chars().map(dictionary_letter).collect()
}

impl Dictionary {
    pub fn new(words: Vec<Word>) -> Dictionary {
        if words.is_empty() {
            return Dictionary::default();
        }
        let mut words: Vec<(Vec<u8>, Option<Word>)> = words.into_iter().map(|w| (spell(&w.text), Some(w))).collect();
        words.sort_by(|a, b| a.0.cmp(&b.0));
        let mut d = Dictionary { nodes: Vec::new(), children: Vec::new(), words: Vec::with_capacity(words.len()) };
        d.build(&mut words, None, 0);
        d.sync_children();
        d
    }

    /// Reads lines of a word, its score from 0 to 255 and optionally its flags (hexadecimal), with tabs in between.
    pub fn parse(lines: &str) -> Dictionary {
        let word = |line: &str| {
            let mut fields = line.split('\t');
            let text = fields.next().filter(|t| !t.is_empty())?;
            let score = leading_number(fields.next()?)?.clamp(0, 255) as u8;
            let flags = fields.next().and_then(|f| u32::from_str_radix(f.trim_end(), 16).ok()).unwrap_or(0);
            Some(Word { text: text.to_owned(), score, flags })
        };
        Dictionary::new(lines.split('\n').filter_map(word).collect())
    }

    /// Adds the node for words that share their first `depth` letters, and all below. The root itself has no letters.
    fn build(&mut self, words: &mut [(Vec<u8>, Option<Word>)], parent: Option<u32>, depth: usize) {
        let (Some((first, _)), Some((last, _))) = (words.first(), words.last()) else { return };
        let same = first[depth..].iter().zip(&last[depth..]).take(NODE_LETTERS).take_while(|(a, b)| a == b).count();
        let end = if parent.is_some() { depth + same } else { depth };
        let mut node = Node { parent: parent.unwrap_or(ROOT), depth: depth as u32, first_word: self.words.len() as u32, ..Node::default() };
        node.set_letters(&first[depth..end]);
        node.shortest = words.iter().map(|(s, _)| s.len() - depth).min().unwrap_or(0).min(255) as u8;
        let ending = words.partition_point(|(s, _)| s.len() == end);
        for word in words[..ending].iter_mut().filter_map(|(_, w)| w.take()) {
            node.score = node.score.max(word.score);
            node.word_count += 1;
            self.words.push(word);
        }
        let me = self.nodes.len() as u32;
        self.nodes.push(node);
        // The children start with the letter they are told apart by.
        for below in words[ending..].chunk_by_mut(|a, b| a.0[end] == b.0[end]) {
            self.build(below, Some(me), end);
        }
    }

    fn sync_children(&mut self) {
        for i in 1..self.nodes.len() {
            let parent = self.nodes[i].parent as usize;
            self.nodes[parent].child_count += 1;
        }
        let mut total = 0;
        for n in &mut self.nodes {
            n.first_child = total;
            total += n.child_count;
            n.child_count = 0;
        }
        self.children = vec![0; total as usize];
        for i in 1..self.nodes.len() {
            let parent = self.nodes[i].parent as usize;
            let p = &mut self.nodes[parent];
            self.children[(p.first_child + p.child_count) as usize] = i as u32;
            p.child_count += 1;
        }
    }

    pub fn node(&self, i: u32) -> &Node {
        &self.nodes[i as usize]
    }

    pub fn node_count(&self) -> usize {
        self.nodes.len()
    }

    pub fn children(&self, n: &Node) -> &[u32] {
        &self.children[n.children()]
    }

    pub fn words_of(&self, n: &Node) -> &[Word] {
        &self.words[n.words()]
    }

    pub fn words(&self) -> &[Word] {
        &self.words
    }

    /// From the root to the end of the node.
    pub fn spelling(&self, mut i: u32) -> Vec<u8> {
        let mut out = vec![0; self.node(i).end_depth() as usize];
        loop {
            let n = self.node(i);
            out[n.depth as usize..n.end_depth() as usize].copy_from_slice(n.letters());
            if i == ROOT {
                return out;
            }
            i = n.parent;
        }
    }

    fn node_of(&self, spelling: &[u8]) -> Option<u32> {
        let mut path = TriePath::new(self);
        (spelling.iter().all(|&c| path.advance(c)) && path.ends_word()).then_some(path.node)
    }

    fn index_of(&self, text: &str) -> Option<(u32, usize)> {
        let node = self.node_of(&spell(text))?;
        let wanted = lower(text);
        let index = self.node(node).words().find(|&i| self.words[i].text == wanted || lower(&self.words[i].text) == wanted)?;
        Some((node, index))
    }

    /// Whatever its case
    pub fn find(&self, text: &str) -> Option<&Word> {
        self.index_of(text).map(|(_, i)| &self.words[i])
    }

    /// Changes how common a word is, as when it has been used. False if there is no such word.
    pub fn set_score(&mut self, text: &str, score: u8) -> bool {
        let Some((node, index)) = self.index_of(text) else { return false };
        self.words[index].score = score;
        self.sync_node(node);
        true
    }

    /// Updates what a node knows of its words and of the ones below.
    fn sync_node(&mut self, i: u32) {
        let n = *self.node(i);
        let below = self.children(&n).iter().map(|&c| self.node(c).shortest).min().unwrap_or(255);
        let nearest = if n.ends_word() { 0 } else { below };
        let score = self.words_of(&n).iter().map(|w| w.score).max().unwrap_or(0);
        let n = &mut self.nodes[i as usize];
        n.score = score;
        n.shortest = nearest.saturating_add(n.length);
    }

    /// And of all above it.
    fn sync_up(&mut self, mut i: u32) {
        loop {
            self.sync_node(i);
            if i == ROOT {
                return;
            }
            i = self.node(i).parent;
        }
    }

    fn add_child(&mut self, parent: u32, child: u32) {
        let p = self.nodes[parent as usize];
        let at = p.first_child + p.child_count;
        self.children.insert(at as usize, child);
        for n in self.nodes.iter_mut().filter(|n| n.first_child >= at) {
            n.first_child += 1;
        }
        let p = &mut self.nodes[parent as usize];
        if p.child_count == 0 {
            p.first_child = at;
        }
        p.child_count += 1;
    }

    /// Leaves the first `length` letters in the node and moves the rest, with all that follows, to a new one below.
    fn split(&mut self, i: u32, length: usize) {
        let below = self.nodes.len() as u32;
        let whole = self.nodes[i as usize];
        let mut rest = Node { parent: i, depth: whole.depth + length as u32, ..whole };
        rest.set_letters(&whole.letters()[length..]);
        for c in rest.children() {
            self.nodes[self.children[c] as usize].parent = below;
        }
        let n = &mut self.nodes[i as usize];
        n.set_letters(&whole.letters()[..length]);
        n.first_child = self.children.len() as u32;
        n.first_word = self.words.len() as u32;
        n.child_count = 0;
        n.word_count = 0;
        self.nodes.push(rest);
        self.sync_node(below);
        self.add_child(i, below);
    }

    fn insert_word(&mut self, i: u32, word: Word) {
        let words = self.words.len() as u32;
        let n = &mut self.nodes[i as usize];
        if n.word_count == 0 {
            n.first_word = words;
        }
        let at = n.first_word + n.word_count;
        n.word_count += 1;
        self.words.insert(at as usize, word);
        for (other, n) in self.nodes.iter_mut().enumerate() {
            if other != i as usize && n.first_word >= at {
                n.first_word += 1;
            }
        }
    }

    /// A word that exists is replaced. This moves all others, which is fast enough for the few words that a user adds.
    pub fn add(&mut self, word: Word) {
        if let Some((node, index)) = self.index_of(&word.text) {
            self.words[index] = word;
            self.sync_node(node);
            return;
        }
        let spelling = spell(&word.text);
        let mut at = ROOT;
        let mut rest = &spelling[..];
        while !rest.is_empty() {
            let next = self.children(self.node(at)).iter().copied().find(|&c| self.node(c).letters[0] == rest[0]);
            let Some(next) = next else {
                let (letters, after) = rest.split_at(rest.len().min(NODE_LETTERS));
                let child = self.nodes.len() as u32;
                let mut node = Node { shortest: 255, parent: at, depth: self.node(at).end_depth(), ..Node::default() };
                node.set_letters(letters);
                node.first_child = self.children.len() as u32;
                node.first_word = self.words.len() as u32;
                self.nodes.push(node);
                self.add_child(at, child);
                at = child;
                rest = after;
                continue;
            };
            at = next;
            let same = self.node(at).letters().iter().zip(rest).take_while(|(a, b)| a == b).count();
            if same < self.node(at).letters().len() {
                self.split(at, same);
            }
            rest = &rest[same..];
        }
        self.insert_word(at, word);
        self.sync_up(at);
    }

    pub fn remove(&mut self, text: &str) -> bool {
        let Some((mut at, index)) = self.index_of(text) else { return false };
        self.words.remove(index);
        for n in self.nodes.iter_mut().filter(|n| n.first_word as usize > index) {
            n.first_word -= 1;
        }
        self.nodes[at as usize].word_count -= 1;
        loop {
            self.sync_node(at);
            if at == ROOT {
                return true;
            }
            let n = *self.node(at);
            if n.word_count == 0 && n.child_count == 0 {
                // Nothing left below: takes the node off its parent. Its place stays unused.
                let siblings = self.node(n.parent).children();
                if let Some(child) = siblings.clone().find(|&c| self.children[c] == at) {
                    self.children.remove(child);
                    for other in self.nodes.iter_mut().filter(|o| o.first_child as usize > child) {
                        other.first_child -= 1;
                    }
                    self.nodes[n.parent as usize].child_count -= 1;
                }
            }
            at = n.parent;
        }
    }

    /// The accented letters in its words, the ones that are used most first.
    pub fn accented_letters(&self) -> Vec<char> {
        let mut used = BTreeMap::new();
        for w in &self.words {
            for c in w.text.chars().map(crate::text::to_lower).filter(|c| !c.is_ascii()) {
                *used.entry(c).or_insert(0u64) += u64::from(w.score);
            }
        }
        let mut out: Vec<(char, u64)> = used.into_iter().collect();
        out.sort_by_key(|&(_, times)| std::cmp::Reverse(times));
        out.into_iter().map(|(c, _)| c).collect()
    }
}

fn leading_number(text: &str) -> Option<i32> {
    let digits = text.strip_prefix('-').unwrap_or(text).bytes().take_while(u8::is_ascii_digit).count();
    text[..text.len() - text.strip_prefix('-').unwrap_or(text).len() + digits].parse().ok()
}

/// A position in the trie while a word is being spelled.
#[derive(Clone, Copy, Debug)]
pub struct TriePath<'d> {
    dictionary: &'d Dictionary,
    node: u32,
    pos: u32,
}

impl<'d> TriePath<'d> {
    pub fn new(dictionary: &'d Dictionary) -> TriePath<'d> {
        TriePath { dictionary, node: ROOT, pos: 0 }
    }

    pub fn node(&self) -> &'d Node {
        self.dictionary.node(self.node)
    }

    pub fn node_index(&self) -> u32 {
        self.node
    }

    /// Tells apart what was spelled.
    pub fn id(&self) -> u64 {
        u64::from(self.node) << 32 | u64::from(self.length())
    }

    pub fn length(&self) -> u32 {
        self.node().depth + self.pos
    }

    /// The letters of the node that are spelled.
    pub fn letters_of_node(&self) -> usize {
        self.pos as usize
    }

    fn at_end_of_node(&self) -> bool {
        self.pos == u32::from(self.node().length)
    }

    pub fn ends_word(&self) -> bool {
        self.at_end_of_node() && self.node().ends_word()
    }

    pub fn words(&self) -> &'d [Word] {
        if self.at_end_of_node() { self.dictionary.words_of(self.node()) } else { &[] }
    }

    pub fn can_go_on(&self) -> bool {
        !self.at_end_of_node() || self.node().child_count > 0
    }

    pub fn advance(&mut self, letter: u8) -> bool {
        let n = self.node();
        if let Some(&next) = n.letters().get(self.pos as usize) {
            self.pos += u32::from(next == letter);
            return next == letter;
        }
        let child = self.dictionary.children(n).iter().find(|&&c| self.dictionary.node(c).letters[0] == letter);
        if let Some(&child) = child {
            self.node = child;
            self.pos = 1;
        }
        child.is_some()
    }

    pub fn can_advance(mut self, letters: &[u8]) -> bool {
        letters.iter().all(|&c| self.advance(c))
    }

    pub fn can_advance_after_apostrophe(self, letter: u8) -> bool {
        self.can_advance(&[WILDCARD, letter])
    }

    /// Letters that may stand between here and `letter`.
    pub fn letters_before(&self, letter: u8) -> Vec<u8> {
        let n = self.node();
        let fits = |between: &u8| self.can_advance(&[*between, letter]);
        match n.letters().get(self.pos as usize) {
            Some(next) => Some(*next).filter(fits).into_iter().collect(),
            None => self.dictionary.children(n).iter().map(|&c| self.dictionary.node(c).letters[0]).filter(fits).collect(),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Everything a dictionary says about its words, whatever nodes it is made of
    fn spelled_out(d: &Dictionary) -> Vec<(Vec<u8>, String, u8)> {
        /// Gives the way to the nearest end of a word.
        fn visit(d: &Dictionary, i: u32, out: &mut Vec<(Vec<u8>, String, u8)>) -> usize {
            let n = d.node(i);
            let words = d.words_of(n);
            assert_eq!(n.score, words.iter().map(|w| w.score).max().unwrap_or(0));
            out.extend(words.iter().map(|w| (d.spelling(i), w.text.clone(), w.score)));
            let mut nearest = if words.is_empty() { 255 } else { 0 };
            for &c in d.children(n) {
                assert_eq!((d.node(c).parent, d.node(c).depth), (i, n.end_depth()));
                nearest = nearest.min(visit(d, c, out));
            }
            nearest = (nearest + n.letters().len()).min(255);
            assert_eq!(usize::from(n.shortest), nearest);
            nearest
        }
        let mut out = Vec::new();
        visit(d, ROOT, &mut out);
        assert_eq!(out.len(), d.words().len());
        out.sort();
        out
    }

    #[test]
    fn words_come_and_go() {
        let mut seed = 3u32;
        let mut random = |n: usize| {
            seed = seed.wrapping_mul(1_103_515_245).wrapping_add(12345);
            (seed >> 16) as usize % n
        };
        let mut words: Vec<Word> = Vec::new();
        let mut changing = Dictionary::default();
        for round in 0..3000 {
            let most = if random(4) == 0 { 20 } else { 5 };
            let mut text: String = (0..=random(most)).map(|_| char::from(b"abc'"[random(4)])).collect();
            let known = words.iter().any(|w| w.text == text);
            if known || (words.len() > 200 && random(2) == 0) {
                if !known {
                    text = words[random(words.len())].text.clone();
                }
                assert!(changing.remove(&text) && changing.find(&text).is_none() && !changing.remove(&text));
                words.retain(|w| w.text != text);
            } else {
                let word = Word::new(&text, random(256) as u8);
                changing.add(word.clone());
                assert_eq!(changing.find(&text), Some(&word));
                words.push(word);
            }
            if round % 50 == 0 {
                assert_eq!(spelled_out(&changing), spelled_out(&Dictionary::new(words.clone())));
            }
        }
        // Emptied, it works like a new one.
        assert!(words.iter().all(|w| changing.remove(&w.text)));
        assert!(changing.words().is_empty());
        changing.add(Word::new("again", 9));
        assert_eq!(spelled_out(&changing).len(), 1);
    }
}
