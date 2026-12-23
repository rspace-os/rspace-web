package com.researchspace.service.audit.search;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

/**
 * Keeps the best {@code cap} audit hits in a given order and counts every hit offered, so a search
 * holds one page end of hits instead of all of them.
 */
final class TopHits {

  /** A hit with its position: the index of its file in the search order, then its line number. */
  record Entry(LogLine line, int fileIndex, long lineNumber) {}

  /** The page order, with ties broken by position so the result matches a stable sort. */
  static Comparator<Entry> fullOrder(Comparator<LogLine> pageOrder) {
    return Comparator.comparing(Entry::line, pageOrder)
        .thenComparingInt(Entry::fileIndex)
        .thenComparingLong(Entry::lineNumber);
  }

  private final Comparator<Entry> order;
  private final long cap;
  private final PriorityQueue<Entry> worstFirst;
  private long count;

  TopHits(Comparator<Entry> order, long cap) {
    this.order = order;
    this.cap = cap;
    this.worstFirst = new PriorityQueue<>(order.reversed());
  }

  void offer(Entry entry) {
    count++;
    retain(entry);
  }

  /** Adds the entries kept by {@code other} and its count. */
  void addAll(TopHits other) {
    for (Entry entry : other.worstFirst) {
      retain(entry);
    }
    count += other.count;
  }

  private void retain(Entry entry) {
    if (worstFirst.size() < cap) {
      worstFirst.add(entry);
    } else if (cap > 0 && order.compare(entry, worstFirst.peek()) < 0) {
      worstFirst.poll();
      worstFirst.add(entry);
    }
  }

  /** Total number of hits offered, including those not kept. */
  long count() {
    return count;
  }

  /** The kept entries from {@code offset} on, in order. */
  List<Entry> page(long offset) {
    List<Entry> sorted = new ArrayList<>(worstFirst);
    sorted.sort(order);
    if (offset >= sorted.size()) {
      return new ArrayList<>();
    }
    return sorted.subList((int) offset, sorted.size());
  }
}
