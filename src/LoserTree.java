import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

public class LoserTree {
    private Integer[] leaves;
    private boolean[] nextRun;
    private int size;

    private static class Node {
        final int index;
        final Integer value;
        final boolean nextRun;

        Node(int index, Integer value, boolean nextRun) {
            this.index = index;
            this.value = value;
            this.nextRun = nextRun;
        }
    }

    private final Comparator<Node> cmp = (a, b) -> {
        // 处理null值
        if (a.value == null && b.value == null) return 0;
        if (a.value == null) return 1;
        if (b.value == null) return -1;

        // 处理nextRun逻辑
        if (a.nextRun && !b.nextRun) return 1;
        if (!a.nextRun && b.nextRun) return -1;

        // 两个都是nextRun或都不是nextRun，按值比较
        return Integer.compare(a.value, b.value);
    };

    private PriorityQueue<Node> pq;

    public LoserTree(List<Integer> initLeaves) {
        this.size = initLeaves.size();
        this.leaves = new Integer[size];
        this.nextRun = new boolean[size];

        for (int i = 0; i < size; i++) {
            leaves[i] = initLeaves.get(i);
            nextRun[i] = false;
        }
        rebuildQueue();
    }

    private void rebuildQueue() {
        pq = new PriorityQueue<>(size, cmp);
        for (int i = 0; i < size; i++) {
            pq.offer(new Node(i, leaves[i], nextRun[i]));
        }
    }

    public void add(Integer newValue, int index, boolean isNextRun) {
        leaves[index] = newValue;
        nextRun[index] = isNextRun;
        rebuildQueue();
    }

    public int getWinner() {
        Node n = pq.peek();
        if (n == null || n.value == null) return -2;
        if (n.nextRun) return -1;
        return n.index;
    }

    public int getLeaf(int index) {
        return leaves[index];
    }

    public void resetNextRuns() {
        for (int i = 0; i < size; i++) {
            nextRun[i] = false;
        }
        rebuildQueue();
    }

    public void setNextRun(int index, boolean isNextRun) {
        nextRun[index] = isNextRun;
        rebuildQueue();
    }
}