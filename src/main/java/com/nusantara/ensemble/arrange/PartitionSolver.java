package com.nusantara.ensemble.arrange;

import java.util.Arrays;
import java.util.Comparator;
import java.util.SplittableRandom;
import java.util.stream.IntStream;

/**
 * Splits the points of a {@link ConflictGraph} into groups whose sizes differ by at most one, with
 * the least weight inside groups. This is balanced graph partitioning, which is NP-hard.
 *
 * <ol>
 * <li>A greedy pass builds a first answer: the most troublesome part first, each to the group where it hurts least.
 * <li>Simulated annealing improves it by moving and swapping parts, sometimes accepting a step back to get out of a dead end.
 * <li>If the song is small enough, branch and bound searches every possibility that could still be better.
 *     When it completes, the answer is proven to be the best there is.
 * </ol>
 *
 * The random numbers are seeded, so the same song always gives the same parts.
 */
public final class PartitionSolver {
    private final int annealingSteps;
    private final long searchLimit;

    /**
     * @param annealingSteps effort of the approximate search
     * @param searchLimit    how many positions the exact search may visit before giving up; 0 skips it
     */
    public PartitionSolver(int annealingSteps, long searchLimit) {
        this.annealingSteps = annealingSteps;
        this.searchLimit = searchLimit;
    }

    /** @param optimal true if no better answer can exist */
    public record Solution(int[] groups, long cost, boolean optimal) {
    }

    /** @param groups number of groups, at most the number of parts */
    public Solution solve(ConflictGraph graph, int groups) {
        int parts = graph.size();
        if (groups < 1 || groups > parts) {
            throw new IllegalArgumentException("Cannot split " + parts + " parts into " + groups + " groups");
        }
        if (groups == parts) {
            return new Solution(IntStream.range(0, parts).toArray(), 0, true);
        }
        int[] answer = anneal(graph, groups, greedy(graph, groups));
        if (searchLimit > 0) {
            ExactSearch search = new ExactSearch(graph, groups, answer, searchLimit);
            boolean complete = search.run();
            return new Solution(search.best, search.bestCost, complete);
        }
        return new Solution(answer, graph.cost(answer), false);
    }

    private static Integer[] mostTroublesomeFirst(ConflictGraph graph) {
        long[] trouble = new long[graph.size()];
        for (int a = 0; a < trouble.length; a++) {
            for (int b = 0; b < trouble.length; b++) {
                trouble[a] += graph.weight(a, b);
            }
        }
        return IntStream.range(0, trouble.length).boxed().sorted(Comparator.comparing(p -> -trouble[p])).toArray(Integer[]::new);
    }

    private static int[] greedy(ConflictGraph graph, int groups) {
        int parts = graph.size();
        int[] answer = new int[parts];
        Arrays.fill(answer, -1);
        int[] sizes = new int[groups];
        int small = parts / groups;
        int larger = parts % groups; // This many groups get one part more.
        for (int part : mostTroublesomeFirst(graph)) {
            int best = -1;
            long bestCost = Long.MAX_VALUE;
            for (int g = 0; g < groups; g++) {
                if (sizes[g] < small || (sizes[g] == small && larger > 0)) {
                    long cost = costIn(graph, answer, part, g);
                    if (cost < bestCost) {
                        bestCost = cost;
                        best = g;
                    }
                }
            }
            if (sizes[best] == small) {
                larger--;
            }
            sizes[best]++;
            answer[part] = best;
        }
        return answer;
    }

