import java.io.Closeable;
import java.io.IOException;
import java.io.RandomAccessFile;

public class InputBuffer implements Closeable {
        private final RandomAccessFile raf;
        private final int[] buf;
        private int pos = 0;
        private int len = 0;
        private int remaining;

        InputBuffer(RandomAccessFile raf, long startOffset, int runLength, int capacity) throws IOException {
            this.raf = raf;
            this.buf = new int[capacity];
            this.remaining = runLength;
            raf.seek(startOffset);
            fill();
        }

        private void fill() throws IOException {
            if (remaining <= 0) return;
            pos = 0;
            len = Math.min(buf.length, remaining);
            for (int i = 0; i < len; i++) {
                buf[i] = raf.readInt();
            }
            remaining -= len;
        }

        boolean hasNext() {
            return pos < len || remaining > 0;
        }

        int pop() throws IOException {
            if (pos >= len) {
                fill();
            }
            return buf[pos++];
        }

        @Override
        public void close() {
            // RAF 由调用者管理
        }
}