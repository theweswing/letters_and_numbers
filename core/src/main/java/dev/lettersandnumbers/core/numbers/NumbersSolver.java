package dev.lettersandnumbers.core.numbers;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeSet;

/**
 * Exhaustive subset-DP solver for the Numbers game. docs/02-CONTENT-GENERATION.md §3.2.
 *
 * <p>{@code values[S]} is every value obtainable using <em>exactly</em> the tiles in subset {@code
 * S}. Because a value produced using exactly subset {@code S} required exactly {@code |S| - 1}
 * operations, minimum steps for a value is exact by construction — no separate bookkeeping, no risk
 * of the over-counting bug a naive "current multiset + op count" DFS hits when two disjoint
 * subtrees' operations both get charged to the merged value.
 *
 * <p>Six tiles ⇒ 64 subsets. The whole table is computed eagerly in the constructor.
 */
public final class NumbersSolver {

  private record Derivation(int maskA, int valueA, int maskB, int valueB, Op op) {}

  public record Solution(int result, List<Step> steps) {}

  private final int[] tiles;
  private final int fullMask;
  private final Map<Integer, Map<Integer, List<Derivation>>> table;
  private final Map<Long, Set<String>> signatureCache = new HashMap<>();

  public NumbersSolver(int[] tiles) {
    if (tiles.length == 0 || tiles.length > 20) {
      throw new IllegalArgumentException("Expected 1-20 tiles, got " + tiles.length);
    }
    this.tiles = tiles.clone();
    this.fullMask = (1 << tiles.length) - 1;
    this.table = solve();
  }

  private Map<Integer, Map<Integer, List<Derivation>>> solve() {
    int n = tiles.length;
    Map<Integer, Map<Integer, List<Derivation>>> values = new HashMap<>();

    for (int i = 0; i < n; i++) {
      Map<Integer, List<Derivation>> singleton = new HashMap<>();
      singleton.put(tiles[i], List.of());
      values.put(1 << i, singleton);
    }

    for (int mask = 1; mask <= fullMask; mask++) {
      if (Integer.bitCount(mask) < 2) {
        continue;
      }
      Map<Integer, List<Derivation>> forMask = values.computeIfAbsent(mask, m -> new HashMap<>());

      // Every nonempty proper submask, paired with its complement within `mask`. Both
      // orderings of every unordered split occur (subA=X/subB=Y and, later in the loop,
      // subA=Y/subB=X) — required so non-commutative ops (-, ÷) see both operand orders.
      for (int subA = (mask - 1) & mask; subA > 0; subA = (subA - 1) & mask) {
        int subB = mask ^ subA;
        Map<Integer, List<Derivation>> aValues = values.get(subA);
        Map<Integer, List<Derivation>> bValues = values.get(subB);

        for (int a : aValues.keySet()) {
          for (int b : bValues.keySet()) {
            add(forMask, a + b, new Derivation(subA, a, subB, b, Op.ADD));
            add(forMask, a * b, new Derivation(subA, a, subB, b, Op.MUL));
            if (a > b) {
              add(forMask, a - b, new Derivation(subA, a, subB, b, Op.SUB));
            }
            if (b != 0 && b != 1 && a % b == 0) {
              add(forMask, a / b, new Derivation(subA, a, subB, b, Op.DIV));
            }
          }
        }
      }
    }
    return values;
  }

  private static void add(
      Map<Integer, List<Derivation>> forMask, int value, Derivation derivation) {
    forMask.computeIfAbsent(value, k -> new ArrayList<>()).add(derivation);
  }

  /** Every value reachable using any non-empty subset of the tiles. */
  public Set<Integer> reachableValues() {
    Set<Integer> all = new TreeSet<>();
    for (Map<Integer, List<Derivation>> forMask : table.values()) {
      all.addAll(forMask.keySet());
    }
    return all;
  }

