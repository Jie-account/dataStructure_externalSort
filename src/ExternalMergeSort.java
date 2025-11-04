import java.io.*;
import java.util.*;

public class ExternalMergeSort {
    //总随机数数量
    static final int TOTAL_NUMS = 10000;
    //缓冲区容量
    static final int BUFFER_CAPACITY = 100;
    //随机数最大值
    static final int NUM_MAX = 100000;
    // 目录与文件名
    static final String RUN_DIR = "runs";
    static final String RUNS_FILENAME = "runs.dat";
    // run元数据头部偏移
    static long runOffset = 4 + TOTAL_NUMS / BUFFER_CAPACITY * (8 + 4);
    //generate中的共享变量
    static int inputRead = 0;//已读入的输入数据数量

    public static void main(String[] args) throws Exception {
        File dir = new File(RUN_DIR);
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("无法创建目录: " + dir.getAbsolutePath());
        }
        File initialFile = new File(dir, RUNS_FILENAME);

        // 生成初始 runs（使用 replacement-selection）
        File currentFile = generateRuns(initialFile);
        // 合并runs
        File finalFile = merge(currentFile);
        // 校验最终 run
        List<RunDescriptor> finalRuns = readMetadata(finalFile);
        RunDescriptor finalRun = finalRuns.get(0);
        boolean isSuccess = validateFinalRun(finalFile, finalRun.offset, finalRun.length);
        System.out.println("校验: " + (isSuccess ? "通过" : "失败") + " 所有文件都保存在: " + dir.getAbsolutePath());
    }

    static void generateRandomData(File targetFile) throws IOException {
        Random random = new Random(42);
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(targetFile)))) {
            for (int i = 0; i < TOTAL_NUMS; i++) {
                out.writeInt(random.nextInt(NUM_MAX));
            }
        }
    }

    static File generateRuns(File targetFile) throws IOException, InterruptedException {
        // 生成随机数据文件
        File randomDataFile = new File(targetFile.getAbsolutePath() + ".random");
        if (!randomDataFile.exists()) {
            generateRandomData(randomDataFile);
        }

        List<RunDescriptor> runs = new ArrayList<>();
        int inputRead = 0;

        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(targetFile)));
             DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(randomDataFile)))) {

            // 预留头部空间
            for (int i = 0; i < runOffset; i++) out.writeByte(0);

            // 初始化败者树
            List<Integer> initialBuffer = new ArrayList<>();
            for (int i = 0; i < BUFFER_CAPACITY ; i++) {
                initialBuffer.add(in.readInt());
                inputRead++;
            }
            LoserTree loserTree = new LoserTree(initialBuffer);

            long currentOffset = runOffset;
            int currentRunLength = 0;
            int totalOutput = 0;
            Integer lastValue = Integer.MIN_VALUE;

            while (totalOutput < TOTAL_NUMS) {
                int winnerIndex = loserTree.getWinner();

                if (winnerIndex == -1) {
                    // 当前run结束
                    runs.add(new RunDescriptor(currentOffset, currentRunLength));
                    currentOffset += (long) currentRunLength * 4L;
                    currentRunLength = 0;
                    lastValue = Integer.MIN_VALUE;
                    loserTree.resetNextRuns();
                    continue;
                } else if (winnerIndex == -2) {
                    // 所有数据处理完毕
                    break;
                }

                int winnerValue = loserTree.getLeaf(winnerIndex);

                // 当前值小于上一个值，标记为下一个run
                if (winnerValue < lastValue) {
                    loserTree.setNextRun(winnerIndex, true);
                } else {
                    // 输出当前值
                    out.writeInt(winnerValue);
                    currentRunLength++;
                    totalOutput++;
                    lastValue = winnerValue;

                    // 读取新数据
                    if (inputRead < TOTAL_NUMS) {
                        int newValue = in.readInt();
                        loserTree.add(newValue, winnerIndex, false);
                        inputRead++;
                    } else {
                        // 输入数据已读完，补充null
                        loserTree.add(null, winnerIndex, false);
                    }
                }
            }

            // 处理最后一个run
            if (currentRunLength > 0) {
                runs.add(new RunDescriptor(currentOffset, currentRunLength));
            }
        }

        // 写入run信息到文件头部
        try (RandomAccessFile targetRaf = new RandomAccessFile(targetFile, "rw")) {
            targetRaf.seek(0);
            targetRaf.writeInt(runs.size());
            for (RunDescriptor rd : runs) {
                targetRaf.writeLong(rd.offset);
                targetRaf.writeInt(rd.length);
            }
        }

        if (!validateRuns(targetFile, runs)) {
            System.out.println("生成的 runs 验证失败！");
        }

        System.out.println("共生成 " + runs.size() + " 个 runs");
        return targetFile;
    }

    // 读取文件头部的 run 元数据
    static List<RunDescriptor> readMetadata(File file) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            raf.seek(0);
            int runCount = raf.readInt();
            List<RunDescriptor> runs = new ArrayList<>(runCount);
            for (int i = 0; i < runCount; i++) {
                long offset = raf.readLong();
                int length = raf.readInt();
                runs.add(new RunDescriptor(offset, length));
            }
            return runs;
        }
    }

    static File merge(File before) throws IOException {
        List<RunDescriptor> runs = readMetadata(before);
        if (runs.size() <= 1) {
            return before;
        }

        File after = new File(before.getParentFile(), "runs.dat.final" );
        RunDescriptor finalRun = mergeOperation(before, runs, after);

        System.out.println("完成合并");

        return after;
    }

    static RunDescriptor mergeOperation(File inputFile, List<RunDescriptor> runs, File outFile) throws IOException {
        //中间归并数据直接写在midFile里，不写入头信息，只使用RunDescriptor来记录
        File midFile = new File(inputFile.getParentFile(), "runs.dat.mid");
        int writeOffset = 0;

        try (DataOutputStream finalOut = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(outFile)));
             DataOutputStream midOut = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(midFile)))) {

            //创建一个最小堆
            Queue<RunDescriptor> minHeap = new PriorityQueue<>(Comparator.comparingLong(rd -> rd.length));
            minHeap.addAll(runs);
            //记录每个run是否在中间文件中
            Map<RunDescriptor, Boolean> inMid = new HashMap<>();
            for(RunDescriptor rd:minHeap){
                inMid.put(rd, false);
            }
            //开始合并
            while(minHeap.size() >2){
                RunDescriptor a= minHeap.poll();
                RunDescriptor b= minHeap.poll();

                int mergedLength = mergeActually(inMid, inputFile, midFile, a, b, midOut);
                RunDescriptor newRun= new RunDescriptor(writeOffset, mergedLength);
                minHeap.offer(newRun);
                inMid.put(newRun, true);
                writeOffset += (long) mergedLength * 4L;
            }
            // 进行最终合并，并将结果单独放到结果文件中
            // 预留头部空间
            int finalHeaderSize = 4 +  (8 + 4);
            for (int i = 0; i < finalHeaderSize; i++) finalOut.writeByte(0);
            long finalWriteOffset = finalHeaderSize;

            RunDescriptor a= minHeap.poll();
            RunDescriptor b= minHeap.poll();

            int mergedLength = mergeActually(inMid, inputFile, midFile, a, b, finalOut);
            finalWriteOffset += (long) mergedLength * 4L;
            RunDescriptor finalRun = new RunDescriptor(finalHeaderSize, mergedLength);

            midOut.flush();

            // 写入头部元信息
            try (RandomAccessFile raf = new RandomAccessFile(outFile, "rw")) {
                raf.seek(0);
                raf.writeInt(1);
                raf.writeLong(finalWriteOffset);
                raf.writeInt(mergedLength);
            }

            return finalRun;
        }
    }

    public static int mergeActually(Map<RunDescriptor, Boolean> inMid, File inputFile, File midFile, RunDescriptor a, RunDescriptor b, DataOutputStream midOut) throws IOException {
        int mergedLength = 0;
        if(inMid.get(a) && inMid.get(b)) {
            //都在中间文件中
            mergedLength = mergeTwoRuns(midFile, midFile, a, b, midOut);
        }else if(!inMid.get(a) && !inMid.get(b)){
            //都在输入文件中
            mergedLength = mergeTwoRuns(inputFile, inputFile, a, b, midOut);
        }else if(inMid.get(a) && !inMid.get(b)) {
            //a在中间文件中，b在输入文件中
            mergedLength = mergeTwoRuns(midFile, inputFile, a, b, midOut);
        }else{
            //a在输入文件中，b在中间文件中
            mergedLength = mergeTwoRuns(inputFile, midFile, a, b, midOut);
        }
        return mergedLength;
    }


    static int mergeTwoRuns(File inputFileA, File inputFileB,RunDescriptor a, RunDescriptor b, DataOutputStream out) throws IOException {
        try (InputBuffer inA = new InputBuffer(new RandomAccessFile(inputFileA, "r"), a.offset, a.length, BUFFER_CAPACITY);
             InputBuffer inB = new InputBuffer(new RandomAccessFile(inputFileB, "r"), b.offset, b.length, BUFFER_CAPACITY)) {

            int mergedCount = 0;
            Integer valA = inA.hasNext() ? inA.pop() : null;
            Integer valB = inB.hasNext() ? inB.pop() : null;

            while (valA != null || valB != null) {
                if (valA != null && valB != null) {
                    if (valA <= valB) {
                        out.writeInt(valA);
                        valA = inA.hasNext() ? inA.pop() : null;
                    } else {
                        out.writeInt(valB);
                        valB = inB.hasNext() ? inB.pop() : null;
                    }
                } else if (valA != null) {
                    out.writeInt(valA);
                    valA = inA.hasNext() ? inA.pop() : null;
                } else {
                    out.writeInt(valB);
                    valB = inB.hasNext() ? inB.pop() : null;
                }
                mergedCount++;
            }

            return mergedCount;
        }
    }

    static boolean validateRuns(File runsFile, List<RunDescriptor> runs) throws IOException {
        int totalData = 0;
        for (RunDescriptor rd : runs) {
            totalData += rd.length;
        }
        if (totalData != TOTAL_NUMS) {
            System.out.println("数据量错误，期望 " + TOTAL_NUMS + " 实际 " + totalData);
        }else{
            System.out.println("数据量验证通过，数量 " + totalData);
        }

        try (RandomAccessFile raf = new RandomAccessFile(runsFile, "r")) {
            // 在 validateRuns 中添加调试信息
            System.out.println("验证 runs:");
            for (RunDescriptor rd : runs) {
                System.out.println("Run offset: " + rd.offset + ", length: " + rd.length);
            }

            for (RunDescriptor rd : runs) {
                raf.seek(rd.offset);
                int prev = Integer.MIN_VALUE;
                for (int i = 0; i < rd.length; i++) {
                    int current = raf.readInt();
                    if (i > 0 && current < prev) {
                        System.out.println("排序错误 at run offset " + rd.offset + " index " + i + ": previous=" + prev + " current=" + current);

                    }
                    prev = current;
                }
            }
        }
        return true;
    }

    static boolean validateFinalRun(File runsFile, long offset, int length) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(runsFile, "r")) {
            raf.seek(offset);
            int prev = Integer.MIN_VALUE;
            int count = 0;
            for (int i = 0; i < length; i++) {
                int current = raf.readInt();
                if (i > 0 && current < prev) {
                    System.out.println("排序错误 at index " + i + ": previous=" + prev + " current=" + current);
                    return false;
                }
                prev = current;
                count++;
            }
            if (count != TOTAL_NUMS) {
                System.out.println("数据量错误，期望 " + TOTAL_NUMS + " 实际 " + count);
                return false;
            }
            return true;
        }
    }
}
