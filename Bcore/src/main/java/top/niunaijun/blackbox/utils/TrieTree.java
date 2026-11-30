package top.niunaijun.blackbox.utils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class TrieTree {

    private final TrieNode root = new TrieNode();

    private static class TrieNode {
        String word;
        boolean isEnd = false;
        final Map<Character, TrieNode> children = new HashMap<>();

        public TrieNode() {}
    }

    public synchronized void add(String word) {
        if (word == null || word.isEmpty()) return;
        TrieNode current = root;
        for (int index = 0; index < word.length(); ++index) {
            char c = word.charAt(index);
            TrieNode next = current.children.get(c);
            if (next == null) {
                next = new TrieNode();
                current.children.put(c, next);
            }
            current = next;
        }
        current.isEnd = true;
        current.word = word;
    }

    public synchronized void addAll(List<String> words) {
        if (words == null) return;
        for (String word : words) {
            add(word);
        }
    }

    public String search(String word) {
        return search(word, false);
    }

    public synchronized String search(String word, boolean pathComponentsOnly) {
        if (word == null || word.isEmpty()) return null;
        TrieNode current = root;
        String longestMatch = null;
        for (int index = 0; index < word.length(); ++index) {
            char c = word.charAt(index);
            current = current.children.get(c);
            if (current == null) {
                break;
            }
            if (current.isEnd && (!pathComponentsOnly || index + 1 == word.length() || word.charAt(index + 1) == '/')) {
                longestMatch = current.word;
            }
        }
        return longestMatch;
    }
}