    private int[] anneal(ConflictGraph graph, int groups, int[] start) {
        int parts = start.length;
        int[] current = start.clone();
        int[] best = start.clone();
        int[] sizes = new int[groups];
        for (int g : start) {
            sizes[g]++;
        }
        int small = parts / groups;
        long cost = graph.cost(start);
        long bestCost = cost;
        SplittableRandom random = new SplittableRandom(31L * parts + groups);
        // Hot enough at first to accept losing a few notes, cold enough at the end to accept nothing.
        double temperature = 3.0 * ConflictGraph.LOST;
        double cooling = Math.pow(1.0 / temperature, 1.0 / Math.max(1, annealingSteps));
        for (int step = 0; step < annealingSteps && bestCost > 0; step++, temperature *= cooling) {
            int a = random.nextInt(parts);
            int from = current[a];
            long change;
            int b = -1;
            int to;
            if (sizes[from] > small && random.nextInt(4) == 0) {
                to = random.nextInt(groups);
                if (to == from || sizes[to] > small) {
                    continue;
                }
                change = costIn(graph, current, a, to) - costIn(graph, current, a, from);
            } else {
                b = random.nextInt(parts);
                to = current[b];
                if (to == from) {
                    continue;
                }
                change = costIn(graph, current, a, to) - costIn(graph, current, a, from)
                        + costIn(graph, current, b, from) - costIn(graph, current, b, to) - 2 * graph.weight(a, b);
            }
            if (change <= 0 || random.nextDouble() < Math.exp(-change / temperature)) {
                current[a] = to;
                if (b >= 0) {
                    current[b] = from;
                } else {
                    sizes[from]--;
                    sizes[to]++;
                }
                cost += change;
                if (cost < bestCost) {
                    bestCost = cost;
                    best = current.clone();
                }
            }
        }
        return best;
    }

    private static long costIn(ConflictGraph graph, int[] groups, int part, int group) {
        long cost = 0;
        for (int other = 0; other < groups.length; other++) {
            if (groups[other] == group && other != part) {
                cost += graph.weight(part, other);
            }
        }
        return cost;
    }

    /** Depth-first search that abandons a branch as soon as it can no longer beat the best answer. */
    private static final class ExactSearch {
        private final ConflictGraph graph;
        private final Integer[] order;
        private final int groups;
        private final int small;
        private final int[] current;
        private final int[] sizes;
        /** For each part and group: what adding the part there would cost now. */
        private final long[][] added;
        private final long limit;
        private long visited;
        private int larger;
        int[] best;
        long bestCost;

        ExactSearch(ConflictGraph graph, int groups, int[] start, long limit) {
            this.graph = graph;
            this.order = mostTroublesomeFirst(graph);
            this.groups = groups;
            this.small = graph.size() / groups;
            this.larger = graph.size() % groups;
            this.current = new int[graph.size()];
            this.sizes = new int[groups];
            this.added = new long[graph.size()][groups];
            this.best = start;
            this.bestCost = graph.cost(start);
            this.limit = limit;
        }

        /** False if it ran out of steps. */
        boolean run() {
            return bestCost == 0 || place(0, 0, 0);
        }

        private boolean place(int depth, int used, long cost) {
            if (++visited > limit) {
                return false;
            }
            if (depth == order.length) {
                best = current.clone();
                bestCost = cost;
                return true;
            }
            // Every part still to come costs at least what it would in its best open group today.
            long bound = cost;
            for (int d = depth; d < order.length; d++) {
                long cheapest = Long.MAX_VALUE;
                for (int g = 0; g < groups && cheapest > 0; g++) {
                    if (open(g)) {
                        cheapest = Math.min(cheapest, added[order[d]][g]);
                    }
                }
                bound += cheapest;
            }
            if (bound >= bestCost) {
                return true;
            }
            int part = order[depth];
            // Empty groups are interchangeable, so trying one of them is enough.
            for (int g = 0; g < Math.min(groups, used + 1); g++) {
                if (!open(g) || cost + added[part][g] >= bestCost) {
                    continue;
                }
                long price = added[part][g];
                boolean becameLarger = sizes[g] == small;
                sizes[g]++;
                if (becameLarger) {
                    larger--;
                }
                current[part] = g;
                for (int d = depth + 1; d < order.length; d++) {
                    added[order[d]][g] += graph.weight(part, order[d]);
                }
                boolean complete = place(depth + 1, Math.max(used, g + 1), cost + price);
                for (int d = depth + 1; d < order.length; d++) {
                    added[order[d]][g] -= graph.weight(part, order[d]);
                }
                sizes[g]--;
                if (becameLarger) {
                    larger++;
                }
                if (!complete) {
                    return false;
                }
            }
            return true;
        }

        private boolean open(int group) {
            return sizes[group] < small || (sizes[group] == small && larger > 0);
        }
    }
}