  public OptionalInt minSteps(int value) {
    int best = Integer.MAX_VALUE;
    for (var entry : table.entrySet()) {
      if (entry.getValue().containsKey(value)) {
        best = Math.min(best, Integer.bitCount(entry.getKey()) - 1);
      }
    }
    return best == Integer.MAX_VALUE ? OptionalInt.empty() : OptionalInt.of(best);
  }

  /** One shortest solution for {@code value}, or empty if it isn't reachable. */
  public java.util.Optional<Solution> solve(int value) {
    int bestMask = -1;
    int bestPopcount = Integer.MAX_VALUE;
    for (int mask : table.keySet()) {
      if (table.get(mask).containsKey(value)) {
        int popcount = Integer.bitCount(mask);
        if (popcount < bestPopcount || (popcount == bestPopcount && mask < bestMask)) {
          bestPopcount = popcount;
          bestMask = mask;
        }
      }
    }
    if (bestMask == -1) {
      return java.util.Optional.empty();
    }
    ExpressionTree tree = buildTree(bestMask, value);
    return java.util.Optional.of(new Solution(value, ExpressionTree.toSteps(tree)));
  }

  private ExpressionTree buildTree(int mask, int value) {
    if (Integer.bitCount(mask) == 1) {
      return new ExpressionTree.Leaf(value);
    }
    Derivation d = table.get(mask).get(value).get(0);
    ExpressionTree left = buildTree(d.maskA(), d.valueA());
    ExpressionTree right = buildTree(d.maskB(), d.valueB());
    return new ExpressionTree.BinaryOp(d.op(), value, left, right);
  }

  /**
   * Count of distinct canonical solutions (docs §3.5) reaching {@code value}, using any non-empty
   * subset of the tiles — not just all six.
   */
  public int solutionCount(int value) {
    Set<String> signatures = new HashSet<>();
    for (int mask : table.keySet()) {
      if (table.get(mask).containsKey(value)) {
        signatures.addAll(signaturesFor(mask, value));
      }
    }
    return signatures.size();
  }

  private Set<String> signaturesFor(int mask, int value) {
    long key = (((long) mask) << 32) | (value & 0xFFFFFFFFL);
    Set<String> cached = signatureCache.get(key);
    if (cached != null) {
      return cached;
    }

    Set<String> result;
    if (Integer.bitCount(mask) == 1) {
      result = Set.of(Integer.toString(value));
    } else {
      result = new HashSet<>();
      for (Derivation d : table.get(mask).get(value)) {
        Set<String> leftSignatures = signaturesFor(d.maskA(), d.valueA());
        Set<String> rightSignatures = signaturesFor(d.maskB(), d.valueB());
        boolean commutative = d.op() == Op.ADD || d.op() == Op.MUL;
        String symbol = symbol(d.op());
        // Sort by numeric value, not the serialised string — "100" sorts before "4"
        // lexicographically, which would make 100×4 and 4×100 diverge. See Canonicaliser.
        int byValue = Integer.compare(d.valueA(), d.valueB());
        for (String left : leftSignatures) {
          for (String right : rightSignatures) {
            String a = left;
            String b = right;
            boolean swap = commutative && (byValue > 0 || (byValue == 0 && a.compareTo(b) > 0));
            if (swap) {
              String tmp = a;
              a = b;
              b = tmp;
            }
            result.add(symbol + "(" + a + "," + b + ")");
          }
        }
      }
    }
    signatureCache.put(key, result);
    return result;
  }

  private static String symbol(Op op) {
    return switch (op) {
      case ADD -> "+";
      case SUB -> "-";
      case MUL -> "×";
      case DIV -> "÷";
    };
  }

  /**
   * How many reachable values fall within {@code radius} of {@code target} — docs §3.3's near-miss
   * neighbourhood, the strongest lever on how a Numbers puzzle feels once scoring caps the
   * differential.
   */
  public int nearMissCount(int target, int radius) {
    int count = 0;
    for (int value : reachableValues()) {
      if (Math.abs(value - target) <= radius) {
        count++;
      }
    }
    return count;
  }
}
